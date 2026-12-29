package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A bounty currently locked at the escrow address, as read from the chain")
class OpenBounty {

    @Schema(description = "The output holding the reward; claim and refund both name it")
    UtxoReference utxo
    @Schema(description = "Reward held, in lovelace")
    BigInteger lovelace
    @Schema(description = "Payment key hash of whoever locked it, and the only key that can refund it")
    String funderKeyHash
    @Schema(description = "Policy id of the feed tokens this bounty trusts")
    String feedPolicyId
    @Schema(description = "Feed whose attestation decides this bounty", example = "testsuite:acceptance")
    String feedName
    @Schema(description = "What is being attested to, such as a commit sha")
    String subjectHex
    @Schema(description = "The attestation result that pays out", example = "pass")
    String required
    @Schema(description = "After this, in epoch milliseconds, no claim is possible and the funder may refund")
    long deadline
    @Schema(description = "When the bounty was locked, in epoch milliseconds; only an observation made at or after "
            + "this moment can settle it")
    long openedAt
    @Schema(description = "Whether the deadline has passed, so this can be refunded but no longer claimed")
    boolean expired
    @Schema(description = "For a bounty on a work item, the item as docket shows it; absent for other feeds, or when "
            + "docket could not be asked")
    WorkItem workItem
}
