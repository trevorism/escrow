package com.trevorism.controller

import com.trevorism.service.BountyBadges
import io.micronaut.http.HttpHeaders
import io.micronaut.http.HttpResponse
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals

class WorkControllerTest {

    static class FixedBadges extends BountyBadges {
        List<List<String>> asked = []

        FixedBadges() {
            super(null)
        }

        @Override
        String badgeFor(String itemId, String networkName) {
            asked << [itemId, networkName]
            return "<svg/>"
        }
    }

    @Test
    void aBadgeIsServedAsSvgThatImageProxiesMustRevalidate() {
        FixedBadges badges = new FixedBadges()

        HttpResponse<String> response = new WorkController(null, null, badges).badge("42", "preprod")

        assertEquals("<svg/>", response.body())
        assertEquals("image/svg+xml", response.contentType.get().toString())
        assertEquals("no-cache, max-age=0", response.headers.get(HttpHeaders.CACHE_CONTROL))
        assertEquals([["42", "preprod"]], badges.asked)
    }
}
