package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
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

        @Override
        protected List<Utxo> utxosAt(Network network, String address) {
            return available
        }
    }

    static UtxoResolver holding(List<Utxo> available) {
        StubbedResolver resolver = new StubbedResolver()
        resolver.available = available
        return resolver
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
    void noAddressAtAllIsRefusedBeforeAnyLookup() {
        assertThrows(IllegalArgumentException) { new UtxoResolver().utxosAt(PREPROD, null) }
    }
}
