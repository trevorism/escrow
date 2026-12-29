package com.trevorism.service

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.trevorism.model.FeedDirectory
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class OracleDirectoryTest {

    static final String ATTEST = "https://attest.project.trevorism.com"
    static final String KEY_HASH = "1752bc1f33e07550b9a92ca694669b28046ec0acc62d4ea75fff2bf0"
    static final String POLICY = "1dc1eb0482c15bc3bc6b120fa00f9d47953e1cce4482a50c14c74a8f"

    static final String PUBLISHER = """{"configured":true,"network":"preprod","keyHash":"${KEY_HASH}",
        "address":"addr_test1qqt490qlx0s8259e4yk2d9rxnv5qgmkq4nrz6n48tlljhu",
        "minBountyLovelace":5000000,"minPublishIntervalMillis":3600000}"""

    static final String ONE_FEED = """[{"feedName":"testsuite:attest:cucumber","feedPolicyId":"${POLICY}",
        "observedAt":1798401555000,"sequence":1,"subjectHex":"36353931363433313231363134383438",
        "utxo":{"outputIndex":0,"txHash":"366e774242c2a54ea9f001333b2763fbb23c5dfd25c001df24de2913d675709c"}}]"""

    static class StubDirectory extends OracleDirectory {
        final Map<String, String> answers
        final List<String> asked = []

        StubDirectory(Map<String, String> answers, String attestUrl = ATTEST) {
            super(attestUrl)
            this.answers = answers
        }

        @Override
        protected JsonNode read(String url, String what) {
            asked << url
            String answer = answers.find { String match, String body -> url.contains(match) }?.value
            if (answer == null) {
                throw new IllegalStateException("Could not reach the oracle for ${what}: nothing stubbed")
            }
            return new ObjectMapper().readTree(answer)
        }
    }

    static final String SCRIPT = """{"network":"preprod","publisherKeyHash":"${KEY_HASH}",
        "oracleAddress":"addr_test1wpef5jhyeafnn467hqj06swcye7djwsf2lgxjvww9wemtxgswh7ez",
        "oracleScriptHash":"729a4ae4cf5339d75eb824fd41d8267cd93a0957d06931ce2bb3b599","feedPolicyId":"${POLICY}"}"""

    static StubDirectory serving(String publisher = PUBLISHER, String feeds = ONE_FEED, String script = SCRIPT) {
        return new StubDirectory(["/api/oracle/publisher": publisher, "/api/oracle/script": script,
                                  "/api/oracle/feeds": feeds])
    }

    @Test
    void theOracleIsAskedWhoItIsBeforeItIsAskedWhatItPublishes() {
        StubDirectory directory = serving()

        directory.on("preprod")

        assertEquals(3, directory.asked.size())
        assertTrue(directory.asked[0].contains("/api/oracle/publisher"), directory.asked[0])
        assertTrue(directory.asked[1].contains("/api/oracle/script?network=preprod&publisherKeyHash=${KEY_HASH}"),
                directory.asked[1])
        assertTrue(directory.asked[2].contains("/api/oracle/feeds"), directory.asked[2])
    }

    @Test
    void theFeedsAreListedForWhicheverPublisherTheOracleSaysItIs() {
        StubDirectory directory = serving()

        FeedDirectory listed = directory.on("preprod")

        assertEquals(KEY_HASH, listed.publisherKeyHash)
        assertTrue(directory.asked[1].contains("publisherKeyHash=${KEY_HASH}"), directory.asked[1])
        assertTrue(directory.asked[1].contains("network=preprod"), directory.asked[1])
    }

    @Test
    void aFeedCarriesEverythingAFunderWouldOtherwiseTranscribe() {
        FeedDirectory listed = serving().on("preprod")

        assertEquals(1, listed.feeds.size())
        assertEquals("testsuite:attest:cucumber", listed.feeds[0].feedName)
        assertEquals(POLICY, listed.feeds[0].feedPolicyId)
        assertEquals("36353931363433313231363134383438", listed.feeds[0].subjectHex)
        assertEquals(1798401555000L, listed.feeds[0].observedAt)
        assertEquals(1L, listed.feeds[0].sequence)
        assertNull(listed.problem)
    }

    @Test
    void theFreshestFeedIsOfferedFirst() {
        StubDirectory directory = serving(PUBLISHER, """[
            {"feedName":"stale","feedPolicyId":"${POLICY}","observedAt":1000,"sequence":9},
            {"feedName":"fresh","feedPolicyId":"${POLICY}","observedAt":9000,"sequence":2},
            {"feedName":"middling","feedPolicyId":"${POLICY}","observedAt":5000,"sequence":4}]""")

        assertEquals(["fresh", "middling", "stale"], directory.on("preprod").feeds.collect { it.feedName })
    }

    @Test
    void anOracleHoldingNoKeyHasNothingToOfferAndSaysWhy() {
        StubDirectory directory = serving("""{"configured":false,"network":"preprod"}""")

        FeedDirectory listed = directory.on("preprod")

        assertTrue(listed.feeds.isEmpty())
        assertTrue(listed.problem.contains("no publisher key"), listed.problem)
        assertEquals(1, directory.asked.size())
    }

    @Test
    void anOracleThatCannotReachItsOwnKeyPassesThatReasonAlong() {
        StubDirectory directory = serving(
                """{"configured":true,"network":"preprod","problem":"the server answered 403"}""")

        assertTrue(directory.on("preprod").problem.contains("403"), directory.on("preprod").problem)
    }

    @Test
    void anUnreachableOracleLeavesTheFunderToTypeItInRatherThanFailing() {
        StubDirectory directory = new StubDirectory([:])

        FeedDirectory listed = directory.on("preprod")

        assertTrue(listed.feeds.isEmpty())
        assertTrue(listed.problem.contains("Could not reach the oracle"), listed.problem)
        assertEquals("preprod", listed.network)
    }

    @Test
    void anOracleNamingSomethingThatIsNotAKeyHashIsNotTrusted() {
        StubDirectory directory = serving("""{"configured":true,"keyHash":"../../api/secret"}""")

        FeedDirectory listed = directory.on("preprod")

        assertTrue(listed.problem.contains("not a key hash"), listed.problem)
        assertEquals(1, directory.asked.size())
    }

    @Test
    void anUnknownNetworkIsRefusedBeforeTheOracleIsCalledAtAll() {
        StubDirectory directory = serving()

        assertThrows(IllegalArgumentException) { directory.on("notanetwork") }
        assertTrue(directory.asked.isEmpty())
    }

    @Test
    void whatTheOracleWillBotherToSettleTravelsWithTheFeedsSoAFunderSeesItBeforeLocking() {
        FeedDirectory listed = serving().on("preprod")

        assertEquals(5000000L, listed.minBountyLovelace)
    }

    @Test
    void anOlderOracleThatNamesNoFloorsIsTreatedAsHavingNoneRatherThanAsBroken() {
        StubDirectory directory = serving("""{"configured":true,"network":"preprod","keyHash":"${KEY_HASH}"}""")

        FeedDirectory listed = directory.on("preprod")

        assertEquals(0L, listed.minBountyLovelace)
        assertEquals(1, listed.feeds.size())
        assertNull(listed.problem)
    }

    @Test
    void aNonsenseFloorIsFlattenedRatherThanWarnedAbout() {
        StubDirectory directory = serving("""{"configured":true,"keyHash":"${KEY_HASH}",
            "minBountyLovelace":-9}""")

        assertEquals(0L, directory.on("preprod").minBountyLovelace)
    }

    @Test
    void aFloorThatIsNotANumberIsFlattenedRatherThanWarnedAbout() {
        StubDirectory directory = serving("""{"configured":true,"keyHash":"${KEY_HASH}",
            "minBountyLovelace":"plenty"}""")

        assertEquals(0L, directory.on("preprod").minBountyLovelace)
    }

    @Test
    void aTrailingSlashOnTheConfiguredUrlDoesNotDoubleUp() {
        StubDirectory directory = new StubDirectory(
                ["/api/oracle/publisher": PUBLISHER, "/api/oracle/script": SCRIPT, "/api/oracle/feeds": ONE_FEED],
                "${ATTEST}///")

        directory.on("preprod")

        assertEquals("${ATTEST}/api/oracle/publisher?network=preprod".toString(), directory.asked[0])
    }

    @Test
    void theFeedPolicyComesFromTheOraclesScriptsSoItIsKnownBeforeAnyFeedIsOpen() {
        FeedDirectory listed = serving(PUBLISHER, "[]").on("preprod")

        assertEquals(POLICY, listed.feedPolicyId)
        assertTrue(listed.feeds.isEmpty())
        assertNull(listed.problem)
    }

    @Test
    void scriptsWithoutAFeedPolicyAreAProblemRatherThanAGuess() {
        FeedDirectory listed = serving(PUBLISHER, ONE_FEED, """{"network":"preprod"}""").on("preprod")

        assertNull(listed.feedPolicyId)
        assertTrue(listed.problem.contains("feed policy"), listed.problem)
    }
}
