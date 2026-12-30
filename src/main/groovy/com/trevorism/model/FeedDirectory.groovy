package com.trevorism.model

import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

@Introspected
@Schema(description = "What an oracle offers on a network: the policy it mints feeds under, its terms for a new "
        + "bounty, and the feeds it has open")
class FeedDirectory {

    @Schema(description = "Cardano network these feeds live on")
    String network
    @Schema(description = "Publisher the feeds belong to; absent when the oracle could not be asked")
    String publisherKeyHash
    @Schema(description = "The publisher's own address, where its settlement fee is paid")
    String publisherAddress
    @Schema(description = "Policy id of every feed token this publisher mints, including feeds not opened yet")
    String feedPolicyId
    @Schema(description = "What locking a bounty against this oracle's feeds costs up front; absent where no fee is charged")
    SettlementFee settlementFee
    @Schema(description = "Feeds currently open, newest attestation first")
    List<PublishedFeed> feeds = []
    @Schema(description = "Largest reward a bounty may hold on this network while the platform is new; 0 for no cap")
    long maxBountyLovelace
    @Schema(description = "Smallest reward this oracle will attest for; 0 when it does not say")
    long minBountyLovelace
    @Schema(description = "Why the oracle could not be asked, when it could not; a funder can still enter a feed by hand")
    String problem
}
