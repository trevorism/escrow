package com.trevorism.contract

import com.bloxbean.cardano.client.address.Address
import com.bloxbean.cardano.client.address.AddressProvider
import com.bloxbean.cardano.client.address.Credential
import com.bloxbean.cardano.client.address.CredentialType
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.crypto.Blake2bUtil
import com.bloxbean.cardano.client.plutus.spec.BigIntPlutusData
import com.bloxbean.cardano.client.plutus.spec.BytesPlutusData
import com.bloxbean.cardano.client.plutus.spec.ConstrPlutusData
import com.bloxbean.cardano.client.plutus.spec.PlutusData
import com.bloxbean.cardano.client.util.HexUtil
import groovy.transform.TypeChecked

import java.nio.charset.StandardCharsets

@TypeChecked
class AttestationPayloadCodec {

    private static final int VERIFICATION_KEY = 0
    private static final int SCRIPT = 1
    private static final int SOME = 0
    private static final int NONE = 1
    private static final int INLINE = 0
    private static final int ATTESTATION = 0
    private static final int ADDRESS = 0
    private static final int ATTESTATION_FIELDS = 6
    private static final int ADDRESS_FIELDS = 2
    private static final int CREDENTIAL_FIELDS = 1

    static PlutusData toPlutusData(AttestationPayload payload) {
        return ConstrPlutusData.of(0,
                BytesPlutusData.of(payload.feedId.getBytes(StandardCharsets.UTF_8)),
                BytesPlutusData.of(HexUtil.decodeHexString(payload.subjectHex)),
                BytesPlutusData.of(payload.result.getBytes(StandardCharsets.UTF_8)),
                addressToPlutusData(new Address(payload.payeeAddress)),
                BigIntPlutusData.of(payload.observedAt),
                BytesPlutusData.of(HexUtil.decodeHexString(payload.nonceHex)))
    }

    static byte[] serialize(AttestationPayload payload) {
        return toPlutusData(payload).serializeToBytes()
    }

    static String claimHash(AttestationPayload payload) {
        return HexUtil.encodeHexString(Blake2bUtil.blake2bHash256(serialize(payload)))
    }

    static PlutusData addressToPlutusData(Address address) {
        Credential payment = address.paymentCredential
                .orElseThrow { new IllegalArgumentException("Address has no payment credential: ${address.toBech32()}") }
        PlutusData stake = address.delegationCredential
                .map { Credential credential -> (PlutusData) ConstrPlutusData.of(SOME, ConstrPlutusData.of(INLINE, credentialToPlutusData(credential))) }
                .orElseGet { (PlutusData) ConstrPlutusData.of(NONE) }
        return ConstrPlutusData.of(0, credentialToPlutusData(payment), stake)
    }

    private static PlutusData credentialToPlutusData(Credential credential) {
        int alternative = credential.type == CredentialType.Key ? VERIFICATION_KEY : SCRIPT
        return ConstrPlutusData.of(alternative, BytesPlutusData.of(credential.bytes))
    }

    static AttestationPayload deserialize(byte[] serialized, Network network) {
        PlutusData data
        try {
            data = PlutusData.deserialize(serialized)
        } catch (Exception e) {
            throw new IllegalArgumentException("These bytes are not a serialized attestation: ${e.message}", e)
        }
        return fromPlutusData(data, network)
    }

    static AttestationPayload fromPlutusData(PlutusData data, Network network) {
        ConstrPlutusData attestation = constructorOf(data, "attestation")
        requireAlternative(attestation, ATTESTATION, "attestation")
        List<PlutusData> fields = fieldsOf(attestation, "attestation", ATTESTATION_FIELDS)
        return new AttestationPayload(
                feedId: textOf(fields[0], "feed id"),
                subjectHex: hexOf(fields[1], "subject"),
                result: textOf(fields[2], "result"),
                payeeAddress: addressFromPlutusData(fields[3], network).toBech32(),
                observedAt: integerOf(fields[4], "observed at"),
                nonceHex: hexOf(fields[5], "nonce"))
    }

    static Address addressFromPlutusData(PlutusData data, Network network) {
        ConstrPlutusData wrapper = constructorOf(data, "payee address")
        requireAlternative(wrapper, ADDRESS, "payee address")
        List<PlutusData> parts = fieldsOf(wrapper, "payee address", ADDRESS_FIELDS)
        Credential payment = credentialFrom(parts[0], "payee payment credential")
        ConstrPlutusData stake = constructorOf(parts[1], "payee stake credential")
        if (stake.alternative == NONE) {
            return AddressProvider.getEntAddress(payment, network)
        }
        requireAlternative(stake, SOME, "payee stake credential")
        ConstrPlutusData inline = constructorOf(fieldsOf(stake, "payee stake credential", 1)[0], "payee stake credential")
        requireAlternative(inline, INLINE, "payee stake credential")
        Credential delegation = credentialFrom(fieldsOf(inline, "payee stake credential", 1)[0], "payee stake credential")
        return AddressProvider.getBaseAddress(payment, delegation, network)
    }

    private static Credential credentialFrom(PlutusData data, String role) {
        ConstrPlutusData constructor = constructorOf(data, role)
        byte[] hash = bytesOf(fieldsOf(constructor, role, CREDENTIAL_FIELDS)[0], role)
        if (constructor.alternative == VERIFICATION_KEY) {
            return Credential.fromKey(hash)
        }
        if (constructor.alternative == SCRIPT) {
            return Credential.fromScript(hash)
        }
        throw new IllegalArgumentException(
                "The ${role} should be constructor ${VERIFICATION_KEY} or ${SCRIPT}, but this one is ${constructor.alternative}")
    }

    private static ConstrPlutusData constructorOf(PlutusData data, String role) {
        if (!(data instanceof ConstrPlutusData)) {
            throw new IllegalArgumentException("The ${role} should be a constructor, but this attestation holds ${describe(data)}")
        }
        return (ConstrPlutusData) data
    }

    private static void requireAlternative(ConstrPlutusData constructor, int expected, String role) {
        if (constructor.alternative != expected) {
            throw new IllegalArgumentException(
                    "The ${role} should be constructor ${expected}, but this one is ${constructor.alternative}")
        }
    }

    private static List<PlutusData> fieldsOf(ConstrPlutusData constructor, String role, int expected) {
        List<PlutusData> fields = constructor.data?.plutusDataList ?: []
        if (fields.size() != expected) {
            throw new IllegalArgumentException(
                    "The ${role} should carry ${expected} field(s), but this one carries ${fields.size()}")
        }
        return fields
    }

    private static byte[] bytesOf(PlutusData data, String role) {
        if (!(data instanceof BytesPlutusData)) {
            throw new IllegalArgumentException("The ${role} should be bytes, but this attestation holds ${describe(data)}")
        }
        return ((BytesPlutusData) data).value
    }

    private static String textOf(PlutusData data, String role) {
        return new String(bytesOf(data, role), StandardCharsets.UTF_8)
    }

    private static String hexOf(PlutusData data, String role) {
        return HexUtil.encodeHexString(bytesOf(data, role))
    }

    private static long integerOf(PlutusData data, String role) {
        if (!(data instanceof BigIntPlutusData)) {
            throw new IllegalArgumentException("The ${role} should be a number, but this attestation holds ${describe(data)}")
        }
        return ((BigIntPlutusData) data).value.longValueExact()
    }

    private static String describe(PlutusData data) {
        return data == null ? "nothing" : data.class.simpleName
    }
}
