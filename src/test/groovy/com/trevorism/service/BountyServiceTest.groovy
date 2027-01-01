package com.trevorism.service

import com.bloxbean.cardano.client.address.AddressProvider
import com.bloxbean.cardano.client.address.Credential
import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.util.HexUtil
import com.trevorism.contract.AttestationPayload
import com.trevorism.contract.BountyCodec
import com.trevorism.contract.BountyContract
import com.trevorism.contract.BountyDatum
import com.trevorism.contract.BountyTransactionBuilder
import com.trevorism.contract.ClaimContext
import com.trevorism.contract.RefundContext
import com.trevorism.model.BountyScript
import com.trevorism.model.ClaimRequest
import com.trevorism.model.FeeOwed
import com.trevorism.model.OpenBounty
import com.trevorism.model.RefundRequest
import com.trevorism.model.UnsignedTransaction
import com.trevorism.model.UtxoReference
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class BountyServiceTest {

    static final String FUNDER =
            "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3jcu5d8ps7zex2k2xt3uqxgjqnnj83ws8lhrn648jjxtwq2ytjqp"
    static final String FUNDER_KEY_HASH = "9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e"
    static final String STRANGER = AddressProvider.getEntAddress(
            Credential.fromKey("32c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dc"), Networks.preprod()).toBech32()
    static final String FEED_POLICY = "7ba76b4da463398ce8df18cf9070b236e660583c23c9455e24a97874"
    static final String FEED_NAME = "testsuite:acceptance"
    static final String SUBJECT = "1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2"

    static final long NOW = 1767139200000L
    static final long HOUR = 3_600_000L
    static final BountyContract CONTRACT = new BountyContract()

    static BountyDatum datum(long deadline = NOW + HOUR, long openedAt = NOW - HOUR) {
        return new BountyDatum(
                funderKeyHash: FUNDER_KEY_HASH,
                feedPolicyId: FEED_POLICY,
                feedName: FEED_NAME,
                subjectHex: SUBJECT,
                required: "pass",
                deadline: deadline,
                openedAt: openedAt)
    }

    static Utxo bountyUtxo(BountyDatum datum = datum()) {
        return Utxo.builder()
                .txHash("aa".repeat(32))
                .outputIndex(0)
                .address(CONTRACT.scriptAddress(Networks.preprod()))
                .amount([Amount.lovelace(BigInteger.valueOf(50_000_000L))])
                .inlineDatum(HexUtil.encodeHexString(BountyCodec.serialize(BountyCodec.toPlutusData(datum))))
                .build()
    }

    static Utxo plainUtxo(String txHash) {
        return Utxo.builder()
                .txHash(txHash)
                .outputIndex(0)
                .address(FUNDER)
                .amount([Amount.lovelace(BigInteger.valueOf(10_000_000L))])
                .build()
    }

    static UtxoReference reference(String txHash) {
        return new UtxoReference(txHash: txHash, outputIndex: 0)
    }

    static AttestationPayload payload(long observedAt = NOW) {
        return new AttestationPayload(
                feedId: FEED_NAME,
                subjectHex: SUBJECT,
                result: "pass",
                payeeAddress: FUNDER,
                observedAt: observedAt,
                nonceHex: "0102030405060708")
    }

    static class RecordingBuilder extends BountyTransactionBuilder {
        ClaimContext claim
        RefundContext refund
        BountyDatum locked
        long lockValidTo
        FeeOwed lockFee
        List<Utxo> lockFunding

        RecordingBuilder() {
            super(CONTRACT)
        }

        @Override
        String prepareLock(String network, String funderAddress, BigDecimal ada, BountyDatum datum, long validToSlot,
                           FeeOwed fee, List<Utxo> fundingUtxos) {
            this.locked = datum
            this.lockValidTo = validToSlot
            this.lockFee = fee
            this.lockFunding = fundingUtxos
            return "lockcbor"
        }

        @Override
        String prepareClaim(String network, ClaimContext context) {
            this.claim = context
            return "claimcbor"
        }

        @Override
        String prepareRefund(String network, RefundContext context) {
            this.refund = context
            return "refundcbor"
        }
    }

    static class StubResolver extends UtxoResolver {
        Map<String, Utxo> known = [:]
        List<Utxo> selectable = []
        List<Utxo> atAddress = []
        Set<String> spent = [] as Set
        RuntimeException liveCheckFailure

        @Override
        protected Set<String> liveReferences(Network network, List<UtxoReference> references) {
            if (liveCheckFailure) {
                throw liveCheckFailure
            }
            return references.findAll { UtxoReference reference -> known.containsKey(reference.txHash) && !spent.contains(reference.txHash) }
                    .collect { UtxoReference reference -> reference.describe() } as Set
        }

        @Override
        List<Utxo> outputsAt(Network network, String address) {
            return atAddress
        }

        @Override
        Utxo resolve(Network network, String role, UtxoReference reference) {
            Utxo found = known[reference?.txHash]
            if (!found) {
                throw new IllegalArgumentException("No such ${role} utxo on this network: ${reference?.describe()}")
            }
            return found
        }

        @Override
        Utxo findHolderOf(Network network, String unit) {
            Utxo found = known[unit]
            if (!found) {
                throw new IllegalArgumentException("Nothing on this network holds ${unit}")
            }
            return found
        }

        @Override
        List<Utxo> selectFunding(Network network, String address, BigInteger target = FUNDING_TARGET_LOVELACE) {
            if (!selectable) {
                throw new IllegalArgumentException("This address cannot cover the fee and collateral: ${address}")
            }
            return selectable
        }
    }

    static class StubAttestations extends PublishedAttestationReader {
        AttestationPayload published
        Utxo askedAbout

        @Override
        AttestationPayload readFrom(Network network, Utxo feedUtxo) {
            this.askedAbout = feedUtxo
            if (!published) {
                throw new IllegalArgumentException("The transaction holding this feed output " +
                        "(${feedUtxo.txHash}) published no attestation under metadata label 20261226")
            }
            return published
        }
    }

    static class StubFeeSchedule extends FeeSchedule {
        FeeOwed owed
        List<List> asked = []

        StubFeeSchedule(FeeOwed owed = null) {
            super(null, null, BountyLimits.NONE)
            this.owed = owed
        }

        @Override
        FeeOwed owedFor(String networkName, String feedPolicyId, BigInteger rewardLovelace) {
            asked.add([networkName, feedPolicyId, rewardLovelace])
            return owed
        }
    }

    static class FixedClockService extends BountyService {
        FixedClockService(BountyTransactionBuilder builder, UtxoResolver resolver,
                          PublishedAttestationReader attestations = new StubAttestations(),
                          FeeSchedule feeSchedule = new StubFeeSchedule(), DocketClient docket = null,
                          BountyLimits limits = BountyLimits.NONE) {
            super(CONTRACT, builder, resolver, attestations, feeSchedule, docket, limits)
        }

        @Override
        protected long now() {
            return NOW
        }
    }

    static StubResolver resolverWith(Map<String, Utxo> utxos) {
        StubResolver resolver = new StubResolver()
        resolver.known = utxos
        return resolver
    }

    @Test
    void describeReportsTheAddressBountiesAreLockedAt() {
        BountyService service = new FixedClockService(new RecordingBuilder(), new StubResolver())

        BountyScript script = service.describe("preprod")
        assertEquals(CONTRACT.scriptAddress(Networks.preprod()), script.address)
        assertEquals(CONTRACT.scriptHash, script.scriptHash)
    }

    @Test
    void claimReadsTheDeadlineOffTheBountyRatherThanTheCaller() {
        RecordingBuilder builder = new RecordingBuilder()
        BountyService service = new FixedClockService(builder,
                resolverWith([("aa".repeat(32)): bountyUtxo(datum(NOW + 60_000L)),
                              ("bb".repeat(32)): plainUtxo("bb".repeat(32)),
                              ("cc".repeat(32)): plainUtxo("cc".repeat(32))]))

        service.prepareClaim(new ClaimRequest(
                network: "preprod",
                claimantAddress: FUNDER,
                bountyUtxo: reference("aa".repeat(32)),
                feedUtxo: reference("bb".repeat(32)),
                fundingUtxos: [reference("cc".repeat(32))],
                payload: payload()))

        assertEquals(ValidityWindow.forClaim(Networks.preprod(), NOW, NOW + 60_000L).toSlot,
                builder.claim.validToSlot)
        assertEquals(1, builder.claim.fundingUtxos.size())
    }

    @Test
    void aClaimWithNoFeedNamedFollowsTheBountysOwnFeedToken() {
        RecordingBuilder builder = new RecordingBuilder()
        String unit = BountyService.feedUnitOf(datum())
        StubResolver resolver = resolverWith([
                ("aa".repeat(32)): bountyUtxo(),
                (unit)           : plainUtxo("bb".repeat(32))])
        resolver.selectable = [plainUtxo("cc".repeat(32))]
        BountyService service = new FixedClockService(builder, resolver)

        service.prepareClaim(new ClaimRequest(
                network: "preprod",
                claimantAddress: FUNDER,
                bountyUtxo: reference("aa".repeat(32)),
                payload: payload()))

        assertEquals("bb".repeat(32), builder.claim.feedUtxo.txHash)
    }

    @Test
    void aClaimAgainstAFeedNobodyHoldsIsRefused() {
        StubResolver resolver = resolverWith([("aa".repeat(32)): bountyUtxo()])
        resolver.selectable = [plainUtxo("cc".repeat(32))]
        BountyService service = new FixedClockService(new RecordingBuilder(), resolver)

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.prepareClaim(new ClaimRequest(
                    network: "preprod",
                    claimantAddress: FUNDER,
                    bountyUtxo: reference("aa".repeat(32)),
                    payload: payload()))
        }
        assertTrue(thrown.message.contains("Nothing on this network holds"), thrown.message)
    }

    @Test
    void theFeedUnitIsThePolicyFollowedByTheFeedNameInHex() {
        assertEquals(FEED_POLICY + "7465737473756974653a616363657074616e6365",
                BountyService.feedUnitOf(datum()))
    }

    @Test
    void claimOnAnExpiredBountyIsRefused() {
        BountyService service = new FixedClockService(new RecordingBuilder(),
                resolverWith([("aa".repeat(32)): bountyUtxo(datum(NOW - HOUR, HOUR))]))

        assertThrows(IllegalArgumentException) {
            service.prepareClaim(new ClaimRequest(
                    network: "preprod",
                    claimantAddress: FUNDER,
                    bountyUtxo: reference("aa".repeat(32)),
                    feedUtxo: reference("bb".repeat(32)),
                    fundingUtxos: [reference("cc".repeat(32))],
                    payload: payload()))
        }
    }

    @Test
    void claimOnSomethingThatIsNotABountyIsRefused() {
        BountyService service = new FixedClockService(new RecordingBuilder(),
                resolverWith([("aa".repeat(32)): plainUtxo("aa".repeat(32))]))

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.prepareClaim(new ClaimRequest(
                    network: "preprod",
                    claimantAddress: FUNDER,
                    bountyUtxo: reference("aa".repeat(32)),
                    feedUtxo: reference("bb".repeat(32)),
                    fundingUtxos: [reference("cc".repeat(32))],
                    payload: payload()))
        }
        assertTrue(thrown.message.contains("no inline datum"), thrown.message)
    }

    @Test
    void aClaimWithNoFundingNamedPicksOutputsFromTheClaimantAddress() {
        RecordingBuilder builder = new RecordingBuilder()
        StubResolver resolver = resolverWith([("aa".repeat(32)): bountyUtxo(), ("bb".repeat(32)): plainUtxo("bb".repeat(32))])
        resolver.selectable = [plainUtxo("cc".repeat(32))]
        BountyService service = new FixedClockService(builder, resolver)

        service.prepareClaim(new ClaimRequest(
                network: "preprod",
                claimantAddress: FUNDER,
                bountyUtxo: reference("aa".repeat(32)),
                feedUtxo: reference("bb".repeat(32)),
                payload: payload()))

        assertEquals(1, builder.claim.fundingUtxos.size())
        assertEquals("cc".repeat(32), builder.claim.fundingUtxos[0].txHash)
    }

    @Test
    void aClaimFromAnAddressWithNothingToSpendIsRefused() {
        BountyService service = new FixedClockService(new RecordingBuilder(),
                resolverWith([("aa".repeat(32)): bountyUtxo(), ("bb".repeat(32)): plainUtxo("bb".repeat(32))]))

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.prepareClaim(new ClaimRequest(
                    network: "preprod",
                    claimantAddress: FUNDER,
                    bountyUtxo: reference("aa".repeat(32)),
                    feedUtxo: reference("bb".repeat(32)),
                    payload: payload()))
        }
        assertTrue(thrown.message.contains("cannot cover the fee"), thrown.message)
    }

    @Test
    void refundBuildsAWindowThatStartsAfterTheDeadline() {
        RecordingBuilder builder = new RecordingBuilder()
        BountyService service = new FixedClockService(builder,
                resolverWith([("aa".repeat(32)): bountyUtxo(datum(NOW - HOUR, HOUR))]))

        UnsignedTransaction unsigned = service.prepareRefund(new RefundRequest(
                network: "preprod", funderAddress: FUNDER, bountyUtxo: reference("aa".repeat(32))))

        assertEquals("refundcbor", unsigned.cborHex)
        assertEquals(ValidityWindow.forRefund(Networks.preprod(), NOW, NOW - HOUR).fromSlot,
                builder.refund.validFromSlot)
    }

    @Test
    void refundFromTheFundingAddressPaysAndSignsFromIt() {
        RecordingBuilder builder = new RecordingBuilder()
        BountyService service = new FixedClockService(builder,
                resolverWith([("aa".repeat(32)): bountyUtxo(datum(NOW - HOUR, HOUR))]))

        service.prepareRefund(new RefundRequest(network: "preprod", funderAddress: FUNDER, bountyUtxo: reference("aa".repeat(32))))

        assertEquals(FUNDER, builder.refund.refundAddress)
        assertEquals(FUNDER_KEY_HASH, builder.refund.funderKeyHash)
        assertEquals([], builder.refund.fundingUtxos)
        assertEquals([], builder.refund.collateralUtxos)
    }

    @Test
    void aWalletThatSuppliesItsCoinsReclaimsToAnyOfItsAddresses() {
        RecordingBuilder builder = new RecordingBuilder()
        BountyService service = new FixedClockService(builder, resolverWith([
                ("aa".repeat(32)): bountyUtxo(datum(NOW - HOUR, HOUR)),
                ("dd".repeat(32)): plainUtxo("dd".repeat(32)),
                ("ee".repeat(32)): plainUtxo("ee".repeat(32))]))

        service.prepareRefund(new RefundRequest(network: "preprod", refundAddress: STRANGER,
                bountyUtxo: reference("aa".repeat(32)), fundingUtxos: [reference("dd".repeat(32))],
                collateralUtxos: [reference("ee".repeat(32))]))

        assertEquals(STRANGER, builder.refund.refundAddress)
        assertEquals(FUNDER_KEY_HASH, builder.refund.funderKeyHash, "the datum's key must sign, whatever address is named")
        assertEquals(["dd".repeat(32)], builder.refund.fundingUtxos*.txHash)
        assertEquals(["ee".repeat(32)], builder.refund.collateralUtxos*.txHash)
    }

    @Test
    void aRefundAddressOnAnotherNetworkIsRefused() {
        BountyService service = new FixedClockService(new RecordingBuilder(),
                resolverWith([("aa".repeat(32)): bountyUtxo(datum(NOW - HOUR, HOUR))]))

        assertThrows(IllegalArgumentException) {
            service.prepareRefund(new RefundRequest(network: "mainnet", refundAddress: FUNDER,
                    bountyUtxo: reference("aa".repeat(32)), fundingUtxos: [reference("dd".repeat(32))]))
        }
    }

    @Test
    void tooManyCoinsAreRefusedBeforeAnyIsLookedUp() {
        StubResolver resolver = new StubResolver()
        BountyService service = new FixedClockService(new RecordingBuilder(), resolver)

        IllegalArgumentException funding = assertThrows(IllegalArgumentException) {
            service.prepareRefund(new RefundRequest(network: "preprod", refundAddress: FUNDER, bountyUtxo: reference("aa".repeat(32)),
                    fundingUtxos: (1..11).collect { reference(Integer.toHexString(it).padLeft(64, '0')) }))
        }
        assertTrue(funding.message.contains("A refund takes at most 10 funding"), funding.message)
        IllegalArgumentException collateral = assertThrows(IllegalArgumentException) {
            service.prepareRefund(new RefundRequest(network: "preprod", refundAddress: FUNDER, bountyUtxo: reference("aa".repeat(32)),
                    fundingUtxos: [reference("dd".repeat(32))],
                    collateralUtxos: (1..4).collect { reference(Integer.toHexString(it).repeat(64)) }))
        }
        assertTrue(collateral.message.contains("at most 3 collateral"), collateral.message)
    }

    @Test
    void aRefundLeavesOutCoinsTheWalletOfferedThatAreAlreadySpent() {
        RecordingBuilder builder = new RecordingBuilder()
        StubResolver resolver = resolverWith([
                ("aa".repeat(32)): bountyUtxo(datum(NOW - HOUR, HOUR)),
                ("dd".repeat(32)): plainUtxo("dd".repeat(32)),
                ("ee".repeat(32)): plainUtxo("ee".repeat(32)),
                ("ff".repeat(32)): plainUtxo("ff".repeat(32))])
        resolver.spent = ["dd".repeat(32), "ff".repeat(32)] as Set
        BountyService service = new FixedClockService(builder, resolver)

        service.prepareRefund(new RefundRequest(network: "preprod", refundAddress: STRANGER, bountyUtxo: reference("aa".repeat(32)),
                fundingUtxos: [reference("dd".repeat(32)), reference("ee".repeat(32))], collateralUtxos: [reference("ff".repeat(32))]))

        assertEquals(["ee".repeat(32)], builder.refund.fundingUtxos*.txHash)
        assertEquals([], builder.refund.collateralUtxos)
    }

    @Test
    void whenEveryOfferedCoinIsSpentTheRefundDrawsOnTheFundersOwnAddress() {
        RecordingBuilder builder = new RecordingBuilder()
        StubResolver resolver = resolverWith([
                ("aa".repeat(32)): bountyUtxo(datum(NOW - HOUR, HOUR)),
                ("dd".repeat(32)): plainUtxo("dd".repeat(32))])
        resolver.spent = ["dd".repeat(32)] as Set
        BountyService service = new FixedClockService(builder, resolver)

        service.prepareRefund(new RefundRequest(network: "preprod", refundAddress: FUNDER, bountyUtxo: reference("aa".repeat(32)),
                fundingUtxos: [reference("dd".repeat(32))]))

        assertEquals(FUNDER, builder.refund.refundAddress)
        assertEquals([], builder.refund.fundingUtxos)
    }

    @Test
    void whenEveryOfferedCoinIsSpentOnlyTheFundersOwnAddressCanReclaim() {
        StubResolver resolver = resolverWith([
                ("aa".repeat(32)): bountyUtxo(datum(NOW - HOUR, HOUR)),
                ("dd".repeat(32)): plainUtxo("dd".repeat(32))])
        resolver.spent = ["dd".repeat(32)] as Set
        BountyService service = new FixedClockService(new RecordingBuilder(), resolver)

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.prepareRefund(new RefundRequest(network: "preprod", refundAddress: STRANGER, bountyUtxo: reference("aa".repeat(32)),
                    fundingUtxos: [reference("dd".repeat(32))]))
        }
        assertTrue(thrown.message.contains("Only the funder"), thrown.message)
    }

    @Test
    void refundByAnyoneButTheFunderIsRefused() {
        BountyService service = new FixedClockService(new RecordingBuilder(),
                resolverWith([("aa".repeat(32)): bountyUtxo(datum(NOW - HOUR, HOUR))]))

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.prepareRefund(new RefundRequest(
                    network: "preprod", funderAddress: STRANGER, bountyUtxo: reference("aa".repeat(32))))
        }
        assertTrue(thrown.message.contains("Only the funder"), thrown.message)
    }

    @Test
    void refundBeforeTheDeadlineIsRefused() {
        BountyService service = new FixedClockService(new RecordingBuilder(),
                resolverWith([("aa".repeat(32)): bountyUtxo(datum(NOW + HOUR, HOUR))]))

        assertThrows(IllegalArgumentException) {
            service.prepareRefund(new RefundRequest(
                    network: "preprod", funderAddress: FUNDER, bountyUtxo: reference("aa".repeat(32))))
        }
    }

    @Test
    void anUnknownUtxoIsRefused() {
        BountyService service = new FixedClockService(new RecordingBuilder(), new StubResolver())

        assertThrows(IllegalArgumentException) {
            service.prepareRefund(new RefundRequest(
                    network: "preprod", funderAddress: FUNDER, bountyUtxo: reference("dd".repeat(32))))
        }
    }

    static BountyService serviceReading(AttestationPayload published, StubResolver resolver, RecordingBuilder builder) {
        StubAttestations attestations = new StubAttestations(published: published)
        return new FixedClockService(builder, resolver, attestations)
    }

    static StubResolver claimableResolver() {
        StubResolver resolver = resolverWith([
                ("aa".repeat(32)): bountyUtxo(),
                ("bb".repeat(32)): plainUtxo("bb".repeat(32))])
        resolver.selectable = [plainUtxo("cc".repeat(32))]
        return resolver
    }

    static ClaimRequest claimWithoutPayload() {
        return new ClaimRequest(
                network: "preprod",
                claimantAddress: FUNDER,
                bountyUtxo: reference("aa".repeat(32)),
                feedUtxo: reference("bb".repeat(32)))
    }

    @Test
    void aClaimWithNoPayloadReadsTheAttestationThatWasPublishedOnChain() {
        RecordingBuilder builder = new RecordingBuilder()
        BountyService service = serviceReading(payload(), claimableResolver(), builder)

        service.prepareClaim(claimWithoutPayload())

        assertEquals(FEED_NAME, builder.claim.payload.feedId)
        assertEquals(SUBJECT, builder.claim.payload.subjectHex)
        assertEquals("pass", builder.claim.payload.result)
        assertEquals(FUNDER, builder.claim.payload.payeeAddress)
        assertEquals(NOW, builder.claim.payload.observedAt)
        assertEquals("0102030405060708", builder.claim.payload.nonceHex)
    }

    @Test
    void theAttestationIsReadFromTheTransactionHoldingTheFeedOutput() {
        StubAttestations attestations = new StubAttestations(published: payload())
        BountyService service = new FixedClockService(new RecordingBuilder(), claimableResolver(), attestations)

        service.prepareClaim(claimWithoutPayload())

        assertEquals("bb".repeat(32), attestations.askedAbout.txHash)
    }

    @Test
    void aSuppliedPayloadIsUsedWithoutReadingTheChain() {
        StubAttestations attestations = new StubAttestations()
        RecordingBuilder builder = new RecordingBuilder()
        BountyService service = new FixedClockService(builder, claimableResolver(), attestations)

        service.prepareClaim(new ClaimRequest(
                network: "preprod",
                claimantAddress: FUNDER,
                bountyUtxo: reference("aa".repeat(32)),
                feedUtxo: reference("bb".repeat(32)),
                payload: payload(NOW - 1000L)))

        assertEquals(null, attestations.askedAbout)
        assertEquals(NOW - 1000L, builder.claim.payload.observedAt)
    }

    @Test
    void aClaimAgainstAFeedThatPublishedNoAttestationSaysToSupplyThePayload() {
        BountyService service = new FixedClockService(new RecordingBuilder(), claimableResolver())

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.prepareClaim(claimWithoutPayload())
        }
        assertTrue(thrown.message.contains("published no attestation"), thrown.message)
    }

    @Test
    void aClaimIsRefusedWhenTheFeedAttestsAResultTheBountyDoesNotPayFor() {
        BountyService service = serviceReading(
                new AttestationPayload(feedId: FEED_NAME, subjectHex: SUBJECT, result: "fail",
                        payeeAddress: FUNDER, observedAt: NOW, nonceHex: "0102030405060708"),
                claimableResolver(), new RecordingBuilder())

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.prepareClaim(claimWithoutPayload())
        }
        assertTrue(thrown.message.contains("pays for a result of 'pass'"), thrown.message)
        assertTrue(thrown.message.contains("attests 'fail'"), thrown.message)
    }

    @Test
    void aClaimIsRefusedWhenTheAttestationIsAboutAnotherSubject() {
        BountyService service = serviceReading(
                new AttestationPayload(feedId: FEED_NAME, subjectHex: "ff".repeat(20), result: "pass",
                        payeeAddress: FUNDER, observedAt: NOW, nonceHex: "0102030405060708"),
                claimableResolver(), new RecordingBuilder())

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.prepareClaim(claimWithoutPayload())
        }
        assertTrue(thrown.message.contains("is about ${SUBJECT}"), thrown.message)
    }

    @Test
    void aClaimIsRefusedWhenTheAttestationIsForAnotherFeed() {
        BountyService service = serviceReading(
                new AttestationPayload(feedId: "testsuite:other", subjectHex: SUBJECT, result: "pass",
                        payeeAddress: FUNDER, observedAt: NOW, nonceHex: "0102030405060708"),
                claimableResolver(), new RecordingBuilder())

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.prepareClaim(claimWithoutPayload())
        }
        assertTrue(thrown.message.contains("watches the feed '${FEED_NAME}'"), thrown.message)
    }

    @Test
    void aClaimIsRefusedWhenTheNewestObservationWasMadeBeforeTheBountyOpened() {
        RecordingBuilder builder = new RecordingBuilder()
        BountyService service = serviceReading(payload(NOW - HOUR - 1L), claimableResolver(), builder)

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            service.prepareClaim(claimWithoutPayload())
        }
        assertTrue(thrown.message.contains("only evidence gathered since then"), thrown.message)
        assertTrue(thrown.message.contains("the suite has to run again"), thrown.message)
        assertEquals(null, builder.claim)
    }

    @Test
    void anObservationMadeTheMomentTheBountyOpenedCanSettleIt() {
        RecordingBuilder builder = new RecordingBuilder()
        BountyService service = serviceReading(payload(NOW - HOUR), claimableResolver(), builder)

        UnsignedTransaction unsigned = service.prepareClaim(claimWithoutPayload())

        assertEquals("claimcbor", unsigned.cborHex)
        assertEquals(NOW - HOUR, builder.claim.payload.observedAt)
    }

    @Test
    void aQualifyingObservationDoesNotShortenTheClaimWindowHoweverOldItIs() {
        RecordingBuilder builder = new RecordingBuilder()
        BountyService service = serviceReading(payload(NOW - HOUR + 1L), claimableResolver(), builder)

        service.prepareClaim(claimWithoutPayload())

        assertEquals(ValidityWindow.forClaim(Networks.preprod(), NOW, NOW + HOUR).toSlot, builder.claim.validToSlot)
    }

    static Utxo lockedUtxo(BountyDatum datum, String txHash, long lovelace = 50_000_000L) {
        return Utxo.builder()
                .txHash(txHash)
                .outputIndex(0)
                .address(CONTRACT.scriptAddress(Networks.preprod()))
                .amount([Amount.lovelace(BigInteger.valueOf(lovelace))])
                .inlineDatum(HexUtil.encodeHexString(BountyCodec.serialize(BountyCodec.toPlutusData(datum))))
                .build()
    }

    static BountyService serviceHolding(List<Utxo> locked) {
        StubResolver resolver = new StubResolver()
        resolver.atAddress = locked
        return new FixedClockService(new RecordingBuilder(), resolver)
    }

    @Test
    void openListsALockedBountyWithItsTermsAndWhereToFindIt() {
        List<OpenBounty> open = serviceHolding([lockedUtxo(datum(), "aa".repeat(32))]).listOpen("preprod")

        assertEquals(1, open.size())
        assertEquals("aa".repeat(32), open.first().utxo.txHash)
        assertEquals(0, open.first().utxo.outputIndex)
        assertEquals(BigInteger.valueOf(50_000_000L), open.first().lovelace)
        assertEquals(FUNDER_KEY_HASH, open.first().funderKeyHash)
        assertEquals(FEED_POLICY, open.first().feedPolicyId)
        assertEquals(FEED_NAME, open.first().feedName)
        assertEquals(SUBJECT, open.first().subjectHex)
        assertEquals("pass", open.first().required)
        assertEquals(NOW + HOUR, open.first().deadline)
        assertEquals(NOW - HOUR, open.first().openedAt)
    }

    @Test
    void openMarksABountyPastItsDeadlineAsExpired() {
        List<OpenBounty> open = serviceHolding([
                lockedUtxo(datum(NOW + HOUR), "aa".repeat(32)),
                lockedUtxo(datum(NOW - HOUR), "bb".repeat(32))]).listOpen("preprod")

        assertEquals([true, false], open.collect { OpenBounty bounty -> bounty.expired })
    }

    @Test
    void openTreatsTheDeadlineItselfAsNotYetExpired() {
        assertEquals(false, serviceHolding([lockedUtxo(datum(NOW), "aa".repeat(32))]).listOpen("preprod").first().expired)
    }

    @Test
    void openSkipsAnOutputWhoseDatumIsNotABounty() {
        Utxo junk = lockedUtxo(datum(), "cc".repeat(32))
        junk.inlineDatum = "deadbeef"

        List<OpenBounty> open = serviceHolding([junk, lockedUtxo(datum(), "aa".repeat(32))]).listOpen("preprod")

        assertEquals(["aa".repeat(32)], open.collect { OpenBounty bounty -> bounty.utxo.txHash })
    }

    @Test
    void openSkipsAnOutputWithNoDatumAtAllRatherThanFailing() {
        Utxo bare = lockedUtxo(datum(), "dd".repeat(32))
        bare.inlineDatum = null

        assertTrue(serviceHolding([bare]).listOpen("preprod").isEmpty())
    }

    @Test
    void openReturnsTheSoonestDeadlineFirst() {
        List<OpenBounty> open = serviceHolding([
                lockedUtxo(datum(NOW + 3 * HOUR), "aa".repeat(32)),
                lockedUtxo(datum(NOW + HOUR), "bb".repeat(32))]).listOpen("preprod")

        assertEquals(["bb".repeat(32), "aa".repeat(32)], open.collect { OpenBounty bounty -> bounty.utxo.txHash })
    }

    @Test
    void openIsEmptyWhenNothingIsLocked() {
        assertTrue(serviceHolding([]).listOpen("preprod").isEmpty())
    }

    @Test
    void openRequiresAKnownNetwork() {
        assertThrows(IllegalArgumentException) { serviceHolding([]).listOpen("testnet-3") }
    }
}
