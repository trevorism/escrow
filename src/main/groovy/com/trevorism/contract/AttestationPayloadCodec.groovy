package com.trevorism.contract

import com.bloxbean.cardano.client.address.Address
import com.bloxbean.cardano.client.address.Credential
import com.bloxbean.cardano.client.address.CredentialType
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
}
