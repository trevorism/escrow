package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "Where bounties live on chain, and the validator that guards them")
class BountyScript {

    @Schema(description = "Cardano network these values apply to")
    String network
    @Schema(description = "Address every bounty on this network is locked at")
    String address
    @Schema(description = "Hash of the compiled validator; the same on every network")
    String scriptHash

    BountyScript() {}

    BountyScript(String network, String address, String scriptHash) {
        this.network = network
        this.address = address
        this.scriptHash = scriptHash
    }
}
