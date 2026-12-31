package com.trevorism.contract

import com.bloxbean.cardano.client.address.AddressProvider
import com.bloxbean.cardano.client.address.Credential
import com.bloxbean.cardano.client.api.ProtocolParamsSupplier
import com.bloxbean.cardano.client.api.ScriptSupplier
import com.bloxbean.cardano.client.api.TransactionEvaluator
import com.bloxbean.cardano.client.api.TransactionProcessor
import com.bloxbean.cardano.client.api.UtxoSupplier
import com.bloxbean.cardano.client.api.common.OrderEnum
import com.bloxbean.cardano.client.api.model.Amount
import com.bloxbean.cardano.client.api.model.ProtocolParams
import com.bloxbean.cardano.client.api.model.Result
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.plutus.spec.BigIntPlutusData
import com.bloxbean.cardano.client.plutus.spec.BytesPlutusData
import com.bloxbean.cardano.client.plutus.spec.ConstrPlutusData
import com.bloxbean.cardano.client.plutus.spec.PlutusData
import com.bloxbean.cardano.client.quicktx.QuickTxBuilder
import com.bloxbean.cardano.client.transaction.spec.Transaction
import com.bloxbean.cardano.client.transaction.spec.TransactionInput
import com.bloxbean.cardano.client.util.HexUtil
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import scalus.bloxbean.ScalusTransactionEvaluator
import scalus.cardano.ledger.SlotConfig

