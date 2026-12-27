package com.trevorism.contract

import com.bloxbean.cardano.client.address.Address
import com.bloxbean.cardano.client.address.AddressProvider
import com.bloxbean.cardano.client.address.Credential
import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.plutus.spec.BytesPlutusData
import com.bloxbean.cardano.client.plutus.spec.ConstrPlutusData
import com.bloxbean.cardano.client.util.HexUtil
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows

class AttestationPayloadCodecTest {

    static final String DELEGATED_ADDRESS =
            "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3jcu5d8ps7zex2k2xt3uqxgjqnnj83ws8lhrn648jjxtwq2ytjqp"

    static final String ENTERPRISE_ADDRESS =
            "addr_test1vz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzerspjrlsz"

    static final String STAKE_ADDRESS =
            "stake_test1uqevw2xnsc0pvn9t9r9c7qryfqfeerchgrlm3ea2nefr9hqp8n5xl"

    static final String AIKEN_CBOR =
            "D8799F547465737473756974653A616363657074616E6365541F0C2A9B3D4E5F60718293A4B5C6D7E8F9A0B1C244706173" +
            "73D8799FD8799F581C9493315CD92EB5D8C4304E67B7E16AE36D61D34502694657811A2C8EFFD8799FD8799FD8799F581C" +
            "32C728D3861E164CAB28CB8F006448139C8F1740FFB8E7AA9E5232DCFFFFFFFF1B0000019B71B44C00480102030405060708FF"

    static final String AIKEN_CLAIM_HASH =
            "2721CA3192AEA9FC55FB7F0C0EC40E64945626521EF26DB91293DCA95B82D015"

    private static AttestationPayload payload() {
        return new AttestationPayload(
                feedId: "testsuite:acceptance",
                subjectHex: "1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2",
                result: "pass",
                payeeAddress: DELEGATED_ADDRESS,
                observedAt: 1767139200000L,
                nonceHex: "0102030405060708")
    }

    @Test
    void serializeMatchesAikenEncoding() {
        String actual = HexUtil.encodeHexString(AttestationPayloadCodec.serialize(payload())).toUpperCase()
        assertEquals(AIKEN_CBOR, actual)
    }

    @Test
    void claimHashMatchesAiken() {
        assertEquals(AIKEN_CLAIM_HASH, AttestationPayloadCodec.claimHash(payload()).toUpperCase())
    }

    @Test
    void claimHashChangesWhenPayeeChanges() {
        AttestationPayload tampered = payload()
        tampered.payeeAddress = ENTERPRISE_ADDRESS
        assertEquals(false, AttestationPayloadCodec.claimHash(tampered).equalsIgnoreCase(AIKEN_CLAIM_HASH))
    }

    @Test
    void enterpriseAddressEncodesNoStakeCredential() {
        AttestationPayload enterprise = payload()
        enterprise.payeeAddress = ENTERPRISE_ADDRESS
        String encoded = HexUtil.encodeHexString(AttestationPayloadCodec.serialize(enterprise)).toUpperCase()
        assertEquals(true, encoded.contains("D87A80"))
    }

    @Test
    void rejectsAddressWithoutPaymentCredential() {
        AttestationPayload broken = payload()
        broken.payeeAddress = STAKE_ADDRESS
        assertThrows(Exception) { AttestationPayloadCodec.serialize(broken) }
    }

    @Test
    void deserializeRecoversEveryFieldOfTheAikenPinnedEncoding() {
        AttestationPayload recovered =
                AttestationPayloadCodec.deserialize(HexUtil.decodeHexString(AIKEN_CBOR), Networks.preprod())

        assertEquals("testsuite:acceptance", recovered.feedId)
        assertEquals("1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2", recovered.subjectHex)
        assertEquals("pass", recovered.result)
        assertEquals(DELEGATED_ADDRESS, recovered.payeeAddress)
        assertEquals(1767139200000L, recovered.observedAt)
        assertEquals("0102030405060708", recovered.nonceHex)
    }

    @Test
    void deserializeOfASerializedPayloadHashesBackToTheSameClaimHash() {
        byte[] serialized = AttestationPayloadCodec.serialize(payload())
        AttestationPayload recovered = AttestationPayloadCodec.deserialize(serialized, Networks.preprod())

        assertEquals(AIKEN_CLAIM_HASH, AttestationPayloadCodec.claimHash(recovered).toUpperCase())
    }

    @Test
    void deserializeRecoversAnEnterpriseAddressWithNoStakeCredential() {
        AttestationPayload enterprise = payload()
        enterprise.payeeAddress = ENTERPRISE_ADDRESS
        byte[] serialized = AttestationPayloadCodec.serialize(enterprise)

        assertEquals(ENTERPRISE_ADDRESS, AttestationPayloadCodec.deserialize(serialized, Networks.preprod()).payeeAddress)
    }

    @Test
    void deserializeRecoversAScriptPayee() {
        AttestationPayload toAScript = payload()
        toAScript.payeeAddress = AddressProvider.getEntAddress(
                Credential.fromScript("b60be23e92ff5e9a65049ebebb3dd539def7e0299081f156402319a0"), Networks.preprod()).toBech32()
        byte[] serialized = AttestationPayloadCodec.serialize(toAScript)

        assertEquals(toAScript.payeeAddress, AttestationPayloadCodec.deserialize(serialized, Networks.preprod()).payeeAddress)
    }

    @Test
    void deserializeRebuildsThePayeeOnTheNetworkItIsAskedFor() {
        byte[] serialized = AttestationPayloadCodec.serialize(payload())

        assertEquals(true, AttestationPayloadCodec.deserialize(serialized, Networks.mainnet()).payeeAddress.startsWith("addr1"))
    }

    @Test
    void deserializeRefusesBytesThatAreNotPlutusData() {
        assertThrows(IllegalArgumentException) {
            AttestationPayloadCodec.deserialize([0x9f, 0x9f] as byte[], Networks.preprod())
        }
    }

    @Test
    void deserializeRefusesAConstructorWithTheWrongNumberOfFields() {
        byte[] truncated = ConstrPlutusData.of(0, BytesPlutusData.of("testsuite:acceptance")).serializeToBytes()

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            AttestationPayloadCodec.deserialize(truncated, Networks.preprod())
        }
        assertEquals(true, thrown.message.contains("should carry 6 field(s)"))
    }

    @Test
    void deserializeRefusesAnAttestationWhoseObservedAtIsNotANumber() {
        byte[] wrongType = ConstrPlutusData.of(0,
                BytesPlutusData.of("testsuite:acceptance"),
                BytesPlutusData.of(HexUtil.decodeHexString("1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2")),
                BytesPlutusData.of("pass"),
                AttestationPayloadCodec.addressToPlutusData(new Address(DELEGATED_ADDRESS)),
                BytesPlutusData.of("not a number"),
                BytesPlutusData.of(HexUtil.decodeHexString("0102030405060708"))).serializeToBytes()

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            AttestationPayloadCodec.deserialize(wrongType, Networks.preprod())
        }
        assertEquals(true, thrown.message.contains("observed at"))
    }
}
