package com.trevorism.model

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "A request to build an unsigned transaction that locks a bounty on a public work item")
class LockRequest {

    @Schema(description = "Cardano network", example = "preprod", allowableValues = ["mainnet", "preprod", "preview"])
    String network
    @Schema(description = "The funder's own wallet address; the only address that can reclaim the bounty")
    String funderAddress
    @Schema(description = "Coins from the funder's wallet that pay the reward, the fee and the network fee, wherever its " +
            "addresses hold them; change goes back to funderAddress. Without them the lock spends only what funderAddress holds")
    List<UtxoReference> fundingUtxos
    @Schema(description = "Reward to lock, in ADA")
    BigDecimal ada
    @Schema(description = "Posix millis after which the funder may reclaim the reward; a resolution observed "
            + "between locking and this moment can claim it")
    long deadline
    @Schema(description = "The public work item to fund, such as a GitHub issue URL. It is put on the docket, and the "
            + "bounty pays whoever's accepted contribution resolves it",
            example = "https://github.com/trevorism/attest/issues/42")
    String workItem
}
