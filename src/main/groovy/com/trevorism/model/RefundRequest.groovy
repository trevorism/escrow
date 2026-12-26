package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A request to build an unsigned transaction that reclaims an expired bounty")
class RefundRequest {

    @Schema(description = "Cardano network", example = "preprod", allowableValues = ["mainnet", "preprod", "preview"])
    String network
    @Schema(description = "The funder's own wallet address; must be the one named in the bounty datum")
    String funderAddress
    @Schema(description = "The locked bounty being reclaimed")
    UtxoReference bountyUtxo
}
