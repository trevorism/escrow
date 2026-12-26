package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "The outcome of handing a signed transaction to the network")
class SubmittedTransaction {

    @Schema(description = "Hash of the submitted transaction, which is also its id on chain")
    String transactionId
    @Schema(description = "Cardano network it was submitted to")
    String network
    @Schema(description = "Whether the node accepted it into its mempool")
    boolean accepted
    @Schema(description = "What the node said, present when it refused")
    String message

    SubmittedTransaction() {}

    SubmittedTransaction(String transactionId, String network, boolean accepted, String message) {
        this.transactionId = transactionId
        this.network = network
        this.accepted = accepted
        this.message = message
    }
}
