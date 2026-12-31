package com.trevorism.service

import org.junit.jupiter.api.Test
import org.w3c.dom.Document

import javax.xml.parsers.DocumentBuilderFactory
import java.nio.charset.StandardCharsets

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertTrue

class BadgeSvgTest {

    static Document parsed(String svg) {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)))
    }

    @Test
    void aBadgeIsWellFormedSvgThatReadsAsItsLabelAndMessage() {
        Document svg = parsed(BadgeSvg.render("bounty", "50 ADA", "#2ea44f"))

        assertEquals("svg", svg.documentElement.tagName)
        assertEquals("bounty: 50 ADA", svg.documentElement.getAttribute("aria-label"))
        assertEquals("bounty: 50 ADA", svg.getElementsByTagName("title").item(0).textContent)
        assertEquals(["bounty", "50 ADA"], (0..1).collect { svg.getElementsByTagName("text").item(it).textContent })
    }

    @Test
    void theMessageSideCarriesTheColor() {
        Document svg = parsed(BadgeSvg.render("bounty", "50 ADA", "#2ea44f"))

        assertEquals("#2ea44f", svg.getElementsByTagName("rect").item(2).getAttribute("fill"))
    }

    @Test
    void longerTextMakesAWiderBadge() {
        int short_ = Integer.parseInt(parsed(BadgeSvg.render("bounty", "5 ADA", "#2ea44f")).documentElement.getAttribute("width"))
        int long_ = Integer.parseInt(parsed(BadgeSvg.render("bounty", "12345.5 ADA", "#2ea44f")).documentElement.getAttribute("width"))

        assertTrue(long_ > short_, "${long_} should exceed ${short_}")
        assertTrue(BadgeSvg.widthOf("WWW") > BadgeSvg.widthOf("iii"))
    }

    @Test
    void markupInTheTextIsEscaped() {
        String svg = BadgeSvg.render("bounty", "<script>&\"'", "#000\"/><x")

        assertFalse(svg.contains("<script>"))
        assertEquals("bounty: <script>&\"'", parsed(svg).documentElement.getAttribute("aria-label"))
    }
}
