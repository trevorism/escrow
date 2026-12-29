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
    @Schema(description = "Posix millis after which the funder may reclaim the reward; any attestation observed "
            + "between locking and this moment can claim it")
    long deadline
    @Schema(description = "A public work item to fund, such as a GitHub issue URL. When given, the item is put on the "
            + "docket and the feed, subject and result are the item's own, so they need not be named",
            example = "https://github.com/trevorism/attest/issues/42")
    String workItem
}
