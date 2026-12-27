package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "A feed an oracle currently has open, offered so a funder can name one without transcribing it")
class PublishedFeed {

    @Schema(description = "Name of the feed, which is also its token name", example = "testsuite:attest:cucumber")
    String feedName
    @Schema(description = "Policy id of the feed token; writing this into a bounty is what chooses who it trusts")
    String feedPolicyId
    @Schema(description = "What the feed's latest attestation is about, such as a suite id or a commit sha")
    String subjectHex
    @Schema(description = "When that attestation was observed, in epoch milliseconds")
    long observedAt
    @Schema(description = "How many attestations this feed has published")
    long sequence
}
