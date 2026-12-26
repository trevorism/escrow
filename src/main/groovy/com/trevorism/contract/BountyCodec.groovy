package com.trevorism.contract

import com.bloxbean.cardano.client.plutus.spec.BigIntPlutusData
import com.bloxbean.cardano.client.plutus.spec.BytesPlutusData
import com.bloxbean.cardano.client.plutus.spec.ConstrPlutusData
import com.bloxbean.cardano.client.plutus.spec.PlutusData
import com.bloxbean.cardano.client.util.HexUtil
import groovy.transform.TypeChecked

import java.nio.charset.StandardCharsets

@TypeChecked
class BountyCodec {

    private static final int CLAIM = 0
    private static final int REFUND = 1

    static PlutusData toPlutusData(BountyDatum datum) {
        return ConstrPlutusData.of(0,
                BytesPlutusData.of(HexUtil.decodeHexString(datum.funderKeyHash)),
                BytesPlutusData.of(HexUtil.decodeHexString(datum.feedPolicyId)),
                BytesPlutusData.of(datum.feedName.getBytes(StandardCharsets.UTF_8)),
                BytesPlutusData.of(HexUtil.decodeHexString(datum.subjectHex)),
                BytesPlutusData.of(datum.required.getBytes(StandardCharsets.UTF_8)),
                BigIntPlutusData.of(datum.deadline),
                BigIntPlutusData.of(datum.maxStaleness))
    }

    static PlutusData claimRedeemer(AttestationPayload payload) {
        return ConstrPlutusData.of(CLAIM, AttestationPayloadCodec.toPlutusData(payload))
    }

    static PlutusData refundRedeemer() {
        return ConstrPlutusData.of(REFUND)
    }

    static byte[] serialize(PlutusData data) {
        return data.serializeToBytes()
    }
}
