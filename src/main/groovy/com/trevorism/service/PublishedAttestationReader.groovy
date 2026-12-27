package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Result
import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.backend.api.BackendService
import com.bloxbean.cardano.client.backend.koios.KoiosBackendService
import com.bloxbean.cardano.client.backend.model.metadata.MetadataJSONContent
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.util.HexUtil
import com.fasterxml.jackson.databind.JsonNode
import com.trevorism.contract.AttestationMetadataCodec
import com.trevorism.contract.AttestationPayload
import com.trevorism.contract.AttestationPayloadCodec
import com.trevorism.contract.CardanoNetwork
import groovy.transform.Memoized
import groovy.transform.TypeChecked
import jakarta.inject.Singleton

@Singleton
@TypeChecked
class PublishedAttestationReader {

    static final String BYTE_STRING_PREFIX = "0x"

    AttestationPayload readFrom(Network network, Utxo feedUtxo) {
        String txHash = feedUtxo.txHash
        byte[] serialized = AttestationMetadataCodec.reassemble(chunksIn(payloadEntry(network, txHash), txHash))
        try {
            return AttestationPayloadCodec.deserialize(serialized, network)
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("The attestation published on ${txHash} cannot be read: ${e.message}", e)
        }
    }

    private JsonNode payloadEntry(Network network, String txHash) {
        MetadataJSONContent entry = metadataOf(network, txHash).find { MetadataJSONContent content ->
            content.label == String.valueOf(AttestationMetadataCodec.LABEL)
        }
        if (!entry) {
            throw new IllegalArgumentException(
                    "The transaction holding this feed output (${txHash}) published no attestation under metadata label " +
                            "${AttestationMetadataCodec.LABEL}; send the oracle's payload with the claim instead")
        }
        return entry.jsonMetadata
    }

    private static List<byte[]> chunksIn(JsonNode entry, String txHash) {
        JsonNode chunks = entry?.get(AttestationMetadataCodec.PAYLOAD_KEY)
        if (chunks == null || !chunks.isArray() || chunks.isEmpty()) {
            throw new IllegalArgumentException("The attestation metadata on ${txHash} carries no " +
                    "'${AttestationMetadataCodec.PAYLOAD_KEY}' list of payload chunks")
        }
        List<byte[]> decoded = []
        for (JsonNode chunk : chunks) {
            decoded << decodeChunk(chunk, txHash)
        }
        return decoded
    }

    private static byte[] decodeChunk(JsonNode chunk, String txHash) {
        String rendered = chunk?.isTextual() ? chunk.textValue() : null
        if (rendered == null || !rendered.startsWith(BYTE_STRING_PREFIX)) {
            throw new IllegalArgumentException(
                    "A payload chunk on ${txHash} is not a byte string; the chain index rendered it as ${chunk}")
        }
        return HexUtil.decodeHexString(rendered.substring(BYTE_STRING_PREFIX.length()))
    }

    protected List<MetadataJSONContent> metadataOf(Network network, String txHash) {
        Result<List<MetadataJSONContent>> result
        try {
            result = backendService(network).metadataService.getJSONMetadataByTxnHash(txHash)
        } catch (Exception e) {
            throw new IllegalStateException("Could not read the metadata of ${txHash}: ${e.message}", e)
        }
        if (!result.isSuccessful()) {
            throw new IllegalStateException("Could not read the metadata of ${txHash}: ${result.response}")
        }
        return result.value ?: []
    }

    @Memoized
    protected BackendService backendService(Network network) {
        return new KoiosBackendService(CardanoNetwork.koiosUrl(network))
    }
}
