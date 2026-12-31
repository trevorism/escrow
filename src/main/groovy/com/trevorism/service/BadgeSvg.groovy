package com.trevorism.service

import groovy.transform.TypeChecked

@TypeChecked
class BadgeSvg {

    static final int HEIGHT = 20
    static final int PADDING = 6
    static final String LABEL_COLOR = "#555"

    private static final String NARROW = "fijlrt.,:;!|'I1 "
    private static final String WIDE = "mwMW@%"
    private static final double NARROW_WIDTH = 4.0
    private static final double WIDE_WIDTH = 10.0
    private static final double UPPER_WIDTH = 7.6
    private static final double DEFAULT_WIDTH = 6.8

    static String render(String label, String message, String color) {
        int labelWidth = widthOf(label)
        int messageWidth = widthOf(message)
        int total = labelWidth + messageWidth
        String text = "${escaped(label)}: ${escaped(message)}"
        return """<svg xmlns="http://www.w3.org/2000/svg" width="${total}" height="${HEIGHT}" role="img" aria-label="${text}">""" +
                """<title>${text}</title>""" +
                """<linearGradient id="s" x2="0" y2="100%"><stop offset="0" stop-color="#bbb" stop-opacity=".1"/>""" +
                """<stop offset="1" stop-opacity=".1"/></linearGradient>""" +
                """<clipPath id="r"><rect width="${total}" height="${HEIGHT}" rx="3" fill="#fff"/></clipPath>""" +
                """<g clip-path="url(#r)"><rect width="${labelWidth}" height="${HEIGHT}" fill="${LABEL_COLOR}"/>""" +
                """<rect x="${labelWidth}" width="${messageWidth}" height="${HEIGHT}" fill="${escaped(color)}"/>""" +
                """<rect width="${total}" height="${HEIGHT}" fill="url(#s)"/></g>""" +
                """<g fill="#fff" text-anchor="middle" font-family="Verdana,Geneva,DejaVu Sans,sans-serif" font-size="11">""" +
                """<text x="${labelWidth / 2}" y="14">${escaped(label)}</text>""" +
                """<text x="${labelWidth + messageWidth / 2}" y="14">${escaped(message)}</text></g></svg>"""
    }

    static int widthOf(String text) {
        double width = 0
        for (char c : text.toCharArray()) {
            width += NARROW.indexOf((int) c) >= 0 ? NARROW_WIDTH :
                    WIDE.indexOf((int) c) >= 0 ? WIDE_WIDTH :
                            Character.isUpperCase(c) ? UPPER_WIDTH : DEFAULT_WIDTH
        }
        return (int) Math.ceil(width) + 2 * PADDING
    }

    static String escaped(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;")
                .replace("'", "&#39;")
    }
}
