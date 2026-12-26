package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A wallet's signature over a transaction this service prepared")
class SubmitRequest {

    @Schema(description = "Cardano network", example = "preprod", allowableValues = ["mainnet", "preprod", "preview"])
    String network
    @Schema(description = "The unsigned CBOR this service returned from lock, claim or refund, unaltered")
    String preparedCborHex
    @Schema(description = "The witness set a CIP-30 wallet returned from signTx")
    String witnessHex
}
