package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A request to build an unsigned transaction that reclaims an expired bounty")
class RefundRequest {

    @Schema(description = "Cardano network", example = "preprod", allowableValues = ["mainnet", "preprod", "preview"])
    String network
    @Schema(description = "An address of the funder's that holds coins and the key named in the bounty datum; not needed " +
            "when the wallet supplies fundingUtxos")
    String funderAddress
    @Schema(description = "Where the reclaimed reward and any change go; defaults to funderAddress")
    String refundAddress
    @Schema(description = "Coins from the funder's wallet that pay the fee, wherever its addresses hold them; the key named in " +
            "the bounty datum must still sign")
    List<UtxoReference> fundingUtxos
    @Schema(description = "Coins from the funder's wallet set aside as collateral; chosen from fundingUtxos when absent")
    List<UtxoReference> collateralUtxos
    @Schema(description = "The locked bounty being reclaimed")
    UtxoReference bountyUtxo
}
