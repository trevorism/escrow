package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "What the platform charges up front to publish the attestation and submit the claim for a "
        + "bounty its oracle services; kept whether or not the bounty is claimed")
class SettlementFee {

    @Schema(description = "Where the fee is paid: the oracle's own address")
    String address
    @Schema(description = "Policy id of the feed tokens the platform services; only a bounty trusting it is charged")
    String feedPolicyId
    @Schema(description = "Estimated cost of publishing and claiming, in lovelace")
    long costLovelace
    @Schema(description = "Margin on top of the cost, in basis points of the reward")
    long marginBasisPoints
    @Schema(description = "Smallest fee charged, in lovelace; an output below Cardano's minimum would be rejected")
    long minimumLovelace

    BigInteger forReward(BigInteger rewardLovelace) {
        BigInteger margin = rewardLovelace * BigInteger.valueOf(marginBasisPoints) / BigInteger.valueOf(10_000L)
        return (BigInteger.valueOf(costLovelace) + margin).max(BigInteger.valueOf(minimumLovelace))
    }
}
