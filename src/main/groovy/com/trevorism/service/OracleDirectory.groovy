package com.trevorism.service

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.trevorism.contract.CardanoNetwork
import com.trevorism.model.FeedDirectory
import com.trevorism.model.PublishedFeed
import groovy.transform.TypeChecked
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.regex.Pattern

@Singleton
@TypeChecked
class OracleDirectory {

    static final Duration TIMEOUT = Duration.ofSeconds(10)

    private static final Pattern HASH_OF_28_BYTES = ~/[0-9a-fA-F]{56}/
    private static final ObjectMapper MAPPER = new ObjectMapper()

    private final String attestUrl

    OracleDirectory(@Value('${attest.url}') String attestUrl) {
        this.attestUrl = attestUrl?.replaceAll("/+\$", "")
    }

    FeedDirectory on(String networkName) {
        CardanoNetwork.resolve(networkName)
        try {
            return listed(networkName, publisherOn(networkName))
        } catch (Exception e) {
            return new FeedDirectory(network: networkName, problem: e.message)
        }
    }

    private JsonNode publisherOn(String networkName) {
        JsonNode identity = read("${attestUrl}/api/oracle/publisher?network=${networkName}", "the oracle's identity")
        String keyHash = identity.path("keyHash").asText(null)
        if (!keyHash) {
            throw new IllegalStateException(identity.path("problem").asText(null)
                    ?: "The oracle has no publisher key configured, so it has no feeds to offer")
        }
        if (!HASH_OF_28_BYTES.matcher(keyHash).matches()) {
            throw new IllegalStateException("The oracle named a publisher that is not a key hash: ${keyHash}")
        }
        return identity
    }

    private FeedDirectory listed(String networkName, JsonNode identity) {
        String keyHash = identity.path("keyHash").asText(null)
        JsonNode script = read("${attestUrl}/api/oracle/script?network=${networkName}&publisherKeyHash=${keyHash}",
                "the oracle's scripts")
        JsonNode open = read("${attestUrl}/api/oracle/feeds?network=${networkName}&publisherKeyHash=${keyHash}",
                "the oracle's open feeds")
        List<PublishedFeed> feeds = []
        open.each { JsonNode feed -> feeds << feedIn(feed) }
        return new FeedDirectory(network: networkName, publisherKeyHash: keyHash,
                publisherAddress: identity.path("address").asText(null),
                feedPolicyId: policyIn(script),
                minBountyLovelace: atLeastNothing(identity, "minBountyLovelace"),
                feeds: feeds.sort { PublishedFeed listed -> -listed.observedAt })
    }

    private static String policyIn(JsonNode script) {
        String policy = script.path("feedPolicyId").asText(null)
        if (!policy || !HASH_OF_28_BYTES.matcher(policy).matches()) {
            throw new IllegalStateException("The oracle described its scripts without a feed policy id")
        }
        return policy
    }

    private static long atLeastNothing(JsonNode identity, String field) {
        return Math.max(0L, identity.path(field).asLong(0L))
    }

    private static PublishedFeed feedIn(JsonNode feed) {
        return new PublishedFeed(
                feedName: feed.path("feedName").asText(null),
                feedPolicyId: feed.path("feedPolicyId").asText(null),
                subjectHex: feed.path("subjectHex").asText(null),
                observedAt: feed.path("observedAt").asLong(0L),
                sequence: feed.path("sequence").asLong(0L))
    }

    protected JsonNode read(String url, String what) {
        HttpResponse<String> response
        try {
            response = client().send(HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).GET().build(),
                    HttpResponse.BodyHandlers.ofString())
        } catch (Exception e) {
            throw new IllegalStateException("Could not reach the oracle for ${what}: ${e.message}", e)
        }
        if (response.statusCode() >= 300) {
            throw new IllegalStateException("The oracle answered ${response.statusCode()} for ${what}")
        }
        try {
            return MAPPER.readTree(response.body())
        } catch (Exception e) {
            throw new IllegalStateException("The oracle answered for ${what} with something that is not JSON", e)
        }
    }

    protected HttpClient client() {
        return HttpClient.newBuilder().connectTimeout(TIMEOUT).build()
    }
}