import java.nio.charset.StandardCharsets
import java.time.Instant

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class ClaimRefundEvaluationTest {

    static final String CLAIMANT =
            "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3jcu5d8ps7zex2k2xt3uqxgjqnnj83ws8lhrn648jjxtwq2ytjqp"
    static final String FUNDER_ADDRESS = CLAIMANT
    static final String FUNDER_KEY_HASH = "9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e"
    static final String WALLETS_OTHER_ADDRESS = AddressProvider.getEntAddress(
            Credential.fromKey("32c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dc"), Networks.preprod()).toBech32()
    static final String FEED_POLICY = "7ba76b4da463398ce8df18cf9070b236e660583c23c9455e24a97874"
    static final String FEED_NAME = "testsuite:acceptance"
    static final String SUBJECT = "1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2"

    static final long OBSERVED_AT = 1767139200000L
    static final long OPENED_AT = OBSERVED_AT - 3_600_000L
    static final long DEADLINE = OBSERVED_AT + 86_400_000L
    static final BigInteger LOCKED = BigInteger.valueOf(50_000_000L)

    static final BountyContract CONTRACT = new BountyContract()

    static ProtocolParams protocolParams() {
        InputStream stream = ClaimRefundEvaluationTest.classLoader.getResourceAsStream("preprod-protocol-params.json")
        return new ObjectMapper().readValue(stream, ProtocolParams)
    }

    private static long slotAt(long posixMillis) {
        return SlotConfig.preprod().instantToSlot(Instant.ofEpochMilli(posixMillis))
    }

    private static String feedUnit() {
        return FEED_POLICY + HexUtil.encodeHexString(FEED_NAME.getBytes(StandardCharsets.UTF_8))
    }

    private static BountyDatum bountyDatum(long openedAt) {
        return new BountyDatum(
                funderKeyHash: FUNDER_KEY_HASH,
                feedPolicyId: FEED_POLICY,
                feedName: FEED_NAME,
                subjectHex: SUBJECT,
                required: "pass",
                deadline: DEADLINE,
                openedAt: openedAt)
    }

    static AttestationPayload payload(String result = "pass", String payee = CLAIMANT) {
        return new AttestationPayload(
                feedId: FEED_NAME,
                subjectHex: SUBJECT,
                result: result,
                payeeAddress: payee,
                observedAt: OBSERVED_AT,
                nonceHex: "0102030405060708")
    }

    static Utxo bountyUtxo(long openedAt = OPENED_AT) {
        return Utxo.builder()
                .txHash("aa".repeat(32))
                .outputIndex(0)
                .address(CONTRACT.scriptAddress(Networks.preprod()))
                .amount([Amount.lovelace(LOCKED)])
                .inlineDatum(HexUtil.encodeHexString(
                        BountyCodec.serialize(BountyCodec.toPlutusData(bountyDatum(openedAt)))))
                .build()
    }

    static Utxo feedUtxo(AttestationPayload forPayload) {
        PlutusData attestation = ConstrPlutusData.of(0,
                BytesPlutusData.of(FEED_NAME.getBytes(StandardCharsets.UTF_8)),
                BytesPlutusData.of(HexUtil.decodeHexString(SUBJECT)),
                BytesPlutusData.of(HexUtil.decodeHexString(AttestationPayloadCodec.claimHash(forPayload))),
                BigIntPlutusData.of(OBSERVED_AT),
                BigIntPlutusData.of(1L))
        return Utxo.builder()
                .txHash("bb".repeat(32))
                .outputIndex(0)
                .address(CONTRACT.scriptAddress(Networks.preprod()))
                .amount([Amount.lovelace(BigInteger.valueOf(2_000_000L)), new Amount(feedUnit(), BigInteger.ONE)])
                .inlineDatum(HexUtil.encodeHexString(attestation.serializeToBytes()))
                .build()
    }

    static Utxo spenderUtxo() {
        return Utxo.builder()
                .txHash("cc".repeat(32))
                .outputIndex(0)
                .address(CLAIMANT)
                .amount([Amount.lovelace(BigInteger.valueOf(100_000_000L))])
                .build()
    }

    static Utxo walletCoin(String txHashByte, List<Amount> holding = [Amount.lovelace(BigInteger.valueOf(20_000_000L))]) {
        return Utxo.builder()
                .txHash(txHashByte.repeat(32))
                .outputIndex(1)
                .address(WALLETS_OTHER_ADDRESS)
                .amount(holding)
                .build()
    }

    static RefundContext refundAfterTheDeadline(Map fields) {
        RefundContext context = new RefundContext(bountyUtxo: bountyUtxo(), funderKeyHash: FUNDER_KEY_HASH,
                validFromSlot: slotAt(DEADLINE + 60_000L), validToSlot: slotAt(DEADLINE + 120_000L))
        fields.each { Object field, Object value -> context[(String) field] = value }
        return context
    }

    static Set<String> inputsOf(List<TransactionInput> inputs) {
        return inputs.collect { TransactionInput input -> "${input.transactionId}#${input.index}".toString() } as Set
    }

    static class EvaluatingBuilder extends BountyTransactionBuilder {
        private final List<Utxo> resolvable

        EvaluatingBuilder(List<Utxo> resolvable) {
            super(CONTRACT)
            this.resolvable = resolvable
        }

        UtxoSupplier supplier() {
            List<Utxo> all = resolvable
            return new UtxoSupplier() {
                @Override
                List<Utxo> getPage(String address, Integer nrOfItems, Integer page, OrderEnum order) {
                    return page == 0 ? all.findAll { it.address == address } : []
                }

                @Override
                Optional<Utxo> getTxOutput(String txHash, int outputIndex) {
                    return Optional.ofNullable(all.find { it.txHash == txHash && it.outputIndex == outputIndex })
                }
            }
        }

        @Override
        protected QuickTxBuilder quickTxBuilder(Network network) {
            ProtocolParams params = protocolParams()
            return new QuickTxBuilder(supplier(),
                    { -> params } as ProtocolParamsSupplier,
                    { String hash -> Optional.empty() } as ScriptSupplier,
                    { byte[] cbor -> Result.success("stub") } as TransactionProcessor)
        }

        @Override
        protected TransactionEvaluator evaluator(Network network) {
            return new ScalusTransactionEvaluator(SlotConfig.preprod(), protocolParams(), supplier())
        }
    }

    static ClaimContext claimContext(AttestationPayload payload, long nowMillis = OBSERVED_AT + 1000L,
                                     Utxo bounty = bountyUtxo()) {
        return new ClaimContext(
                bountyUtxo: bounty,
                feedUtxo: feedUtxo(payload),
                fundingUtxos: [spenderUtxo()],
                payload: payload,
                claimantAddress: CLAIMANT,
                validFromSlot: slotAt(nowMillis - 1000L),
                validToSlot: slotAt(nowMillis))
    }

    private static void assertRejectedByValidator(Closure action) {
        IllegalStateException thrown = assertThrows(IllegalStateException, action)
        assertTrue(thrown.message.contains("validator rejects this transaction"),
                "expected a validator rejection but got: ${thrown.message}")
    }

    @Test
    void claimPassesTheValidator() {
        AttestationPayload good = payload()
        BountyTransactionBuilder builder =
                new EvaluatingBuilder([bountyUtxo(), feedUtxo(good), spenderUtxo()])

        String cbor = builder.prepareClaim("preprod", claimContext(good))
        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))

        def redeemers = transaction.witnessSet.redeemers
        assertEquals(1, redeemers.size())
        assertTrue(redeemers[0].exUnits.mem > BigInteger.ZERO, "the validator must have been executed")
        assertTrue(transaction.body.referenceInputs.size() == 1, "the feed must be read as a reference input")
    }

    @Test
    void claimFailsWhenTheAttestationSaysFail() {
        AttestationPayload failing = payload("fail")
        BountyTransactionBuilder builder =
                new EvaluatingBuilder([bountyUtxo(), feedUtxo(failing), spenderUtxo()])

        assertRejectedByValidator { builder.prepareClaim("preprod", claimContext(failing)) }
    }

    @Test
    void claimFailsAfterTheDeadline() {
        AttestationPayload good = payload()
        BountyTransactionBuilder builder =
                new EvaluatingBuilder([bountyUtxo(), feedUtxo(good), spenderUtxo()])

        assertRejectedByValidator {
            builder.prepareClaim("preprod", claimContext(good, DEADLINE + 60_000L))
        }
    }

    @Test
    void claimFailsWhenTheObservationWasMadeBeforeTheBountyOpened() {
        AttestationPayload good = payload()
        Utxo openedLater = bountyUtxo(OBSERVED_AT + 1L)
        BountyTransactionBuilder builder =
                new EvaluatingBuilder([openedLater, feedUtxo(good), spenderUtxo()])

        assertRejectedByValidator {
            builder.prepareClaim("preprod", claimContext(good, OBSERVED_AT + 60_000L, openedLater))
        }
    }

    @Test
    void claimStillPassesTheValidatorLongAfterTheQualifyingObservation() {
        AttestationPayload good = payload()
        BountyTransactionBuilder builder =
                new EvaluatingBuilder([bountyUtxo(), feedUtxo(good), spenderUtxo()])

        String cbor = builder.prepareClaim("preprod", claimContext(good, DEADLINE - 60_000L))

        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))
        assertTrue(transaction.witnessSet.redeemers[0].exUnits.mem > BigInteger.ZERO)
    }

    @Test
    void claimPassesTheValidatorForAnObservationMadeTheMomentTheBountyOpened() {
        AttestationPayload good = payload()
        Utxo openedThen = bountyUtxo(OBSERVED_AT)
        BountyTransactionBuilder builder =
                new EvaluatingBuilder([openedThen, feedUtxo(good), spenderUtxo()])

        String cbor = builder.prepareClaim("preprod", claimContext(good, OBSERVED_AT + 60_000L, openedThen))

        assertTrue(Transaction.deserialize(HexUtil.decodeHexString(cbor)).witnessSet.redeemers[0].exUnits.mem
                > BigInteger.ZERO)
    }

    @Test
    void refundPassesTheValidatorAfterTheDeadline() {
        BountyTransactionBuilder builder = new EvaluatingBuilder([bountyUtxo(), spenderUtxo()])

        String cbor = builder.prepareRefund("preprod", refundAfterTheDeadline(refundAddress: FUNDER_ADDRESS))

        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))
        assertTrue(transaction.witnessSet.redeemers[0].exUnits.mem > BigInteger.ZERO)
        assertEquals([FUNDER_KEY_HASH], transaction.body.requiredSigners.collect { HexUtil.encodeHexString(it) },
                "refund must require the funder signature")
    }

    @Test
    void aWalletWhoseCoinsMovedOffTheFundingAddressStillReclaims() {
        Utxo coin = walletCoin("dd")
        BountyTransactionBuilder builder = new EvaluatingBuilder([bountyUtxo(), coin])

        String cbor = builder.prepareRefund("preprod",
                refundAfterTheDeadline(refundAddress: WALLETS_OTHER_ADDRESS, fundingUtxos: [coin]))

        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))
        assertEquals([FUNDER_KEY_HASH], transaction.body.requiredSigners.collect { HexUtil.encodeHexString(it) },
                "the key in the datum signs, whichever address pays the fee")
        assertEquals(["aa".repeat(32) + "#0", "dd".repeat(32) + "#1"] as Set, inputsOf(transaction.body.inputs))
        assertEquals(["dd".repeat(32) + "#1"] as Set, inputsOf(transaction.body.collateral))
        BigInteger returned = transaction.body.outputs.findAll { it.address == WALLETS_OTHER_ADDRESS }
                .sum { it.value.coin } as BigInteger
        assertTrue(returned > LOCKED, "the reward and the change both return to the wallet: ${returned}")
        assertTrue(transaction.body.outputs.every { it.address == WALLETS_OTHER_ADDRESS },
                "nothing is paid anywhere but the wallet")
    }

    @Test
    void aFreshRefundAddressNeedsNoCoinsOfItsOwn() {
        Utxo coin = walletCoin("dd")
        BountyTransactionBuilder builder = new EvaluatingBuilder([bountyUtxo(), coin])

        String cbor = builder.prepareRefund("preprod",
                refundAfterTheDeadline(refundAddress: FUNDER_ADDRESS, fundingUtxos: [coin]))

        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))
        assertEquals(["aa".repeat(32) + "#0", "dd".repeat(32) + "#1"] as Set, inputsOf(transaction.body.inputs))
        assertTrue(transaction.body.outputs.every { it.address == FUNDER_ADDRESS })
    }

    @Test
    void collateralTheWalletSetAsideIsUsedAsIs() {
        Utxo coin = walletCoin("dd")
        Utxo collateral = walletCoin("ee", [Amount.lovelace(BigInteger.valueOf(5_000_000L))])
        BountyTransactionBuilder builder = new EvaluatingBuilder([bountyUtxo(), coin, collateral])

        String cbor = builder.prepareRefund("preprod", refundAfterTheDeadline(refundAddress: WALLETS_OTHER_ADDRESS,
                fundingUtxos: [coin], collateralUtxos: [collateral]))

        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))
        assertEquals(["ee".repeat(32) + "#1"] as Set, inputsOf(transaction.body.collateral))
    }

    @Test
    void aCoinCarryingTokensIsNeverCollateral() {
        Utxo tokens = walletCoin("dd", [Amount.lovelace(BigInteger.valueOf(90_000_000L)),
                                        new Amount(feedUnit(), BigInteger.ONE)])
        Utxo plain = walletCoin("ee", [Amount.lovelace(BigInteger.valueOf(3_000_000L))])
        Utxo larger = walletCoin("ff", [Amount.lovelace(BigInteger.valueOf(8_000_000L))])

        assertEquals([larger], BountyTransactionBuilder.collateralAmong([tokens, plain, larger]))
        assertEquals([], BountyTransactionBuilder.collateralAmong([tokens]))
    }

    @Test
    void aRefundSignedByTheWrongKeyFailsTheValidator() {
        Utxo coin = walletCoin("dd")
        BountyTransactionBuilder builder = new EvaluatingBuilder([bountyUtxo(), coin])

        assertRejectedByValidator {
            builder.prepareRefund("preprod", refundAfterTheDeadline(refundAddress: WALLETS_OTHER_ADDRESS,
                    fundingUtxos: [coin], funderKeyHash: "32c728d3861e164cab28cb8f006448139c8f1740ffb8e7aa9e5232dc"))
        }
    }

    @Test
    void refundFailsBeforeTheDeadline() {
        BountyTransactionBuilder builder = new EvaluatingBuilder([bountyUtxo(), spenderUtxo()])

        assertRejectedByValidator {
            builder.prepareRefund("preprod", refundAfterTheDeadline(refundAddress: FUNDER_ADDRESS,
                    validFromSlot: slotAt(OBSERVED_AT), validToSlot: slotAt(OBSERVED_AT + 60_000L)))
        }
    }
}
