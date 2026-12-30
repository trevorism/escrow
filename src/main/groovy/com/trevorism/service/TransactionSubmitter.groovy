package com.trevorism.service

import co.nstant.in.cbor.CborDecoder
import co.nstant.in.cbor.model.DataItem
import co.nstant.in.cbor.model.Map as CborMap
import com.bloxbean.cardano.client.api.model.Result
import com.bloxbean.cardano.client.backend.api.BackendService
import com.bloxbean.cardano.client.backend.koios.KoiosBackendService
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.plutus.spec.PlutusScript
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionOutput
import com.bloxbean.cardano.client.transaction.spec.TransactionWitnessSet
import com.bloxbean.cardano.client.util.HexUtil
import com.trevorism.contract.BountyContract
import com.trevorism.contract.CardanoNetwork
import com.trevorism.model.SubmitRequest
import com.trevorism.model.SubmittedTransaction
import groovy.transform.Memoized
import groovy.transform.TypeChecked
import jakarta.inject.Singleton
import org.slf4j.Logger
import org.slf4j.LoggerFactory

@Singleton
@TypeChecked
class TransactionSubmitter {

    static final int MAX_ATTEMPTS = 3
    static final long BACKOFF_MILLIS = 1000L

    static final List<String> INFRASTRUCTURE_MARKERS = [
            "txcmdtxsubmitconnectionerror",
            "network.socket",
            "connection refused",
            "connection reset",
            "broken pipe",
            "bad gateway",
            "service unavailable",
            "gateway timeout",
            "read timed out"].asImmutable()

    private static final Logger log = LoggerFactory.getLogger(TransactionSubmitter)

    private final BountyContract contract

    TransactionSubmitter(BountyContract contract) {
        this.contract = contract
    }

    SubmittedTransaction submit(SubmitRequest request) {
        Network network = CardanoNetwork.resolve(request.network)
        Transaction prepared = deserialize(request.preparedCborHex)
        requireBountyTransaction(prepared, network)
        attachWitness(prepared, request.witnessHex)
        return broadcast(network, request.network, prepared)
    }

    static Transaction deserialize(String cborHex) {
        if (!cborHex) {
            throw new IllegalArgumentException("The prepared transaction is required; submit the CBOR this service returned")
        }
        try {
            return Transaction.deserialize(HexUtil.decodeHexString(cborHex))
        } catch (Exception e) {
            throw new IllegalArgumentException("The prepared transaction is not valid CBOR: ${e.message}", e)
        }
    }

    void requireBountyTransaction(Transaction prepared, Network network) {
        if (!spendsABounty(prepared) && !fundsABounty(prepared, network)) {
            throw new IllegalArgumentException(
                    "This transaction neither locks nor spends a bounty, so this service will not relay it; submit it to the network yourself")
        }
    }

    private boolean spendsABounty(Transaction prepared) {
        List<PlutusScript> attached = (prepared.witnessSet?.plutusV3Scripts ?: []) as List<PlutusScript>
        return attached.any { PlutusScript script -> HexUtil.encodeHexString(script.scriptHash) == contract.scriptHash }
    }

    private boolean fundsABounty(Transaction prepared, Network network) {
        String scriptAddress = contract.scriptAddress(network)
        return (prepared.body?.outputs ?: []).any { TransactionOutput output -> output.address == scriptAddress }
    }

    static void attachWitness(Transaction prepared, String witnessHex) {
        if (!witnessHex) {
            throw new IllegalArgumentException("A witness is required; sign the prepared CBOR with your wallet first")
        }
        TransactionWitnessSet signature
        try {
            List<DataItem> items = CborDecoder.decode(HexUtil.decodeHexString(witnessHex))
            signature = TransactionWitnessSet.deserialize((CborMap) items.get(0))
        } catch (Exception e) {
            throw new IllegalArgumentException("The witness is not a valid CIP-30 witness set: ${e.message}", e)
        }
        if (!signature?.vkeyWitnesses) {
            throw new IllegalArgumentException("The witness set carries no signature")
        }
        TransactionWitnessSet existing = prepared.witnessSet
        if (existing == null) {
            prepared.witnessSet = signature
        } else if (existing.vkeyWitnesses == null) {
            existing.vkeyWitnesses = signature.vkeyWitnesses
        } else {
            existing.vkeyWitnesses.addAll(signature.vkeyWitnesses)
        }
    }

    protected SubmittedTransaction broadcast(Network network, String networkName, Transaction assembled) {
        byte[] payload = bytesOf(assembled)
        Exception unreachable = null
        SubmittedTransaction refused = null

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            unreachable = null
            refused = null
            try {
                Result<String> result = backendService(network).transactionService.submitTransaction(payload)
                if (result.isSuccessful()) {
                    log.info("Submitted a bounty transaction to {} on attempt {}", networkName, attempt)
                    return new SubmittedTransaction(result.value, networkName, true, null)
                }
                refused = new SubmittedTransaction(result.value, networkName, false, result.response)
                if (!worthRetrying(result.response)) {
                    log.info("The network refused a bounty transaction on {}: {}", networkName, result.response)
                    return refused
                }
            } catch (Exception e) {
                unreachable = e
            }
            if (attempt < MAX_ATTEMPTS) {
                log.warn("Could not submit to {} on attempt {} of {}, retrying: {}", networkName, attempt,
                        MAX_ATTEMPTS, unreachable ? unreachable.message : refused.message)
                pause(BACKOFF_MILLIS * attempt)
            }
        }

        if (unreachable) {
            throw new IllegalStateException("Could not reach the network to submit the transaction after " +
                    "${MAX_ATTEMPTS} attempts: ${unreachable.message}", unreachable)
        }
        log.warn("Gave up submitting to {} after {} attempts: {}", networkName, MAX_ATTEMPTS, refused.message)
        return refused
    }

    static boolean worthRetrying(String response) {
        if (!response) {
            return false
        }
        String lowered = response.toLowerCase()
        return INFRASTRUCTURE_MARKERS.any { String marker -> lowered.contains(marker) }
    }

    private static byte[] bytesOf(Transaction assembled) {
        try {
            return assembled.serialize()
        } catch (Exception e) {
            throw new IllegalArgumentException("The assembled transaction cannot be encoded: ${e.message}", e)
        }
    }

    protected void pause(long millis) {
        Thread.sleep(millis)
    }

    @Memoized
    protected BackendService backendService(Network network) {
        return new KoiosBackendService(CardanoNetwork.koiosUrl(network))
    }
}
