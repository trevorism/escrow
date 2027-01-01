package com.trevorism.service

import com.bloxbean.cardano.client.address.Address
import com.bloxbean.cardano.client.address.Credential
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.util.HexUtil
import com.trevorism.contract.AttestationPayload
import com.trevorism.contract.BountyCodec
import com.trevorism.contract.BountyContract
import com.trevorism.contract.BountyDatum
import com.trevorism.contract.BountyTransactionBuilder
import com.trevorism.contract.CardanoNetwork
import com.trevorism.contract.ClaimContext
import com.trevorism.contract.RefundContext
import com.trevorism.model.BountyScript
import com.trevorism.model.ClaimRequest
import com.trevorism.model.FeeOwed
import com.trevorism.model.LockRequest
import com.trevorism.model.OpenBounty
import com.trevorism.model.RefundRequest
import com.trevorism.model.UnsignedTransaction
import com.trevorism.model.UtxoReference
import com.trevorism.model.WorkItem
import groovy.transform.TypeChecked

import java.nio.charset.StandardCharsets
import java.time.Instant
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class BountyService {

    static final int MAX_WALLET_COINS = 10
    static final int MAX_COLLATERAL_INPUTS = 3
    static final String SIGN_AND_SUBMIT =
            "Sign this CBOR with your wallet and submit it to the network; the service never holds a key"
    static final String NAME_A_WORK_ITEM = "Bounties are locked on a public work item: name one in workItem, such " +
            "as https://github.com/owner/repo/issues/42"

    private final BountyContract contract
    private final BountyTransactionBuilder builder
    private final UtxoResolver resolver
    private final PublishedAttestationReader attestations
    private final FeeSchedule feeSchedule
    private final DocketClient docket
    private final BountyLimits limits

    BountyService(BountyContract contract, BountyTransactionBuilder builder, UtxoResolver resolver,
                  PublishedAttestationReader attestations, FeeSchedule feeSchedule, DocketClient docket,
                  BountyLimits limits) {
        this.contract = contract
        this.builder = builder
        this.resolver = resolver
        this.attestations = attestations
        this.feeSchedule = feeSchedule
        this.docket = docket
        this.limits = limits
    }

    BountyScript describe(String networkName) {
        Network network = CardanoNetwork.resolve(networkName)
        return new BountyScript(networkName, contract.scriptAddress(network), contract.scriptHash)
    }

    List<OpenBounty> listOpen(String networkName) {
        List<OpenBounty> open = lockedAt(networkName)
        open.each { OpenBounty bounty -> bounty.workItem = workItemBehind(bounty) }
        return open
    }

    List<OpenBounty> lockedAt(String networkName) {
        Network network = CardanoNetwork.resolve(networkName)
        long asOf = now()
        return resolver.outputsAt(network, contract.scriptAddress(network))
                .collect { Utxo locked -> bountyIn(locked, asOf) }
                .findAll()
                .sort { OpenBounty bounty -> bounty.deadline }
    }

    private WorkItem workItemBehind(OpenBounty bounty) {
        String itemId = bounty.feedName?.startsWith(WorkItem.FEED_PREFIX) ?
                bounty.feedName.substring(WorkItem.FEED_PREFIX.length()) : null
        if (!DocketClient.isItemId(itemId)) {
            return null
        }
        try {
            WorkItem item = docket.registered(itemId)
            return item?.subjectHex?.equalsIgnoreCase(bounty.subjectHex ?: "") ? item : null
        } catch (Exception ignored) {
            return null
        }
    }

    private static OpenBounty bountyIn(Utxo locked, long asOf) {
        BountyDatum datum
        try {
            datum = BountyCodec.fromUtxo(locked)
        } catch (Exception ignored) {
            return null
        }
        return new OpenBounty(
                utxo: new UtxoReference(txHash: locked.txHash, outputIndex: locked.outputIndex),
                lovelace: UtxoResolver.lovelaceOf(locked),
                funderKeyHash: datum.funderKeyHash,
                feedPolicyId: datum.feedPolicyId,
                feedName: datum.feedName,
                subjectHex: datum.subjectHex,
                required: datum.required,
                deadline: datum.deadline,
                openedAt: datum.openedAt,
                expired: asOf > datum.deadline)
    }

    UnsignedTransaction prepareLock(LockRequest request) {
        Network network = CardanoNetwork.resolve(request.network)
        CardanoNetwork.requireAddressOn("funder", request.funderAddress, network)
        requireFutureDeadline(request.deadline)
        limits.requireWithin(request.network, BountyTransactionBuilder.toLovelace(request.ada))
        if (!request.workItem?.trim()) {
            throw new IllegalArgumentException(NAME_A_WORK_ITEM)
        }
        requireAtMost(MAX_WALLET_COINS, "lock", "funding", request.fundingUtxos)
        List<Utxo> funding = resolver.unspentAmong(network, "funding", request.fundingUtxos)
        WorkItem item = fundable(request.workItem)
        String feedPolicyId = oracleFeedPolicyFor(request.network, item)
        long openedAt = now()
        BountyDatum datum = new BountyDatum(
                funderKeyHash: paymentKeyHashOf(request.funderAddress),
                feedPolicyId: feedPolicyId,
                feedName: item.feedName,
                subjectHex: item.subjectHex,
                required: WorkItem.RESOLVED,
                deadline: request.deadline,
                openedAt: openedAt)
        ValidityWindow window = ValidityWindow.forLock(network, openedAt)
        FeeOwed fee = feeSchedule.owedFor(request.network, feedPolicyId, BountyTransactionBuilder.toLovelace(request.ada))
        String cbor = builder.prepareLock(request.network, request.funderAddress, request.ada, datum, window.toSlot, fee, funding)
        return unsigned(cbor, request.network)
    }

    private WorkItem fundable(String ref) {
        WorkItem item = docket.register(ref)
        if (!item.id || !item.fundable) {
            throw new IllegalArgumentException("${item.ref ?: ref} cannot be funded: " +
                    (item.optedOutBecause ?: "it is ${item.state}"))
        }
        return item
    }

    private String oracleFeedPolicyFor(String networkName, WorkItem item) {
        String feedPolicyId = feeSchedule.directoryOn(networkName).feedPolicyId
        if (!feedPolicyId) {
            throw new IllegalStateException("The oracle could not be asked which feed policy it mints, so a bounty " +
                    "on ${item.ref} cannot name its feed yet")
        }
        return feedPolicyId
    }

    UnsignedTransaction prepareClaim(ClaimRequest request) {
        Network network = CardanoNetwork.resolve(request.network)
        Utxo bountyUtxo = resolver.resolve(network, "bounty", request.bountyUtxo)
        BountyDatum datum = BountyCodec.fromUtxo(bountyUtxo)
        Utxo feedUtxo = feed(network, request.feedUtxo, datum)
        AttestationPayload payload = request.payload ?: attestations.readFrom(network, feedUtxo)
        requireSatisfies(datum, payload)
        ValidityWindow window = ValidityWindow.forClaim(network, now(), datum.deadline)

        ClaimContext context = new ClaimContext(
                bountyUtxo: bountyUtxo,
                feedUtxo: feedUtxo,
                fundingUtxos: funding(network, request.fundingUtxos, request.claimantAddress),
                payload: payload,
                claimantAddress: request.claimantAddress,
                validFromSlot: window.fromSlot,
                validToSlot: window.toSlot)
        return unsigned(builder.prepareClaim(request.network, context), request.network)
    }

    UnsignedTransaction prepareRefund(RefundRequest request) {
        Network network = CardanoNetwork.resolve(request.network)
        String refundAddress = request.refundAddress ?: request.funderAddress
        CardanoNetwork.requireAddressOn("refund", refundAddress, network)
        requireAtMost(MAX_WALLET_COINS, "refund", "funding", request.fundingUtxos)
        requireAtMost(MAX_COLLATERAL_INPUTS, "refund", "collateral", request.collateralUtxos)
        List<Utxo> funding = resolver.unspentAmong(network, "funding", request.fundingUtxos)
        List<Utxo> collateral = resolver.unspentAmong(network, "collateral", request.collateralUtxos)
        Utxo bountyUtxo = resolver.resolve(network, "bounty", request.bountyUtxo)
        BountyDatum datum = BountyCodec.fromUtxo(bountyUtxo)
        if (!funding) {
            requireFunder(datum, refundAddress)
        }
        ValidityWindow window = ValidityWindow.forRefund(network, now(), datum.deadline)

        RefundContext context = new RefundContext(
                bountyUtxo: bountyUtxo,
                funderKeyHash: datum.funderKeyHash,
                refundAddress: refundAddress,
                fundingUtxos: funding,
                collateralUtxos: collateral,
                validFromSlot: window.fromSlot,
                validToSlot: window.toSlot)
        return unsigned(builder.prepareRefund(request.network, context), request.network)
    }

    private Utxo feed(Network network, UtxoReference requested, BountyDatum datum) {
        return requested ? resolver.resolve(network, "feed", requested) : resolver.findHolderOf(network, feedUnitOf(datum))
    }

    static String feedUnitOf(BountyDatum datum) {
        return datum.feedPolicyId + HexUtil.encodeHexString(datum.feedName.getBytes(StandardCharsets.UTF_8))
    }

    private List<Utxo> funding(Network network, List<UtxoReference> requested, String address) {
        return requested ? resolver.resolveAll(network, "funding", requested) : resolver.selectFunding(network, address)
    }

    private static void requireAtMost(int limit, String transaction, String role, List<UtxoReference> references) {
        if (references && references.size() > limit) {
            throw new IllegalArgumentException("A ${transaction} takes at most ${limit} ${role} utxos, not ${references.size()}")
        }
    }

    static void requireFunder(BountyDatum datum, String funderAddress) {
        String credential = paymentKeyHashOf(funderAddress)
        if (credential != datum.funderKeyHash) {
            throw new IllegalArgumentException(
                    "Only the funder can reclaim this bounty; it was locked by ${datum.funderKeyHash} but this address pays to ${credential}")
        }
    }

    static void requireSatisfies(BountyDatum datum, AttestationPayload payload) {
        if (payload.feedId != datum.feedName) {
            throw new IllegalArgumentException(
                    "This bounty watches the feed '${datum.feedName}' but the attestation is for '${payload.feedId}'")
        }
        if (payload.subjectHex != datum.subjectHex) {
            throw new IllegalArgumentException(
                    "This bounty is about ${datum.subjectHex} but the attestation is about ${payload.subjectHex}")
        }
        if (payload.result != datum.required) {
            throw new IllegalArgumentException(
                    "This bounty pays for a result of '${datum.required}' but the feed currently attests '${payload.result}'")
        }
        if (payload.observedAt < datum.openedAt) {
            throw new IllegalArgumentException(
                    "This bounty opened at ${Instant.ofEpochMilli(datum.openedAt)} and only evidence gathered since " +
                            "then can settle it, but the feed's newest observation is from " +
                            "${Instant.ofEpochMilli(payload.observedAt)}; the suite has to run again")
        }
    }

    static void requireFutureDeadline(long deadline) {
        if (deadline <= System.currentTimeMillis()) {
            throw new IllegalArgumentException("A bounty deadline must be in the future, so that it can be claimed at all")
        }
    }

    static String paymentKeyHashOf(String address) {
        Credential credential = new Address(address).paymentCredential
                .orElseThrow { new IllegalArgumentException("This address has no payment credential: ${address}") }
        return HexUtil.encodeHexString(credential.bytes)
    }

    protected long now() {
        return System.currentTimeMillis()
    }

    private static UnsignedTransaction unsigned(String cborHex, String network) {
        return new UnsignedTransaction(cborHex, network, SIGN_AND_SUBMIT)
    }
}
