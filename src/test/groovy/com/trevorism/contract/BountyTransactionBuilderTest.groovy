package com.trevorism.contract

import com.bloxbean.cardano.client.address.AddressProvider
import com.bloxbean.cardano.client.address.Credential
import com.bloxbean.cardano.client.api.ProtocolParamsSupplier
import com.bloxbean.cardano.client.api.TransactionProcessor
import com.bloxbean.cardano.client.api.UtxoSupplier
import com.bloxbean.cardano.client.api.common.OrderEnum
import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.ProtocolParams
import com.bloxbean.cardano.client.api.model.Result
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.quicktx.QuickTxBuilder
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionInput
import com.bloxbean.cardano.client.util.HexUtil
import com.trevorism.model.FeeOwed
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class BountyTransactionBuilderTest {

    static final String FUNDER =
            "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3jcu5d8ps7zex2k2xt3uqxgjqnnj83ws8lhrn648jjxtwq2ytjqp"

    private static BountyDatum datum() {
        return new BountyDatum(
                funderKeyHash: BountyCodecTest.FUNDER,
                feedPolicyId: BountyCodecTest.FEED_POLICY,
                feedName: "testsuite:acceptance",
                subjectHex: "1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2",
                required: "pass",
                deadline: 1767225600000L,
                openedAt: 1767135600000L)
    }

    private static class StubbedBuilder extends BountyTransactionBuilder {
        StubbedBuilder() { super(new BountyContract()) }

        @Override
        protected QuickTxBuilder quickTxBuilder(Network network) {
            return new QuickTxBuilder(utxoSupplier(), protocolParamsSupplier(), transactionProcessor())
        }

        private static UtxoSupplier utxoSupplier() {
            Utxo utxo = Utxo.builder()
                    .txHash("d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4")
                    .outputIndex(0)
                    .address(FUNDER)
                    .amount([Amount.lovelace(BigInteger.valueOf(500_000_000L))])
                    .build()
            return new UtxoSupplier() {
                @Override
                List<Utxo> getPage(String address, Integer nrOfItems, Integer page, OrderEnum order) {
                    return page == 0 ? [utxo] : []
                }

                @Override
                Optional<Utxo> getTxOutput(String txHash, int outputIndex) {
                    return Optional.of(utxo)
                }
            }
        }

        static ProtocolParamsSupplier protocolParamsSupplier() {
            ProtocolParams params = new ProtocolParams()
            params.setMinFeeA(44)
            params.setMinFeeB(155381)
            params.setCoinsPerUtxoSize("4310")
            params.setMaxTxSize(16384)
            params.setMaxValSize("5000")
            params.setKeyDeposit("2000000")
            params.setPoolDeposit("500000000")
            return { -> params } as ProtocolParamsSupplier
        }

        static TransactionProcessor transactionProcessor() {
            return { byte[] cbor -> Result.success("stub") } as TransactionProcessor
        }
    }

    static final String WALLETS_OTHER_ADDRESS = AddressProvider.getEntAddress(
            Credential.fromKey("32c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dc"), Networks.preprod()).toBech32()

    private static Utxo walletCoin(String txHashByte, long lovelace) {
        return Utxo.builder()
                .txHash(txHashByte.repeat(32))
                .outputIndex(1)
                .address(WALLETS_OTHER_ADDRESS)
                .amount([Amount.lovelace(BigInteger.valueOf(lovelace))])
                .build()
    }

    private static class WalletBuilder extends BountyTransactionBuilder {
        private final List<Utxo> chain

        WalletBuilder(List<Utxo> chain) {
            super(new BountyContract())
            this.chain = chain
        }

        @Override
        protected QuickTxBuilder quickTxBuilder(Network network) {
            List<Utxo> all = chain
            UtxoSupplier keptAtTheirOwnAddresses = new UtxoSupplier() {
                @Override
                List<Utxo> getPage(String address, Integer nrOfItems, Integer page, OrderEnum order) {
                    return page == 0 ? all.findAll { it.address == address } : []
                }

                @Override
                Optional<Utxo> getTxOutput(String txHash, int outputIndex) {
                    return Optional.ofNullable(all.find { it.txHash == txHash && it.outputIndex == outputIndex })
                }
            }
            return new QuickTxBuilder(keptAtTheirOwnAddresses, StubbedBuilder.protocolParamsSupplier(),
                    StubbedBuilder.transactionProcessor())
        }
    }

    private static Set<String> inputsOf(Transaction transaction) {
        return transaction.body.inputs.collect { TransactionInput input -> "${input.transactionId}#${input.index}".toString() } as Set
    }

    private final BountyTransactionBuilder builder = new StubbedBuilder()

    @Test
    void aLockSpendsTheWalletsCoinsEvenWhenTheFunderAddressHoldsNothing() {
        List<Utxo> coins = [walletCoin("e1", 30_000_000L), walletCoin("e2", 30_000_000L)]

        String cbor = new WalletBuilder(coins).prepareLock("preprod", FUNDER, new BigDecimal("50"), datum(), 100_000L, null, coins)
        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))

        String scriptAddress = new BountyContract().scriptAddress(Networks.preprod())
        assertEquals(["e1".repeat(32) + "#1", "e2".repeat(32) + "#1"] as Set, inputsOf(transaction))
        assertEquals(BigInteger.valueOf(50_000_000L), transaction.body.outputs.find { it.address == scriptAddress }.value.coin)
        assertEquals(BigInteger.valueOf(10_000_000L) - transaction.body.fee,
                transaction.body.outputs.find { it.address == FUNDER }.value.coin, "the change goes back to the funder")
    }

    @Test
    void aLockOwingAFeePaysItOutOfTheWalletsCoins() {
        List<Utxo> coins = [walletCoin("e1", 60_000_000L)]
        FeeOwed fee = new FeeOwed(address: PLATFORM, lovelace: BigInteger.valueOf(2_250_000L))

        String cbor = new WalletBuilder(coins).prepareLock("preprod", FUNDER, new BigDecimal("50"), datum(), 100_000L, fee, coins)
        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))

        assertEquals(["e1".repeat(32) + "#1"] as Set, inputsOf(transaction))
        assertEquals(BigInteger.valueOf(2_250_000L), transaction.body.outputs.find { it.address == PLATFORM }.value.coin)
    }

    @Test
    void coinsThatCannotCoverTheRewardAndFeeAreRefusedBeforeBuilding() {
        List<Utxo> coins = [walletCoin("e1", 20_000_000L), walletCoin("e2", 30_000_000L)]
        FeeOwed fee = new FeeOwed(address: PLATFORM, lovelace: BigInteger.valueOf(2_250_000L))

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            new WalletBuilder(coins).prepareLock("preprod", FUNDER, new BigDecimal("50"), datum(), 100_000L, fee, coins)
        }
        assertTrue(thrown.message.contains("50 ADA") && thrown.message.contains("52.25 ADA"), thrown.message)
    }

    @Test
    void lockTransactionPaysTheScriptAddressWithAnInlineDatum() {
        String cbor = builder.prepareLock("preprod", FUNDER, new BigDecimal("50"), datum(), 100_000L)
        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))

        String scriptAddress = new BountyContract().scriptAddress(Networks.preprod())
        def locked = transaction.body.outputs.find { it.address == scriptAddress }

        assertTrue(locked != null, "expected an output to the bounty script address")
        assertEquals(BigInteger.valueOf(50_000_000L), locked.value.coin)
        assertTrue(locked.inlineDatum != null, "the locked output must carry an inline datum")
    }

    static final String PLATFORM =
            "addr_test1qqt490qlx0s8259e4yk2d9rxnv5qgmkq4nrz6n48tlljhuq90y0vqkxpry20pkv2sd7rw26ezkde85jswcahr2k0zpdq3u2ehc"

    @Test
    void aLockOwingASettlementFeePaysItAlongsideTheFullReward() {
        FeeOwed fee = new FeeOwed(address: PLATFORM, lovelace: BigInteger.valueOf(1_100_000L))

        String cbor = builder.prepareLock("preprod", FUNDER, new BigDecimal("50"), datum(), 100_000L, fee)
        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))

        String scriptAddress = new BountyContract().scriptAddress(Networks.preprod())
        assertEquals(BigInteger.valueOf(50_000_000L), transaction.body.outputs.find { it.address == scriptAddress }.value.coin)
        assertEquals(BigInteger.valueOf(1_100_000L), transaction.body.outputs.find { it.address == PLATFORM }.value.coin)
    }

    @Test
    void aLockOwingNoFeePaysOnlyTheScriptAndTheFundersChange() {
        String cbor = builder.prepareLock("preprod", FUNDER, new BigDecimal("50"), datum(), 100_000L)
        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))

        String scriptAddress = new BountyContract().scriptAddress(Networks.preprod())
        assertEquals([scriptAddress, FUNDER] as Set, transaction.body.outputs.collect { it.address } as Set)
    }

    @Test
    void lockTransactionIsUnsigned() {
        String cbor = builder.prepareLock("preprod", FUNDER, new BigDecimal("50"), datum(), 100_000L)
        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))
        assertTrue(!transaction.witnessSet?.vkeyWitnesses, "the API must never sign; the wallet does")
    }

    @Test
    void lockTransactionCarriesTheRequestedTtl() {
        String cbor = builder.prepareLock("preprod", FUNDER, new BigDecimal("50"), datum(), 100_000L)
        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))
        assertEquals(100_000L, transaction.body.ttl)
    }

    @Test
    void rejectsMainnetAddressOnPreprod() {
        assertThrows(IllegalArgumentException) {
            builder.prepareLock("preprod", "addr1qxyz", new BigDecimal("50"), datum(), 100_000L)
        }
    }

    @Test
    void rejectsUnknownNetwork() {
        assertThrows(IllegalArgumentException) {
            builder.prepareLock("devnet", FUNDER, new BigDecimal("50"), datum(), 100_000L)
        }
    }

    @Test
    void rejectsNonPositiveReward() {
        assertThrows(IllegalArgumentException) { BountyTransactionBuilder.toLovelace(BigDecimal.ZERO) }
        assertThrows(IllegalArgumentException) { BountyTransactionBuilder.toLovelace(new BigDecimal("-1")) }
    }

    @Test
    void rejectsSubLovelacePrecision() {
        assertThrows(ArithmeticException) { BountyTransactionBuilder.toLovelace(new BigDecimal("1.0000001")) }
    }

    @Test
    void convertsAdaToLovelaceExactly() {
        assertEquals(BigInteger.valueOf(1_500_000L), BountyTransactionBuilder.toLovelace(new BigDecimal("1.5")))
    }
}
