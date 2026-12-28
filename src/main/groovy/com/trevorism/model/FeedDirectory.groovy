package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "The feeds an oracle offers on a network; a bounty may still name a feed that is not listed here")
class FeedDirectory {

    @Schema(description = "Cardano network these feeds live on")
    String network
    @Schema(description = "Publisher the feeds belong to; absent when the oracle could not be asked")
    String publisherKeyHash
    @Schema(description = "Feeds currently open, newest attestation first")
    List<PublishedFeed> feeds = []
    @Schema(description = "Smallest reward this oracle will attest for; 0 when it does not say")
    long minBountyLovelace
    @Schema(description = "Longest an attestation can go without being republished; 0 when the oracle does not say")
    long minPublishIntervalMillis
    @Schema(description = "Why the oracle could not be asked, when it could not; a funder can still enter a feed by hand")
    String problem
}
