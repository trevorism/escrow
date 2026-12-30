package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Result
import com.bloxbean.cardano.client.backend.api.BackendService
import com.bloxbean.cardano.client.backend.api.TransactionService
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionBody
import com.bloxbean.cardano.client.transaction.spec.TransactionInput
import com.trevorism.contract.BountyContract
import com.trevorism.model.SubmittedTransaction
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class TransactionSubmitterRetryTest {

    static final Network PREPROD = Networks.preprod()

    static final String KOIOS_SOCKET_DOWN =
            "TxSubmitFail TxCmdTxSubmitConnectionError Network.Socket.connect: <socket: 14>: does not exist"
    static final String LEDGER_REFUSAL =
            "TxSubmitFail TxValidationErrorInCardanoMode (ShelleyTxValidationError ... BadInputsUTxO"

    static class ScriptedSubmitter extends TransactionSubmitter {
        final List<Object> answers
        final List<Long> waits = []
        int calls = 0

        ScriptedSubmitter(List<Object> answers) {
            super(new BountyContract())
            this.answers = answers
        }

        @Override
        protected BackendService backendService(Network network) {
            TransactionService transactions = [submitTransaction: { byte[] payload ->
                Object answer = answers[Math.min(calls, answers.size() - 1)]
                calls++
                if (answer instanceof Exception) {
                    throw (Exception) answer
                }
                return (Result<String>) answer
            }] as TransactionService
            return [getTransactionService: { transactions }] as BackendService
        }

        @Override
        protected void pause(long millis) {
            waits << millis
        }
    }

    static Result<String> accepted() {
        return Result.success("submitted").withValue("txhash1")
    }

    static Result<String> refused(String response) {
        return Result.error(response)
    }

    static Transaction transaction() {
        return new Transaction(body: TransactionBody.builder()
                .inputs([new TransactionInput("aa".repeat(32), 0)])
                .outputs([])
                .fee(BigInteger.valueOf(200_000L))
                .build())
    }

    static SubmittedTransaction broadcast(ScriptedSubmitter submitter) {
        return submitter.broadcast(PREPROD, "preprod", transaction())
    }

    @Test
    void aTransactionThatLandsFirstTimeIsNotRetried() {
        ScriptedSubmitter submitter = new ScriptedSubmitter([accepted()])

        SubmittedTransaction result = broadcast(submitter)

        assertTrue(result.accepted)
        assertEquals("txhash1", result.transactionId)
        assertEquals(1, submitter.calls)
        assertTrue(submitter.waits.isEmpty())
    }

    @Test
    void theKoiosSocketFailureSeenOnPreprodIsRetriedAndSucceeds() {
        ScriptedSubmitter submitter = new ScriptedSubmitter([refused(KOIOS_SOCKET_DOWN), accepted()])

        SubmittedTransaction result = broadcast(submitter)

        assertTrue(result.accepted)
        assertEquals(2, submitter.calls)
    }

    @Test
    void aValidatorRejectionIsFinalBecauseRetryingItOnlyWastesTheFundersTime() {
        ScriptedSubmitter submitter = new ScriptedSubmitter([refused(LEDGER_REFUSAL), accepted()])

        SubmittedTransaction result = broadcast(submitter)

        assertFalse(result.accepted)
        assertTrue(result.message.contains("BadInputsUTxO"), result.message)
        assertEquals(1, submitter.calls)
        assertTrue(submitter.waits.isEmpty())
    }

    @Test
    void anUnreachableBackendIsRetriedRatherThanThrownStraightAway() {
        ScriptedSubmitter submitter = new ScriptedSubmitter([new ConnectException("connection refused"), accepted()])

        assertTrue(broadcast(submitter).accepted)
        assertEquals(2, submitter.calls)
    }

    @Test
    void anOutageThatOutlastsEveryAttemptIsReportedWithItsCause() {
        ScriptedSubmitter submitter = new ScriptedSubmitter([new ConnectException("connection refused")])

        IllegalStateException thrown = assertThrows(IllegalStateException) { broadcast(submitter) }

        assertTrue(thrown.message.contains("after ${TransactionSubmitter.MAX_ATTEMPTS} attempts"), thrown.message)
        assertEquals(TransactionSubmitter.MAX_ATTEMPTS, submitter.calls)
    }

    @Test
    void aRefusalThatOutlastsEveryAttemptComesBackRatherThanThrowing() {
        ScriptedSubmitter submitter = new ScriptedSubmitter([refused(KOIOS_SOCKET_DOWN)])

        SubmittedTransaction result = broadcast(submitter)

        assertFalse(result.accepted)
        assertTrue(result.message.contains("TxCmdTxSubmitConnectionError"), result.message)
        assertEquals(TransactionSubmitter.MAX_ATTEMPTS, submitter.calls)
    }

    @Test
    void eachRetryWaitsLongerThanTheLast() {
        ScriptedSubmitter submitter = new ScriptedSubmitter([refused(KOIOS_SOCKET_DOWN)])

        broadcast(submitter)

        assertEquals(TransactionSubmitter.MAX_ATTEMPTS - 1, submitter.waits.size())
        assertTrue(submitter.waits[1] > submitter.waits[0], submitter.waits.toString())
    }

    @Test
    void infrastructureIsToldApartFromTheLedgerByWhatTheNodeSaid() {
        assertTrue(TransactionSubmitter.worthRetrying(KOIOS_SOCKET_DOWN))
        assertTrue(TransactionSubmitter.worthRetrying("502 Bad Gateway"))
        assertTrue(TransactionSubmitter.worthRetrying("Read timed out"))
        assertTrue(TransactionSubmitter.worthRetrying("CONNECTION RESET by peer"))

        assertFalse(TransactionSubmitter.worthRetrying(LEDGER_REFUSAL))
        assertFalse(TransactionSubmitter.worthRetrying("ValueNotConservedUTxO"))
        assertFalse(TransactionSubmitter.worthRetrying("OutsideValidityIntervalUTxO"))
        assertFalse(TransactionSubmitter.worthRetrying("ScriptWitnessNotValidatingUTXOW"))
        assertFalse(TransactionSubmitter.worthRetrying(null))
        assertFalse(TransactionSubmitter.worthRetrying(""))
    }

    @Test
    void anAmountThatMerelyContainsATransportNumberIsNotMistakenForAnOutage() {
        assertFalse(TransactionSubmitter.worthRetrying(
                "ValueNotConservedUTxO consumed 502503504 lovelace produced 999 lovelace"))
    }
}
