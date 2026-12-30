package com.trevorism.controller

import com.bloxbean.cardano.client.common.model.Networks
import com.trevorism.contract.BountyContract
import com.trevorism.model.BountyScript
import com.trevorism.model.ClaimRequest
import com.trevorism.model.ErrorResponse
import com.trevorism.model.LockRequest
import com.trevorism.model.RefundRequest
import com.trevorism.model.SubmitRequest
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.UnsignedTransaction
import com.trevorism.service.BountyLimits
import com.trevorism.service.BountyService
import com.trevorism.service.FeeSchedule
import com.trevorism.service.SettlementFeeTerms
import com.trevorism.service.OracleDirectory
import com.trevorism.service.PublishedAttestationReader
import com.trevorism.service.TransactionSubmitter
import com.trevorism.service.UtxoResolver
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertTrue

class BountyControllerTest {

    static class StubService extends BountyService {
        StubService() {
            super(new BountyContract(), null, new UtxoResolver(), new PublishedAttestationReader(), null, null,
                    BountyLimits.NONE)
        }

        @Override
        BountyScript describe(String network) {
            return new BountyScript(network, "addr_test1stub", "hash")
        }

        @Override
        UnsignedTransaction prepareLock(LockRequest request) {
            return new UnsignedTransaction("lockcbor", request.network, "sign it")
        }

        @Override
        UnsignedTransaction prepareClaim(ClaimRequest request) {
            return new UnsignedTransaction("claimcbor", request.network, "sign it")
        }

        @Override
        UnsignedTransaction prepareRefund(RefundRequest request) {
            return new UnsignedTransaction("refundcbor", request.network, "sign it")
        }
    }

    static class StubSubmitter extends TransactionSubmitter {
        StubSubmitter() {
            super(new BountyContract())
        }

        @Override
        SubmittedTransaction submit(SubmitRequest request) {
            return new SubmittedTransaction("txid", request.network, true, null)
        }
    }

    private final BountyController controller = new BountyController(new StubService(), new StubSubmitter(), new FeeSchedule(new OracleDirectory("https://attest.project.trevorism.com"), new SettlementFeeTerms("", 600000L, 100L, 1000000L), BountyLimits.NONE))

    @Test
    void scriptReportsWhereBountiesLive() {
        assertEquals("addr_test1stub", controller.script("preprod").address)
    }

    @Test
    void lockReturnsCborToSign() {
        assertEquals("lockcbor", controller.lock(new LockRequest(network: "preprod")).cborHex)
    }

    @Test
    void claimReturnsCborToSign() {
        assertEquals("claimcbor", controller.claim(new ClaimRequest(network: "preprod")).cborHex)
    }

    @Test
    void refundReturnsCborToSign() {
        assertEquals("refundcbor", controller.refund(new RefundRequest(network: "preprod")).cborHex)
    }

    @Test
    void theRealServiceStillAnswersTheScriptQuery() {
        BountyContract contract = new BountyContract()
        BountyService service = new BountyService(contract, null, new UtxoResolver(), new PublishedAttestationReader(), null, null, BountyLimits.NONE)

        assertEquals(contract.scriptAddress(Networks.preprod()), service.describe("preprod").address)
    }

    @Test
    void submitReportsTheTransactionId() {
        assertEquals("txid", controller.submit(new SubmitRequest(network: "preprod")).transactionId)
    }

    @Test
    void aBadRequestCarriesTheReasonBack() {
        HttpResponse<ErrorResponse> response = new InvalidRequestHandler()
                .handle(HttpRequest.GET("/api/bounty/script"), new IllegalArgumentException("no such network"))

        assertEquals(HttpStatus.BAD_REQUEST, response.status)
        assertEquals("no such network", response.body().message)
    }

    @Test
    void anUnbuildableTransactionIsUnprocessableRatherThanAnError() {
        HttpResponse<ErrorResponse> response = new UnbuildableTransactionHandler()
                .handle(HttpRequest.POST("/api/bounty/claim", ""), new IllegalStateException("the validator rejects this transaction"))

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.status)
        assertTrue(response.body().message.contains("validator rejects"))
    }
}
