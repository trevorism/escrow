package com.trevorism.contract

import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.util.HexUtil
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class BountyCodecTest {

    static final String FUNDER = "9493315cd92eb5d8c4304e67b7e16ae36d61d34502694657811a2c8e"
    static final String FEED_POLICY = "7ba76b4da463398ce8df18cf9070b236e660583c23c9455e24a97874"

    static final String AIKEN_DATUM_CBOR =
            "D8799F581C9493315CD92EB5D8C4304E67B7E16AE36D61D34502694657811A2C8E581C7BA76B4DA463398CE8DF18C" +
            "F9070B236E660583C23C9455E24A97874547465737473756974653A616363657074616E6365541F0C2A9B3D4E5F60" +
            "718293A4B5C6D7E8F9A0B1C244706173731B0000019B76DAA8001B0000019B717D5D80FF"

    static final String AIKEN_CLAIM_CBOR =
            "D8799FD8799F547465737473756974653A616363657074616E6365541F0C2A9B3D4E5F60718293A4B5C6D7E8F9A0B1" +
            "C24470617373D8799FD8799F581C9493315CD92EB5D8C4304E67B7E16AE36D61D34502694657811A2C8EFFD8799FD8" +
            "799FD8799F581C32C728D3861E164CAB28CB8F006448139C8F1740FFB8E7AA9E5232DCFFFFFFFF1B0000019B71B44C" +
            "00480102030405060708FFFF"

    static final String AIKEN_REFUND_CBOR = "D87A80"

    private static BountyDatum datum() {
        return new BountyDatum(
                funderKeyHash: FUNDER,
                feedPolicyId: FEED_POLICY,
                feedName: "testsuite:acceptance",
                subjectHex: "1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2",
                required: "pass",
                deadline: 1767225600000L,
                openedAt: 1767135600000L)
    }

    private static AttestationPayload payload() {
        return new AttestationPayload(
                feedId: "testsuite:acceptance",
                subjectHex: "1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2",
                result: "pass",
                payeeAddress: AttestationPayloadCodecTest.DELEGATED_ADDRESS,
                observedAt: 1767139200000L,
                nonceHex: "0102030405060708")
    }

    private static String hex(com.bloxbean.cardano.client.plutus.spec.PlutusData data) {
        return HexUtil.encodeHexString(BountyCodec.serialize(data)).toUpperCase()
    }

    @Test
    void datumMatchesAikenEncoding() {
        assertEquals(AIKEN_DATUM_CBOR, hex(BountyCodec.toPlutusData(datum())))
    }

    @Test
    void claimRedeemerMatchesAikenEncoding() {
        assertEquals(AIKEN_CLAIM_CBOR, hex(BountyCodec.claimRedeemer(payload())))
    }

    @Test
    void refundRedeemerMatchesAikenEncoding() {
        assertEquals(AIKEN_REFUND_CBOR, hex(BountyCodec.refundRedeemer()))
    }

    @Test
    void claimRedeemerEmbedsThePayloadEncoding() {
        String payloadHex = HexUtil.encodeHexString(AttestationPayloadCodec.serialize(payload())).toUpperCase()
        assertTrue(hex(BountyCodec.claimRedeemer(payload())).contains(payloadHex))
    }

    @Test
    void redeemersUseDistinctConstructors() {
        assertTrue(hex(BountyCodec.claimRedeemer(payload())).startsWith("D879"))
        assertTrue(hex(BountyCodec.refundRedeemer()).startsWith("D87A"))
    }

    @Test
    void deserializeReadsBackWhatAikenWouldHaveWritten() {
        BountyDatum read = BountyCodec.deserialize(HexUtil.decodeHexString(AIKEN_DATUM_CBOR))

        assertEquals(FUNDER, read.funderKeyHash)
        assertEquals(FEED_POLICY, read.feedPolicyId)
        assertEquals("testsuite:acceptance", read.feedName)
        assertEquals("1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2", read.subjectHex)
        assertEquals("pass", read.required)
        assertEquals(1767225600000L, read.deadline)
        assertEquals(1767135600000L, read.openedAt)
    }

    @Test
    void deserializeRefusesARedeemerInPlaceOfADatum() {
        assertThrows(IllegalArgumentException) {
            BountyCodec.deserialize(HexUtil.decodeHexString(AIKEN_REFUND_CBOR))
        }
    }

    @Test
    void fromUtxoRefusesAnOutputWithoutAnInlineDatum() {
        assertThrows(IllegalArgumentException) {
            BountyCodec.fromUtxo(Utxo.builder().txHash("aa".repeat(32)).outputIndex(0).build())
        }
    }
}
