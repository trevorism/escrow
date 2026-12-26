package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "An unsigned Cardano transaction for the client to sign with their own wallet")
class UnsignedTransaction {

    @Schema(description = "The serialized unsigned transaction, hex encoded CBOR")
    String cborHex
    @Schema(description = "Cardano network the transaction was built for")
    String network
    @Schema(description = "Format of the payload", example = "CARDANO_CBOR")
    String signingFormat = "CARDANO_CBOR"
    @Schema(description = "What the client should do with the payload")
    String instructions

    UnsignedTransaction() {}

    UnsignedTransaction(String cborHex, String network, String instructions) {
        this.cborHex = cborHex
        this.network = network
        this.instructions = instructions
    }
}
