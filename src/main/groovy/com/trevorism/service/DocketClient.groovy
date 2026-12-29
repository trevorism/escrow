package com.trevorism.service

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.trevorism.http.util.HttpResponseBodyException
import com.trevorism.https.SecureHttpClient
import com.trevorism.model.WorkItem
import groovy.transform.TypeChecked
import io.micronaut.context.annotation.Value
import jakarta.inject.Named
import jakarta.inject.Provider
import jakarta.inject.Singleton

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

@Singleton
@TypeChecked
class DocketClient {

    static final Duration TIMEOUT = Duration.ofSeconds(15)
    static final long REMEMBERED_FOR_MILLIS = 600_000L

    private static final Pattern ITEM_ID = ~/^[1-9][0-9]{0,18}$/
    private static final int MAX_CAUSE_DEPTH = 10
    private static final ObjectMapper MAPPER =
            new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

    private final String docketUrl
    private final Provider<SecureHttpClient> asTheCaller
    private final ConcurrentHashMap<String, Remembered> registered = new ConcurrentHashMap<>()

    DocketClient(@Value('${docket.url}') String docketUrl,
                 @Named("passThruSecureHttpClient") Provider<SecureHttpClient> asTheCaller) {
        this.docketUrl = docketUrl?.trim()?.replaceAll("/+\$", "")
        this.asTheCaller = asTheCaller
    }

    static boolean isItemId(String id) {
        return id ==~ ITEM_ID
    }

    WorkItem describe(String ref) {
        if (!ref?.trim()) {
            throw new IllegalArgumentException("Name the work item to fund, such as a GitHub issue URL")
        }
        String query = URLEncoder.encode(ref.trim(), StandardCharsets.UTF_8)
        return itemFrom(get("/api/item?ref=${query}", "describe ${ref.trim()}"))
    }

    WorkItem register(String ref) {
        if (!ref?.trim()) {
            throw new IllegalArgumentException("Name the work item to fund, such as a GitHub issue URL")
        }
        String answer
        try {
            answer = asTheCaller.get().post("${docketUrl}/api/item".toString(), MAPPER.writeValueAsString([ref: ref.trim()]))
        } catch (Exception e) {
            throw refusal(e, "register ${ref.trim()}")
        }
        WorkItem item = itemFrom(answer)
        remember(item)
        return item
    }

    WorkItem registered(String id) {
        requireItemId(id)
        Remembered known = registered.get(id)
        if (known && clock() - known.at < REMEMBERED_FOR_MILLIS) {
            return known.item
        }
        String answer = getOrNull("/api/item/${id}", "describe item ${id}")
        WorkItem item = answer == null ? null : itemFrom(answer)
        if (item) {
            remember(item)
        }
        return item
    }

    Map<String, Object> resolution(String id) {
        requireItemId(id)
        String answer = getOrNull("/api/item/${id}/resolution", "ask whether item ${id} resolved")
        return answer == null ? null : (Map<String, Object>) MAPPER.readValue(answer, Map)
    }

    protected long clock() {
        return System.currentTimeMillis()
    }

    protected HttpResponse<String> send(HttpRequest request) {
        return HttpClient.newBuilder().connectTimeout(TIMEOUT).build().send(request, HttpResponse.BodyHandlers.ofString())
    }

    private void remember(WorkItem item) {
        if (item?.id) {
            registered.put(item.id, new Remembered(item: item, at: clock()))
        }
    }

    private static void requireItemId(String id) {
        if (!isItemId(id)) {
            throw new IllegalArgumentException("'${id}' is not a docket item id")
        }
    }

    private String get(String path, String what) {
        String answer = getOrNull(path, what)
        if (answer == null) {
            throw new IllegalArgumentException("docket does not know the work item it was asked to ${what}")
        }
        return answer
    }

    private String getOrNull(String path, String what) {
        HttpResponse<String> response
        try {
            response = send(HttpRequest.newBuilder(URI.create("${docketUrl}${path}")).timeout(TIMEOUT).GET().build())
        } catch (Exception e) {
            throw new IllegalStateException("Could not reach docket to ${what}: ${e.message}", e)
        }
        int status = response.statusCode()
        if (status == 404) {
            return null
        }
        if (status == 400) {
            throw new IllegalArgumentException(messageIn(response.body()) ?: "docket refused to ${what}".toString())
        }
        if (status >= 300) {
            throw new IllegalStateException("docket could not ${what}: ${messageIn(response.body()) ?: "it answered ${status}"}")
        }
        return response.body()
    }

    private static RuntimeException refusal(Exception e, String what) {
        HttpResponseBodyException refused = responseIn(e)
        if (!refused) {
            return new IllegalStateException("Could not reach docket to ${what}: ${e.message}", e)
        }
        String explained = messageIn(refused.responseBody)
        if (refused.statusCode == 400) {
            return new IllegalArgumentException(explained ?: "docket refused to ${what}".toString())
        }
        if (refused.statusCode in [401, 403]) {
            return new IllegalArgumentException("docket would not let this session ${what}; log in again and retry")
        }
        return new IllegalStateException("docket could not ${what}: ${explained ?: "it answered ${refused.statusCode}"}")
    }

    private static HttpResponseBodyException responseIn(Throwable thrown) {
        Throwable candidate = thrown
        for (int depth = 0; candidate && depth < MAX_CAUSE_DEPTH; depth++) {
            if (candidate instanceof HttpResponseBodyException) {
                return (HttpResponseBodyException) candidate
            }
            candidate = candidate.cause === candidate ? null : candidate.cause
        }
        return null
    }

    private static String messageIn(String body) {
        try {
            JsonNode answer = MAPPER.readTree(body ?: "")
            return answer?.path("message")?.asText(null)
        } catch (Exception ignored) {
            return null
        }
    }

    private static WorkItem itemFrom(String answer) {
        try {
            return MAPPER.readValue(answer, WorkItem)
        } catch (Exception e) {
            throw new IllegalStateException("docket answered with something that is not a work item", e)
        }
    }

    private static class Remembered {
        WorkItem item
        long at
    }
}
