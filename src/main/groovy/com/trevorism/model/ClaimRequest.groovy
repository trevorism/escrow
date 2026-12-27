package com.trevorism.model

import com.trevorism.contract.AttestationPayload
import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A request to build an unsigned transaction that claims a bounty")
class ClaimRequest {

    @Schema(description = "Cardano network", example = "preprod", allowableValues = ["mainnet", "preprod", "preview"])
    String network
    @Schema(description = "The claimant's own wallet address; pays the fee and the collateral")
    String claimantAddress
    @Schema(description = "The locked bounty being claimed")
    UtxoReference bountyUtxo
    @Schema(description = "The oracle output holding the feed token, read as a reference input; left out, the service finds whoever holds the bounty's feed token")
    UtxoReference feedUtxo
    @Schema(description = "Claimant inputs that cover the fee; left out, the service picks them from the claimant address. The reward itself must reach the payee untouched")
    List<UtxoReference> fundingUtxos
    @Schema(description = "The attestation the oracle published, whose hash must match the feed datum; left out, "
            + "the service reads it from the metadata of the transaction that published the feed output")
    AttestationPayload payload
}
