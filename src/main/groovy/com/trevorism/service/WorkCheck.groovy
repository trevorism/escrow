package com.trevorism.service

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.trevorism.contract.CardanoNetwork
import groovy.transform.TypeChecked
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

@Singleton
@TypeChecked
class WorkCheck {

    static final Duration TIMEOUT = Duration.ofMinutes(4)

    private static final ObjectMapper MAPPER = new ObjectMapper()

    private final String attestUrl

    WorkCheck(@Value('${attest.url}') String attestUrl) {
        this.attestUrl = attestUrl?.trim()?.replaceAll("/+\$", "")
    }

    Map<String, Object> check(String networkName, String itemId) {
        CardanoNetwork.resolve(networkName)
        if (!DocketClient.isItemId(itemId)) {
            throw new IllegalArgumentException("'${itemId}' is not a docket item id")
        }
        URI uri = URI.create("${attestUrl}/api/observation/work/${itemId}/check?network=${networkName}")
        HttpResponse<String> response
        try {
            response = send(HttpRequest.newBuilder(uri).timeout(TIMEOUT)
                    .POST(HttpRequest.BodyPublishers.noBody()).build())
        } catch (Exception e) {
            throw new IllegalStateException("Could not reach the oracle to check work item ${itemId}: ${e.message}", e)
        }
        int status = response.statusCode()
        if (status == 400) {
            throw new IllegalArgumentException(messageIn(response.body()) ?: "The oracle refused to check ${itemId}".toString())
        }
        if (status >= 300) {
            throw new IllegalStateException("The oracle could not check work item ${itemId}: " +
                    (messageIn(response.body()) ?: "it answered ${status}"))
        }
        try {
            return (Map<String, Object>) MAPPER.readValue(response.body(), Map)
        } catch (Exception e) {
            throw new IllegalStateException("The oracle answered the check with something that is not JSON", e)
        }
    }

    protected HttpResponse<String> send(HttpRequest request) {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
                .send(request, HttpResponse.BodyHandlers.ofString())
    }

    private static String messageIn(String body) {
        try {
            JsonNode answer = MAPPER.readTree(body ?: "")
            return answer?.path("message")?.asText(null)
        } catch (Exception ignored) {
            return null
        }
    }
}
