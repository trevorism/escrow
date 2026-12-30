package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Result
import com.bloxbean.cardano.client.common.cbor.CborSerializationUtil
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionBody
import com.bloxbean.cardano.client.transaction.spec.TransactionInput
import com.bloxbean.cardano.client.transaction.spec.TransactionOutput
import com.bloxbean.cardano.client.transaction.spec.TransactionWitnessSet
import com.bloxbean.cardano.client.transaction.spec.Value
import com.bloxbean.cardano.client.transaction.spec.VkeyWitness
import com.bloxbean.cardano.client.util.HexUtil
import com.trevorism.contract.BountyContract
import com.trevorism.model.SubmitRequest
import com.trevorism.model.SubmittedTransaction
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class TransactionSubmitterTest {

    static final BountyContract CONTRACT = new BountyContract()
    static final String STRANGER_ADDRESS =
            "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3jcu5d8ps7zex2k2xt3uqxgjqnnj83ws8lhrn648jjxtwq2ytjqp"

    static String witnessHex(byte signatureByte = 7 as byte) {
        VkeyWitness vkey = VkeyWitness.builder()
                .vkey(new byte[32])
                .signature((0..<64).collect { signatureByte } as byte[])
                .build()
        TransactionWitnessSet witnessSet = TransactionWitnessSet.builder().vkeyWitnesses([vkey]).build()
        return HexUtil.encodeHexString(CborSerializationUtil.serialize(witnessSet.serialize()))
    }

    static Transaction transactionPayingTo(String address) {
        return Transaction.builder()
                .body(TransactionBody.builder()
                        .inputs([new TransactionInput("aa".repeat(32), 0)])
                        .outputs([TransactionOutput.builder()
                                          .address(address)
                                          .value(Value.builder().coin(BigInteger.valueOf(5_000_000L)).build())
                                          .build()])
                        .fee(BigInteger.valueOf(200_000L))
                        .build())
                .build()
    }

    static Transaction spendingTransaction() {
        Transaction transaction = transactionPayingTo(STRANGER_ADDRESS)
        transaction.witnessSet = TransactionWitnessSet.builder()
                .plutusV3Scripts([CONTRACT.script])
                .build()
        return transaction
    }

    static class CapturingSubmitter extends TransactionSubmitter {
        Transaction broadcasted
        boolean accepted = true

        CapturingSubmitter() {
            super(CONTRACT)
        }

        @Override
        protected SubmittedTransaction broadcast(Network network, String networkName, Transaction assembled) {
            broadcasted = assembled
            return new SubmittedTransaction(accepted ? "txid" : null, networkName, accepted,
                    accepted ? null : "node refused")
        }
    }

    static SubmitRequest request(Transaction prepared, String witness = witnessHex()) {
        return new SubmitRequest(
                network: "preprod",
                preparedCborHex: prepared.serializeToHex(),
                witnessHex: witness)
    }

    @Test
    void aClaimKeepsItsValidatorWhenTheWalletSignatureIsAttached() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        SubmittedTransaction result = submitter.submit(request(spendingTransaction()))

        assertTrue(result.accepted)
        assertEquals("txid", result.transactionId)
        assertEquals(1, submitter.broadcasted.witnessSet.vkeyWitnesses.size())
        assertEquals(1, submitter.broadcasted.witnessSet.plutusV3Scripts.size(),
                "attaching a signature must not drop the script that makes the spend legal")
    }

    @Test
    void aLockIsRecognisedByItsOutputRatherThanAScript() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        SubmittedTransaction result = submitter.submit(
                request(transactionPayingTo(CONTRACT.scriptAddress(Networks.preprod()))))

        assertTrue(result.accepted)
        assertEquals(1, submitter.broadcasted.witnessSet.vkeyWitnesses.size())
    }

    @Test
    void aTransactionWithNothingToDoWithBountiesIsNotRelayed() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            submitter.submit(request(transactionPayingTo(STRANGER_ADDRESS)))
        }
        assertTrue(thrown.message.contains("neither locks nor spends a bounty"), thrown.message)
    }

    @Test
    void nothingIsRelayedToMainnetWhileItIsOff() {
        CapturingSubmitter submitter = new CapturingSubmitter()
        SubmitRequest mainnetRequest = request(transactionPayingTo(CONTRACT.scriptAddress(Networks.preprod())))
        mainnetRequest.network = "mainnet"

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { submitter.submit(mainnetRequest) }
        assertTrue(thrown.message.contains("mainnet is not enabled here yet"), thrown.message)
    }

    @Test
    void anUnsignedSubmissionIsRefused() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            submitter.submit(request(spendingTransaction(), null))
        }
        assertTrue(thrown.message.contains("sign the prepared CBOR"), thrown.message)
    }

    @Test
    void aWitnessThatIsNotAWitnessSetIsRefused() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        assertThrows(IllegalArgumentException) {
            submitter.submit(request(spendingTransaction(), "d87a80"))
        }
    }

    @Test
    void garbageInPlaceOfAPreparedTransactionIsRefused() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        assertThrows(IllegalArgumentException) {
            submitter.submit(new SubmitRequest(network: "preprod", preparedCborHex: "ffff", witnessHex: witnessHex()))
        }
    }

    @Test
    void aMissingPreparedTransactionIsRefused() {
        CapturingSubmitter submitter = new CapturingSubmitter()

        assertThrows(IllegalArgumentException) {
            submitter.submit(new SubmitRequest(network: "preprod", witnessHex: witnessHex()))
        }
    }

    @Test
    void aRefusalFromTheNodeComesBackAsAnAnswerRatherThanAnError() {
        CapturingSubmitter submitter = new CapturingSubmitter()
        submitter.accepted = false

        SubmittedTransaction result = submitter.submit(request(spendingTransaction()))

        assertTrue(!result.accepted)
        assertEquals("node refused", result.message)
    }

    @Test
    void theRealBroadcastReportsWhatTheBackendSaid() {
        TransactionSubmitter submitter = new TransactionSubmitter(CONTRACT) {
            @Override
            protected com.bloxbean.cardano.client.backend.api.BackendService backendService(Network network) {
                throw new IllegalStateException("no network in tests")
            }
        }

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            submitter.submit(request(spendingTransaction()))
        }
        assertTrue(thrown.message.contains("Could not reach the network"), thrown.message)
    }
}
