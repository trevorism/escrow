package com.trevorism.controller

import com.trevorism.model.WorkItem
import com.trevorism.service.BountyBadges
import com.trevorism.service.DocketClient
import com.trevorism.service.WorkCheck
import io.micronaut.http.HttpHeaders
import io.micronaut.http.HttpResponse
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.QueryValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag

@Controller("/api/work")
class WorkController {

    static final String SVG = "image/svg+xml"
    static final String ALWAYS_REVALIDATE = "no-cache, max-age=0"

    private final DocketClient docket
    private final WorkCheck checks
    private final BountyBadges badges

    WorkController(DocketClient docket, WorkCheck checks, BountyBadges badges) {
        this.docket = docket
        this.checks = checks
        this.badges = badges
    }

    @Tag(name = "Work Operations")
    @Operation(summary = "A public work item as its tracker shows it, and whether a bounty can be locked on it")
    @Get(value = "/item", produces = MediaType.APPLICATION_JSON)
    WorkItem describe(@QueryValue String ref) {
        return docket.describe(ref)
    }

    @Tag(name = "Work Operations")
    @Operation(summary = "A work item on the docket, by its registry id")
    @Get(value = "/item/{id}", produces = MediaType.APPLICATION_JSON)
    WorkItem item(String id) {
        return docket.registered(id)
    }

    @Tag(name = "Work Operations")
    @Operation(summary = "Whether a work item resolved, by which contribution, and the payout claims posted on it")
    @Get(value = "/item/{id}/resolution", produces = MediaType.APPLICATION_JSON)
    Map<String, Object> resolution(String id) {
        return docket.resolution(id)
    }

    @Tag(name = "Work Operations")
    @Operation(summary = "A badge a funder can paste on the issue, showing the ADA still claimable on the item, or that its "
            + "bounties expired or closed")
    @Get(value = "/item/{id}/badge.svg", produces = SVG)
    HttpResponse<String> badge(String id, @QueryValue(defaultValue = "preprod") String network) {
        return HttpResponse.ok(badges.badgeFor(id, network)).contentType(SVG)
                .header(HttpHeaders.CACHE_CONTROL, ALWAYS_REVALIDATE)
    }

    @Tag(name = "Work Operations")
    @Operation(summary = "Ask the oracle to check a work item now, after a payout claim is posted. Open on purpose, "
            + "like the oracle's own route: the worst it can be made to do is pay whoever the claim names")
    @Post(value = "/item/{id}/check", consumes = MediaType.ALL, produces = MediaType.APPLICATION_JSON)
    Map<String, Object> check(String id, @QueryValue(defaultValue = "preprod") String network) {
        return checks.check(network, id)
    }
}
