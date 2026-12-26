package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A pointer to an unspent output on chain")
class UtxoReference {

    @Schema(description = "Hash of the transaction that created the output")
    String txHash
    @Schema(description = "Index of the output within that transaction")
    int outputIndex

    String describe() {
        return "${txHash}#${outputIndex}"
    }
}
