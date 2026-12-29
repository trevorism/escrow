package com.trevorism.service

import org.junit.jupiter.api.Test

import java.net.http.HttpRequest
import java.net.http.HttpResponse

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class WorkCheckTest {

    static class ScriptedCheck extends WorkCheck {
        DocketClientTest.Canned answer
        List<HttpRequest> sent = []

        ScriptedCheck(int status, String body) {
            super("https://attest.project.trevorism.com/")
            this.answer = new DocketClientTest.Canned(status: status, text: body)
        }

        @Override
        protected HttpResponse<String> send(HttpRequest request) {
            sent << request
            return answer
        }
    }

    @Test
    void theOracleIsAskedToCheckThatItemOnThatNetwork() {
        ScriptedCheck checks = new ScriptedCheck(200, '{"network":"preprod","considered":1,"declined":["work:1 waits on a payout claim"]}')

        Map<String, Object> answer = checks.check("preprod", "917267905328938830")

        assertEquals("https://attest.project.trevorism.com/api/observation/work/917267905328938830/check?network=preprod",
                checks.sent[0].uri().toString())
        assertEquals("POST", checks.sent[0].method())
        assertEquals(1, answer.considered)
        assertEquals(["work:1 waits on a payout claim"], answer.declined)
    }

    @Test
    void theOraclesRefusalIsTheCallersMistake() {
        assertThrows(IllegalArgumentException) {
            new ScriptedCheck(400, '{"message":"\'x\' is not a docket item id"}').check("preprod", "1")
        }
    }

    @Test
    void anOracleThatCannotCheckSaysWhy() {
        IllegalStateException thrown = assertThrows(IllegalStateException) {
            new ScriptedCheck(422, '{"message":"This deployment cannot reach the publisher key"}').check("preprod", "1")
        }
        assertTrue(thrown.message.contains("cannot reach the publisher key"), thrown.message)
    }

    @Test
    void somethingThatIsNotAnItemOrANetworkIsRefusedBeforeTheOracleIsAsked() {
        ScriptedCheck checks = new ScriptedCheck(200, '{}')

        assertThrows(IllegalArgumentException) { checks.check("preprod", "1/../../refresh") }
        assertThrows(IllegalArgumentException) { checks.check("testnet", "1") }
        assertTrue(checks.sent.isEmpty())
    }
}
