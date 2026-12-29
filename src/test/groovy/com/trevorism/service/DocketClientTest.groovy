package com.trevorism.service

import com.trevorism.http.util.HttpResponseBodyException
import com.trevorism.https.SecureHttpClient
import com.trevorism.model.WorkItem
import jakarta.inject.Provider
import org.junit.jupiter.api.Test

import javax.net.ssl.SSLSession
import java.net.http.HttpClient
import java.net.http.HttpHeaders
import java.net.http.HttpRequest
import java.net.http.HttpResponse

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class DocketClientTest {

    static final String DOCKET = "https://docket.project.trevorism.com"
    static final String OPEN_ITEM = """{"id":"917267905328938830","ref":"github:trevorism/attest#42",
        "tracker":"github:trevorism/attest","title":"Deploys flake","url":"https://github.com/trevorism/attest/issues/42",
        "state":"open","optedOut":false,"aFieldFromALaterDocket":1}"""

    static class Canned implements HttpResponse<String> {
        int status
        String text

        @Override int statusCode() { return status }
        @Override String body() { return text }
        @Override HttpRequest request() { return null }
        @Override Optional<HttpResponse<String>> previousResponse() { return Optional.empty() }
        @Override HttpHeaders headers() { return HttpHeaders.of([:], { a, b -> true }) }
        @Override Optional<SSLSession> sslSession() { return Optional.empty() }
        @Override URI uri() { return null }
        @Override HttpClient.Version version() { return HttpClient.Version.HTTP_1_1 }
    }

    static class ScriptedDocket extends DocketClient {
        List<Canned> answers = []
        List<String> asked = []
        long time = 1_000_000L

        ScriptedDocket(Provider<SecureHttpClient> caller = null) {
            super("${DOCKET}/", caller)
        }

        @Override
        protected HttpResponse<String> send(HttpRequest request) {
            asked << request.uri().toString()
            if (!answers) {
                throw new IOException("connection refused")
            }
            return answers.size() > 1 ? answers.remove(0) : answers[0]
        }

        @Override
        protected long clock() {
            return time
        }

        ScriptedDocket answering(int status, String body) {
            answers << new Canned(status: status, text: body)
            return this
        }
    }

    static Provider<SecureHttpClient> caller(Closure<String> post, List<List<String>> posted = []) {
        SecureHttpClient client = [post: { String url, String body ->
            posted << [url, body]
            return post(url, body)?.toString()
        }] as SecureHttpClient
        return { -> client } as Provider<SecureHttpClient>
    }

    static Closure<String> refusing(int status, String body) {
        return { String url, String json -> throw new RuntimeException(new HttpResponseBodyException(status, "refused", body)) }
    }

    @Test
    void describingAsksDocketWithTheReferenceEscaped() {
        ScriptedDocket docket = new ScriptedDocket().answering(200, OPEN_ITEM)

        WorkItem item = docket.describe(" github:trevorism/attest#42 ")

        assertEquals("${DOCKET}/api/item?ref=github%3Atrevorism%2Fattest%2342".toString(), docket.asked[0])
        assertEquals("Deploys flake", item.title)
        assertEquals("work:917267905328938830", item.feedName)
        assertEquals("393137323637393035333238393338383330", item.subjectHex)
        assertTrue(item.fundable)
    }

    @Test
    void aClosedOrOptedOutItemIsNotFundable() {
        assertFalse(new WorkItem(state: "closed").fundable)
        assertFalse(new WorkItem(state: "open", optedOut: true).fundable)
        assertNull(new WorkItem(state: "open").feedName)
    }

    @Test
    void docketsRefusalOfAReferenceIsTheCallersMistake() {
        ScriptedDocket docket = new ScriptedDocket().answering(400, '{"message":"\'trevorism/attest#42\' is not a work item reference"}')

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { docket.describe("trevorism/attest#42") }
        assertTrue(thrown.message.contains("is not a work item reference"), thrown.message)
    }

    @Test
    void docketFailingUpstreamIsAFailureThatQuotesIt() {
        ScriptedDocket docket = new ScriptedDocket().answering(502, '{"message":"Could not reach GitHub"}')

        IllegalStateException thrown = assertThrows(IllegalStateException) { docket.describe("github:a/b#1") }
        assertTrue(thrown.message.contains("Could not reach GitHub"), thrown.message)
    }

    @Test
    void anUnreachableDocketSaysSo() {
        IllegalStateException thrown = assertThrows(IllegalStateException) { new ScriptedDocket().describe("github:a/b#1") }
        assertTrue(thrown.message.contains("connection refused"), thrown.message)
    }

    @Test
    void registeringPostsTheReferenceAsTheCallerAndRemembersTheItem() {
        List<List<String>> posted = []
        ScriptedDocket docket = new ScriptedDocket(caller({ String url, String body -> OPEN_ITEM }, posted))

        WorkItem item = docket.register("https://github.com/trevorism/attest/issues/42")
        WorkItem again = docket.registered("917267905328938830")

        assertEquals("${DOCKET}/api/item".toString(), posted[0][0])
        assertEquals('{"ref":"https://github.com/trevorism/attest/issues/42"}', posted[0][1])
        assertEquals("917267905328938830", item.id)
        assertEquals("Deploys flake", again.title)
        assertTrue(docket.asked.isEmpty(), "a freshly registered item needs no second lookup")
    }

    @Test
    void aRegistrationDocketRefusesCarriesDocketsReason() {
        ScriptedDocket docket = new ScriptedDocket(caller(refusing(400,
                '{"message":"github:trevorism/attest#42 is already closed, so a bounty locked now could never pay"}')))

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { docket.register("github:trevorism/attest#42") }
        assertTrue(thrown.message.contains("already closed"), thrown.message)
    }

    @Test
    void aSessionDocketWillNotAcceptIsToldToLogInAgain() {
        ScriptedDocket docket = new ScriptedDocket(caller(refusing(401, "")))

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) { docket.register("github:trevorism/attest#42") }
        assertTrue(thrown.message.contains("log in again"), thrown.message)
    }

    @Test
    void aRegistrationThatFailsUpstreamIsAFailure() {
        ScriptedDocket docket = new ScriptedDocket(caller(refusing(502, '{"message":"Could not read the secret"}')))

        IllegalStateException thrown = assertThrows(IllegalStateException) { docket.register("github:trevorism/attest#42") }
        assertTrue(thrown.message.contains("Could not read the secret"), thrown.message)
    }

    @Test
    void aRegisteredItemIsRememberedForTenMinutesThenAskedForAgain() {
        ScriptedDocket docket = new ScriptedDocket().answering(200, OPEN_ITEM)

        docket.registered("917267905328938830")
        docket.time += DocketClient.REMEMBERED_FOR_MILLIS - 1
        docket.registered("917267905328938830")
        assertEquals(1, docket.asked.size())

        docket.time += 1
        docket.registered("917267905328938830")
        assertEquals(2, docket.asked.size())
        assertEquals("${DOCKET}/api/item/917267905328938830".toString(), docket.asked[1])
    }

    @Test
    void anIdDocketDoesNotKnowHasNoItemOrResolution() {
        ScriptedDocket docket = new ScriptedDocket().answering(404, "")

        assertNull(docket.registered("1"))
        assertNull(docket.resolution("1"))
    }

    @Test
    void aResolutionIsHandedOnAsDocketWroteIt() {
        ScriptedDocket docket = new ScriptedDocket().answering(200, '{"itemId":"1","resolved":true,"resolvedAt":1798349975000}')

        Map<String, Object> resolution = docket.resolution("1")

        assertEquals("${DOCKET}/api/item/1/resolution".toString(), docket.asked[0])
        assertEquals(true, resolution.resolved)
        assertEquals(1798349975000L, resolution.resolvedAt)
    }

    @Test
    void somethingThatIsNotAnIdIsRefusedBeforeDocketIsAsked() {
        ScriptedDocket docket = new ScriptedDocket()

        assertThrows(IllegalArgumentException) { docket.registered("abc") }
        assertThrows(IllegalArgumentException) { docket.resolution("../1") }
        assertTrue(docket.asked.isEmpty())
    }
}
