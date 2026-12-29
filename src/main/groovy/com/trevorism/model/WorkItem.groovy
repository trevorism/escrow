package com.trevorism.model

import com.bloxbean.cardano.client.util.HexUtil
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import io.micronaut.core.annotation.Introspected
import io.swagger.v3.oas.annotations.media.Schema

import java.nio.charset.StandardCharsets

@Introspected
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "A public work item as docket shows it, and the feed a bounty on it locks against")
class WorkItem {

    static final String FEED_PREFIX = "work:"
    static final String RESOLVED = "resolved"

    @Schema(description = "docket's registry id, once the item is on the docket")
    String id
    @Schema(description = "Canonical reference", example = "github:trevorism/attest#42")
    String ref
    String tracker
    String title
    String url
    @Schema(description = "open or closed")
    String state
    @Schema(description = "Whether the project or the item refuses bounties")
    boolean optedOut
    String optedOutBecause

    @Schema(description = "The feed a bounty on this item locks against; known once the item is on the docket")
    String getFeedName() {
        return id ? "${FEED_PREFIX}${id}".toString() : null
    }

    @Schema(description = "What a bounty on this item is about: its registry id, hex encoded")
    String getSubjectHex() {
        return id ? HexUtil.encodeHexString(id.getBytes(StandardCharsets.UTF_8)) : null
    }

    @Schema(description = "Whether a bounty can be locked on it now")
    boolean isFundable() {
        return state == "open" && !optedOut
    }
}
