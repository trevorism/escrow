package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.Result
import com.bloxbean.cardano.client.backend.model.AssetAddress
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import com.trevorism.model.UtxoReference
import org.junit.jupiter.api.Test
import rest.koios.client.backend.api.base.Result as KoiosResult
import rest.koios.client.backend.api.base.common.UTxO
import rest.koios.client.backend.api.transactions.TransactionsService
import rest.koios.client.backend.factory.BackendService as KoiosClient

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertSame
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class UtxoResolverTest {

    static final Network PREPROD = Networks.preprod()
    static final String OWNER =
            "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3jcu5d8ps7zex2k2xt3uqxgjqnnj83ws8lhrn648jjxtwq2ytjqp"
    static final String TOKEN = "7ba76b4da463398ce8df18cf9070b236e660583c23c9455e24a978746665656431"

    static Utxo ada(String hash, long lovelace) {
        return Utxo.builder()
                .txHash(hash.repeat(32))
                .outputIndex(0)
                .address(OWNER)
                .amount([Amount.lovelace(BigInteger.valueOf(lovelace))])
                .build()
    }

    static Utxo withToken(String hash, long lovelace) {
        return Utxo.builder()
                .txHash(hash.repeat(32))
                .outputIndex(0)
                .address(OWNER)
                .amount([Amount.lovelace(BigInteger.valueOf(lovelace)), Amount.asset(TOKEN, BigInteger.ONE)])
                .build()
    }

    static class StubbedResolver extends UtxoResolver {
        List<Utxo> available = []
        List<AssetAddress> holders = []

        @Override
        protected List<Utxo> utxosAt(Network network, String address) {
            return available
        }

        @Override
        protected List<AssetAddress> holdersOf(Network network, String unit) {
            return holders
        }
    }

    static AssetAddress holder(String address, String quantity) {
        AssetAddress assetAddress = new AssetAddress()
        assetAddress.address = address
        assetAddress.quantity = quantity
        return assetAddress
    }

    static UtxoResolver holding(List<Utxo> available) {
        StubbedResolver resolver = new StubbedResolver()
        resolver.available = available
        return resolver
    }

    static UtxoReference offered(String hash, int index = 0) {
        return new UtxoReference(txHash: hash.repeat(32), outputIndex: index)
    }

    static UTxO indexed(String hash, int index, boolean spent) {
        UTxO utxo = new UTxO()
        utxo.txHash = hash.repeat(32)
        utxo.txIndex = index
        utxo.isSpent = spent
        return utxo
    }

    static KoiosResult<List<UTxO>> answered(List<UTxO> utxos) {
        return KoiosResult.<List<UTxO>> builder().successful(true).code(200).response("OK").value(utxos).build()
    }

    static class LiveResolver extends UtxoResolver {
        Set<String> live = [] as Set
        Map<String, Utxo> onChain = [:]
        List<String> lookedUp = []
        List<String> notes = []
        boolean checked = false

        @Override
        protected void note(String message) {
            notes << message
        }

        @Override
        protected Set<String> liveReferences(Network network, List<UtxoReference> references) {
            checked = true
            return live
        }

        @Override
        Utxo resolve(Network network, String role, UtxoReference reference) {
            lookedUp << reference.describe()
            return onChain[reference.txHash]
        }
    }

    @Test
    void onlyCoinsTheIndexerReportsUnspentAreLive() {
        KoiosResult<List<UTxO>> answer = answered([indexed("aa", 0, true), indexed("bb", 1, false)])

        assertEquals(["bb".repeat(32) + "#1"] as Set, UtxoResolver.liveIn(answer))
    }

    @Test
    void anEmptyAnswerMeansNoneOfTheCoinsAreLive() {
        KoiosResult<List<UTxO>> empty = KoiosResult.<List<UTxO>> builder().successful(false).code(404)
                .response("Response Body is Empty").build()

        assertEquals([] as Set, UtxoResolver.liveIn(empty))
    }

    @Test
    void anIndexerFailureWhileCheckingCoinsIsAFailureRatherThanAnAnswer() {
        KoiosResult<List<UTxO>> failed = KoiosResult.<List<UTxO>> builder().successful(false).code(500).response("down").build()

        assertThrows(IllegalStateException) { UtxoResolver.liveIn(failed) }
    }

    @Test
    void spentAndUnknownCoinsAreLeftOutBeforeAnyIsLookedUp() {
        LiveResolver resolver = new LiveResolver(live: ["bb".repeat(32) + "#0"] as Set,
                onChain: [("aa".repeat(32)): ada("aa", 5_000_000L), ("bb".repeat(32)): ada("bb", 7_000_000L)])

        List<Utxo> kept = resolver.unspentAmong(PREPROD, "funding", [offered("aa"), offered("bb"), offered("cc")])

        assertEquals(["bb".repeat(32)], kept*.txHash)
        assertEquals(["bb".repeat(32) + "#0"], resolver.lookedUp)
    }

    @Test
    void whatTheWalletOfferedAndWhatWasKeptIsReported() {
        LiveResolver resolver = new LiveResolver(live: ["bb".repeat(32) + "#0"] as Set,
                onChain: [("bb".repeat(32)): ada("bb", 7_000_000L)])

        resolver.unspentAmong(PREPROD, "collateral", [offered("aa"), offered("bb"), offered("cc", 2)])

        String expected = "Of the 3 collateral coins the wallet offered, kept [${"bb".repeat(32)}#0] and left out " +
                "[${"aa".repeat(32)}#0, ${"cc".repeat(32)}#2] as spent or unknown"
        assertEquals([expected], resolver.notes)
    }

    @Test
    void noCoinsOfferedAsksTheIndexerNothing() {
        LiveResolver resolver = new LiveResolver()

        assertEquals([], resolver.unspentAmong(PREPROD, "funding", null))
        assertEquals([], resolver.unspentAmong(PREPROD, "funding", []))
        assertTrue(!resolver.checked)
        assertEquals([], resolver.notes)
    }

    @Test
    void everyOfferedCoinIsCheckedInOneQuestionToTheIndexer() {
        List<List<String>> asked = []
        TransactionsService transactions = [getUTxOInfo: { List<String> refs, boolean extended ->
            asked << refs
            return answered([indexed("bb", 0, false)])
        }] as TransactionsService
        KoiosClient client = [getTransactionsService: { -> transactions }] as KoiosClient
        UtxoResolver resolver = new UtxoResolver() {
            @Override
            protected KoiosClient koiosClient(Network network) {
                return client
            }
        }

        assertEquals(["bb".repeat(32) + "#0"] as Set, resolver.liveReferences(PREPROD, [offered("aa"), offered("bb")]))
        assertEquals([["aa".repeat(32) + "#0", "bb".repeat(32) + "#0"]], asked)
    }

    @Test
    void anAddressTheChainHasNeverSeenHoldsNothingRatherThanFailingTheLookup() {
        Result<List<Utxo>> neverUsed = Result.error("Response Body is Empty").withValue([]).code(404)

        assertEquals([], UtxoResolver.outputsIn(neverUsed, OWNER))
    }

    @Test
    void aRealNotFoundFromTheIndexerIsStillAFailureBecauseItMeansTheEndpointIsWrong() {
        Result<List<Utxo>> wrongEndpoint = Result.error("Not Found").withValue([]).code(404)

        assertThrows(IllegalStateException) { UtxoResolver.outputsIn(wrongEndpoint, OWNER) }
    }

    @Test
    void anIndexerThatIsNotAnsweringIsStillAFailure() {
        Result<List<Utxo>> down = Result.error("Bad Gateway").withValue([]).code(502)

        IllegalStateException thrown = assertThrows(IllegalStateException) { UtxoResolver.outputsIn(down, OWNER) }
        assertTrue(thrown.message.contains("Bad Gateway"), thrown.message)
    }

    @Test
    void aSuccessfulLookupHandsBackWhatItFound() {
        Result<List<Utxo>> found = Result.success("OK").withValue([ada("aa", 5_000_000L)]).code(200)

        assertEquals(1, UtxoResolver.outputsIn(found, OWNER).size())
    }

    @Test
    void oneLargeOutputIsEnough() {
        List<Utxo> chosen = holding([ada("aa", 50_000_000L), ada("bb", 2_000_000L)])
                .selectFunding(PREPROD, OWNER)

        assertEquals(1, chosen.size())
        assertEquals("aa".repeat(32), chosen[0].txHash)
    }

    @Test
    void smallOutputsAreGatheredUntilTheyCoverTheTarget() {
        List<Utxo> chosen = holding([ada("aa", 4_000_000L), ada("bb", 4_000_000L), ada("cc", 4_000_000L)])
                .selectFunding(PREPROD, OWNER)

        assertEquals(3, chosen.size())
    }

    @Test
    void plainAdaIsPreferredOverOutputsCarryingTokens() {
        List<Utxo> chosen = holding([withToken("aa", 90_000_000L), ada("bb", 20_000_000L)])
                .selectFunding(PREPROD, OWNER)

        assertEquals(1, chosen.size())
        assertEquals("bb".repeat(32), chosen[0].txHash,
                "a bigger output carrying tokens should not be picked ahead of plain ada that covers the fee")
    }

    @Test
    void anOutputCarryingTokensIsStillUsedWhenPlainAdaRunsOut() {
        List<Utxo> chosen = holding([withToken("aa", 90_000_000L), ada("bb", 2_000_000L)])
                .selectFunding(PREPROD, OWNER)

        assertEquals(2, chosen.size())
        assertEquals("bb".repeat(32), chosen[0].txHash)
    }

    @Test
    void anAddressThatCannotCoverTheFeeIsRefusedWithTheNumbers() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            holding([ada("aa", 1_000_000L)]).selectFunding(PREPROD, OWNER)
        }
        assertTrue(thrown.message.contains("cannot cover the fee"), thrown.message)
        assertTrue(thrown.message.contains("1000000"), thrown.message)
    }

    @Test
    void anEmptyAddressIsRefused() {
        assertThrows(IllegalArgumentException) { holding([]).selectFunding(PREPROD, OWNER) }
    }

    @Test
    void noMoreThanFiveInputsAreEverGathered() {
        List<Utxo> dust = ("a".."j").collect { String letter -> ada(letter, 1_000_000L) }

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            holding(dust).selectFunding(PREPROD, OWNER)
        }
        assertTrue(thrown.message.contains("5000000"),
                "ten dust outputs do add up, but a transaction stuffed with inputs is not the answer")
    }

    @Test
    void theFeedIsFoundByFollowingItsTokenToTheOutputHoldingIt() {
        StubbedResolver resolver = new StubbedResolver()
        resolver.holders = [holder(OWNER, "1")]
        resolver.available = [ada("aa", 5_000_000L), withToken("bb", 2_000_000L)]

        assertEquals("bb".repeat(32), resolver.findHolderOf(PREPROD, TOKEN).txHash)
    }

    @Test
    void aFeedNobodyHoldsIsReportedAsNeverOpenedOrRetired() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            new StubbedResolver().findHolderOf(PREPROD, TOKEN)
        }
        assertTrue(thrown.message.contains("never been opened or has been retired"), thrown.message)
    }

    @Test
    void anIndexThatPointsAtAnAddressWithoutTheTokenIsNotTreatedAsTheCallersFault() {
        StubbedResolver resolver = new StubbedResolver()
        resolver.holders = [holder(OWNER, "1")]
        resolver.available = [ada("aa", 5_000_000L)]

        IllegalStateException thrown = assertThrows(IllegalStateException) {
            resolver.findHolderOf(PREPROD, TOKEN)
        }
        assertTrue(thrown.message.contains("chain index is behind"), thrown.message)
    }

    @Test
    void noAddressAtAllIsRefusedBeforeAnyLookup() {
        assertThrows(IllegalArgumentException) { new UtxoResolver().utxosAt(PREPROD, null) }
    }

    @Test
    void everyLookupOnANetworkReusesOneBackendRatherThanBuildingAnother() {
        UtxoResolver resolver = new UtxoResolver()

        assertSame(resolver.backendService(Networks.preprod()), resolver.backendService(Networks.preprod()),
                "equal Networks hash differently, so a cache keyed by Network kept a new backend per lookup")
    }
}
