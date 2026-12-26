package com.trevorism.contract

import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.plutus.spec.BigIntPlutusData
import com.bloxbean.cardano.client.plutus.spec.BytesPlutusData
import com.bloxbean.cardano.client.plutus.spec.ConstrPlutusData
import com.bloxbean.cardano.client.plutus.spec.ListPlutusData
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

    static BountyDatum deserialize(byte[] cbor) {
        PlutusData data = PlutusData.deserialize(cbor)
        if (!(data instanceof ConstrPlutusData) || ((ConstrPlutusData) data).alternative != 0) {
            throw new IllegalArgumentException("Not a bounty datum: ${HexUtil.encodeHexString(cbor)}")
        }
        ListPlutusData fields = ((ConstrPlutusData) data).data
        if (fields.plutusDataList.size() != 7) {
            throw new IllegalArgumentException("A bounty datum has seven fields, found ${fields.plutusDataList.size()}")
        }
        return new BountyDatum(
                funderKeyHash: HexUtil.encodeHexString(bytesAt(fields, 0)),
                feedPolicyId: HexUtil.encodeHexString(bytesAt(fields, 1)),
                feedName: new String(bytesAt(fields, 2), StandardCharsets.UTF_8),
                subjectHex: HexUtil.encodeHexString(bytesAt(fields, 3)),
                required: new String(bytesAt(fields, 4), StandardCharsets.UTF_8),
                deadline: integerAt(fields, 5),
                maxStaleness: integerAt(fields, 6))
    }

    static BountyDatum fromUtxo(Utxo utxo) {
        if (!utxo?.inlineDatum) {
            throw new IllegalArgumentException("That output carries no inline datum, so it is not a bounty")
        }
        return deserialize(HexUtil.decodeHexString(utxo.inlineDatum))
    }

    private static byte[] bytesAt(ListPlutusData fields, int index) {
        PlutusData field = fields.plutusDataList[index]
        if (!(field instanceof BytesPlutusData)) {
            throw new IllegalArgumentException("Bounty datum field ${index} is not a byte string")
        }
        return ((BytesPlutusData) field).value
    }

    private static long integerAt(ListPlutusData fields, int index) {
        PlutusData field = fields.plutusDataList[index]
        if (!(field instanceof BigIntPlutusData)) {
            throw new IllegalArgumentException("Bounty datum field ${index} is not an integer")
        }
        return ((BigIntPlutusData) field).value.longValueExact()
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
