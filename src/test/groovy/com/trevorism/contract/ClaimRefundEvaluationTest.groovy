package com.trevorism.contract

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

        String cbor = builder.prepareRefund("preprod", new RefundContext(
                bountyUtxo: bountyUtxo(),
                funderAddress: FUNDER_ADDRESS,
                validFromSlot: slotAt(DEADLINE + 60_000L),
                validToSlot: slotAt(DEADLINE + 120_000L)))

        Transaction transaction = Transaction.deserialize(HexUtil.decodeHexString(cbor))
        assertTrue(transaction.witnessSet.redeemers[0].exUnits.mem > BigInteger.ZERO)
        assertTrue(transaction.body.requiredSigners.size() == 1, "refund must require the funder signature")
    }

    @Test
    void refundFailsBeforeTheDeadline() {
        BountyTransactionBuilder builder = new EvaluatingBuilder([bountyUtxo(), spenderUtxo()])

        assertRejectedByValidator {
            builder.prepareRefund("preprod", new RefundContext(
                    bountyUtxo: bountyUtxo(),
                    funderAddress: FUNDER_ADDRESS,
                    validFromSlot: slotAt(OBSERVED_AT),
                    validToSlot: slotAt(OBSERVED_AT + 60_000L)))
        }
    }
}
