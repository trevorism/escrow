package com.trevorism.service

import com.bloxbean.cardano.client.api.model.Utxo
import com.bloxbean.cardano.client.backend.model.metadata.MetadataJSONContent
import com.bloxbean.cardano.client.common.model.Network
import com.bloxbean.cardano.client.common.model.Networks
import com.bloxbean.cardano.client.util.HexUtil
import com.fasterxml.jackson.databind.ObjectMapper
import com.trevorism.contract.AttestationMetadataCodec
import com.trevorism.contract.AttestationPayload
import com.trevorism.contract.AttestationPayloadCodec
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class PublishedAttestationReaderTest {

    static final String PUBLISH_TX = "478fae64d45c0ac003cd953072f4ec4bcb0d190b65cc8241452613ffc66caabc"
    static final String PAYEE =
            "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3jcu5d8ps7zex2k2xt3uqxgjqnnj83ws8lhrn648jjxtwq2ytjqp"
    static final ObjectMapper MAPPER = new ObjectMapper()

    static AttestationPayload payload() {
        return new AttestationPayload(
                feedId: "testsuite:acceptance",
                subjectHex: "1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2",
                result: "pass",
                payeeAddress: PAYEE,
                observedAt: 1767139200000L,
                nonceHex: "0102030405060708")
    }

    static List<String> koiosChunks(byte[] serialized) {
        List<String> rendered = []
        for (int offset = 0; offset < serialized.length; offset += 64) {
            int end = Math.min(offset + 64, serialized.length)
            rendered << "0x" + HexUtil.encodeHexString(Arrays.copyOfRange(serialized, offset, end))
        }
        return rendered
    }

    static class StubReader extends PublishedAttestationReader {
        List<MetadataJSONContent> answer = []
        String askedAbout

        @Override
        protected List<MetadataJSONContent> metadataOf(Network network, String txHash) {
            this.askedAbout = txHash
            return answer
        }
    }

    static MetadataJSONContent entry(String label, Object json) {
        return new MetadataJSONContent(PUBLISH_TX, label, MAPPER.valueToTree(json))
    }

    static StubReader readerAnswering(List<MetadataJSONContent> answer) {
        StubReader reader = new StubReader()
        reader.answer = answer
        return reader
    }

    static Utxo feedUtxo() {
        return Utxo.builder().txHash(PUBLISH_TX).outputIndex(0).build()
    }

    @Test
    void readsBackThePayloadThatWasPublishedInTheMetadata() {
        List<String> chunks = koiosChunks(AttestationPayloadCodec.serialize(payload()))
        StubReader reader = readerAnswering([entry("20261226", [p: chunks])])

        AttestationPayload recovered = reader.readFrom(Networks.preprod(), feedUtxo())

        assertEquals("testsuite:acceptance", recovered.feedId)
        assertEquals("1f0c2a9b3d4e5f60718293a4b5c6d7e8f9a0b1c2", recovered.subjectHex)
        assertEquals("pass", recovered.result)
        assertEquals(PAYEE, recovered.payeeAddress)
        assertEquals(1767139200000L, recovered.observedAt)
        assertEquals("0102030405060708", recovered.nonceHex)
    }

    @Test
    void theRecoveredPayloadHashesToTheSameClaimHashTheOracleCommittedTo() {
        AttestationPayload original = payload()
        List<String> chunks = koiosChunks(AttestationPayloadCodec.serialize(original))
        StubReader reader = readerAnswering([entry("20261226", [p: chunks])])

        assertEquals(AttestationPayloadCodec.claimHash(original),
                AttestationPayloadCodec.claimHash(reader.readFrom(Networks.preprod(), feedUtxo())))
    }

    @Test
    void aPayloadLongerThanOneChunkIsReassembledInOrder() {
        List<String> chunks = koiosChunks(AttestationPayloadCodec.serialize(payload()))
        assertTrue(chunks.size() > 1, "the fixture should span several chunks, not ${chunks.size()}")
        StubReader reader = readerAnswering([entry("20261226", [p: chunks])])

        assertEquals(PAYEE, reader.readFrom(Networks.preprod(), feedUtxo()).payeeAddress)
    }

    @Test
    void chunksOutOfOrderDoNotSilentlyProduceADifferentAttestation() {
        List<String> chunks = koiosChunks(AttestationPayloadCodec.serialize(payload()))
        StubReader reader = readerAnswering([entry("20261226", [p: chunks.reverse()])])

        assertThrows(IllegalArgumentException) { reader.readFrom(Networks.preprod(), feedUtxo()) }
    }

    @Test
    void theMetadataIsLookedUpOnTheTransactionThatHoldsTheFeedOutput() {
        StubReader reader = readerAnswering([entry("20261226", [p: koiosChunks(AttestationPayloadCodec.serialize(payload()))])])

        reader.readFrom(Networks.preprod(), feedUtxo())

        assertEquals(PUBLISH_TX, reader.askedAbout)
    }

    @Test
    void aTransactionWithNoMetadataAtAllSaysToSupplyThePayload() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            readerAnswering([]).readFrom(Networks.preprod(), feedUtxo())
        }
        assertTrue(thrown.message.contains("published no attestation"), thrown.message)
        assertTrue(thrown.message.contains("send the oracle's payload with the claim"), thrown.message)
    }

    @Test
    void metadataUnderAnotherLabelIsIgnored() {
        StubReader reader = readerAnswering([entry("674", [msg: ["hello"]])])

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            reader.readFrom(Networks.preprod(), feedUtxo())
        }
        assertTrue(thrown.message.contains(String.valueOf(AttestationMetadataCodec.LABEL)), thrown.message)
    }

    @Test
    void ourLabelIsPickedOutFromAmongOthers() {
        StubReader reader = readerAnswering([
                entry("674", [msg: ["hello"]]),
                entry("20261226", [p: koiosChunks(AttestationPayloadCodec.serialize(payload()))])])

        assertEquals("pass", reader.readFrom(Networks.preprod(), feedUtxo()).result)
    }

    @Test
    void ourLabelWithoutThePayloadKeyIsRefused() {
        StubReader reader = readerAnswering([entry("20261226", [other: "value"])])

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            reader.readFrom(Networks.preprod(), feedUtxo())
        }
        assertTrue(thrown.message.contains("no 'p' list of payload chunks"), thrown.message)
    }

    @Test
    void anEmptyChunkListIsRefused() {
        StubReader reader = readerAnswering([entry("20261226", [p: []])])

        assertThrows(IllegalArgumentException) { reader.readFrom(Networks.preprod(), feedUtxo()) }
    }

    @Test
    void aChunkThatIsNotRenderedAsAByteStringIsRefused() {
        StubReader reader = readerAnswering([entry("20261226", [p: ["this is text, not 0x bytes"]])])

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            reader.readFrom(Networks.preprod(), feedUtxo())
        }
        assertTrue(thrown.message.contains("is not a byte string"), thrown.message)
    }

    @Test
    void chunksThatRejoinIntoSomethingOtherThanAnAttestationAreRefused() {
        StubReader reader = readerAnswering([entry("20261226", [p: ["0xdeadbeef"]])])

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException) {
            reader.readFrom(Networks.preprod(), feedUtxo())
        }
        assertTrue(thrown.message.contains("cannot be read"), thrown.message)
    }
}
