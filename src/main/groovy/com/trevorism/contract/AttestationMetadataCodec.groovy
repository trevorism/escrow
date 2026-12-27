package com.trevorism.contract

import groovy.transform.TypeChecked

@TypeChecked
class AttestationMetadataCodec {

    static final long LABEL = 20261226L
    static final String PAYLOAD_KEY = "p"

    static byte[] reassemble(List<byte[]> chunks) {
        if (!chunks) {
            throw new IllegalArgumentException("No attestation payload was published in this transaction's metadata")
        }
        ByteArrayOutputStream joined = new ByteArrayOutputStream()
        chunks.each { byte[] chunk -> joined.write(chunk, 0, chunk.length) }
        return joined.toByteArray()
    }
}
