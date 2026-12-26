package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A request to build an unsigned transaction that locks a bounty")
class LockRequest {

    @Schema(description = "Cardano network", example = "preprod", allowableValues = ["mainnet", "preprod", "preview"])
    String network
    @Schema(description = "The funder's own wallet address; the only address that can reclaim the bounty")
    String funderAddress
    @Schema(description = "Reward to lock, in ADA")
    BigDecimal ada
    @Schema(description = "Policy id of the feed token the attestation oracle holds")
    String feedPolicyId
    @Schema(description = "Feed the bounty trusts", example = "testsuite:acceptance")
    String feedName
    @Schema(description = "Hex of what is being attested to, such as a commit sha")
    String subjectHex
    @Schema(description = "The attestation result that releases the reward", example = "pass")
    String required
    @Schema(description = "Posix millis after which the funder may reclaim the reward")
    long deadline
    @Schema(description = "How old, in millis, an attestation may be and still be claimable")
    long maxStaleness
}
