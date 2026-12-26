package com.trevorism.controller

import com.trevorism.model.BountyScript
import com.trevorism.model.ClaimRequest
import com.trevorism.model.LockRequest
import com.trevorism.model.RefundRequest
import com.trevorism.model.UnsignedTransaction
import com.trevorism.secure.Permissions
import com.trevorism.secure.Roles
import com.trevorism.secure.Secure
import com.trevorism.service.BountyService
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.QueryValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag

@Controller("/api/bounty")
class BountyController {

    private final BountyService bountyService

    BountyController(BountyService bountyService) {
        this.bountyService = bountyService
    }

    @Tag(name = "Bounty Operations")
    @Operation(summary = "The address bounties are locked at on a given network, and the validator hash behind it")
    @Get(value = "/script", produces = MediaType.APPLICATION_JSON)
    BountyScript script(@QueryValue(defaultValue = "preprod") String network) {
        return bountyService.describe(network)
    }

    @Tag(name = "Bounty Operations")
    @Operation(summary = "Build an unsigned transaction that locks a reward against a feed's verdict")
    @Secure(value = Roles.USER, permissions = Permissions.CREATE)
    @Post(value = "/lock", produces = MediaType.APPLICATION_JSON, consumes = MediaType.APPLICATION_JSON)
    UnsignedTransaction lock(@Body LockRequest request) {
        return bountyService.prepareLock(request)
    }

    @Tag(name = "Bounty Operations")
    @Operation(summary = "Build an unsigned transaction that pays a bounty to the payee an attestation names")
    @Secure(value = Roles.USER, permissions = Permissions.EXECUTE)
    @Post(value = "/claim", produces = MediaType.APPLICATION_JSON, consumes = MediaType.APPLICATION_JSON)
    UnsignedTransaction claim(@Body ClaimRequest request) {
        return bountyService.prepareClaim(request)
    }

    @Tag(name = "Bounty Operations")
    @Operation(summary = "Build an unsigned transaction that returns an expired bounty to its funder")
    @Secure(value = Roles.USER, permissions = Permissions.EXECUTE)
    @Post(value = "/refund", produces = MediaType.APPLICATION_JSON, consumes = MediaType.APPLICATION_JSON)
    UnsignedTransaction refund(@Body RefundRequest request) {
        return bountyService.prepareRefund(request)
    }
}
