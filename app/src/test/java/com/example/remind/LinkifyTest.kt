package com.example.remind

import com.example.remind.ui.RichNotes
import org.junit.Assert.assertEquals
import org.junit.Test

class LinkifyTest {
    @Test
    fun bareUrlBecomesLink() {
        assertEquals(
            "<p>see <a href=\"https://example.com/a?b=1&amp;c=2\">https://example.com/a?b=1&amp;c=2</a>.</p>",
            RichNotes.linkify("<p>see https://example.com/a?b=1&amp;c=2.</p>"),
        )
    }

    @Test
    fun wwwGetsHttps() {
        assertEquals(
            "<p><a href=\"https://www.instagram.com/p/x\">www.instagram.com/p/x</a></p>",
            RichNotes.linkify("<p>www.instagram.com/p/x</p>"),
        )
    }

    @Test
    fun existingLinksAndTagsUntouched() {
        val html = "<p><a href=\"https://a.com\">https://a.com</a> and <b>bold</b></p>"
        assertEquals(html, RichNotes.linkify(html))
    }

    @Test
    fun trailingBracketStaysOutside() {
        assertEquals(
            "<p>(<a href=\"http://x.org/y\">http://x.org/y</a>)</p>",
            RichNotes.linkify("<p>(http://x.org/y)</p>"),
        )
    }

    @Test
    fun plainTextWithoutLinksUnchanged() {
        val html = "<p>Q, K, V: query key value</p>"
        assertEquals(html, RichNotes.linkify(html))
    }
}
