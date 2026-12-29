package com.trevorism.controller

import com.trevorism.model.BountyScript
import com.trevorism.model.ClaimRequest
import com.trevorism.model.FeedDirectory
import com.trevorism.model.LockRequest
import com.trevorism.model.OpenBounty
import com.trevorism.model.RefundRequest
import com.trevorism.model.SubmitRequest
import com.trevorism.model.SubmittedTransaction
import com.trevorism.model.UnsignedTransaction
import com.trevorism.service.TransactionSubmitter
import com.trevorism.secure.Permissions
import com.trevorism.secure.Roles
import com.trevorism.secure.Secure
import com.trevorism.service.BountyService
import com.trevorism.service.FeeSchedule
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
    private final TransactionSubmitter submitter
    private final FeeSchedule feeSchedule

    BountyController(BountyService bountyService, TransactionSubmitter submitter, FeeSchedule feeSchedule) {
        this.bountyService = bountyService
        this.submitter = submitter
        this.feeSchedule = feeSchedule
    }

    @Tag(name = "Bounty Operations")
    @Operation(summary = "Feeds the oracle currently has open, and what locking against them costs up front, so a "
            + "funder can pick one instead of transcribing it")
    @Get(value = "/feeds", produces = MediaType.APPLICATION_JSON)
    FeedDirectory feeds(@QueryValue(defaultValue = "preprod") String network) {
        return feeSchedule.directoryOn(network)
    }

    @Tag(name = "Bounty Operations")
    @Operation(summary = "The address bounties are locked at on a given network, and the validator hash behind it")
    @Get(value = "/script", produces = MediaType.APPLICATION_JSON)
    BountyScript script(@QueryValue(defaultValue = "preprod") String network) {
        return bountyService.describe(network)
    }

    @Tag(name = "Bounty Operations")
    @Operation(summary = "The bounties currently locked at the escrow address, read from the chain")
    @Get(produces = MediaType.APPLICATION_JSON)
    List<OpenBounty> open(@QueryValue(defaultValue = "preprod") String network) {
        return bountyService.listOpen(network)
    }

    @Tag(name = "Bounty Operations")
    @Operation(summary = "Build an unsigned transaction that locks a reward on a public work item, paid to whoever's "
            + "accepted contribution resolves it")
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

    @Tag(name = "Bounty Operations")
    @Operation(summary = "Assemble a wallet's witness onto a transaction this service prepared, and broadcast it")
    @Secure(value = Roles.USER, permissions = Permissions.EXECUTE)
    @Post(value = "/submit", produces = MediaType.APPLICATION_JSON, consumes = MediaType.APPLICATION_JSON)
    SubmittedTransaction submit(@Body SubmitRequest request) {
        return submitter.submit(request)
    }
}
