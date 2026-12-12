package com.guturner.longbox.server.collecting.clients.comicvine.mappers

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ComicVineTextTest {

    @Test
    fun testParagraphsBecomeParagraphs() {
        // Given: how ComicVine writes DC K.O. #1's solicitation
        val html = "<p><em>DC'S MAJOR 2025 EVENT IS HERE!</em></p><p><em>You want to get nuts? Let\u2019s get nuts!</em></p>"

        // When / Then
        assertEquals("DC'S MAJOR 2025 EVENT IS HERE!\n\nYou want to get nuts? Let\u2019s get nuts!", ComicVineText.toPlainText(html))
    }

    @Test
    fun testTheListOfCoversIsDropped() {
        // Given
        val html = "<p>Batman fights.</p><h4>List of covers and their creators:</h4>" +
            "<table><thead><tr><th>Cover</th></tr></thead><tbody><tr><td>Reg</td></tr></tbody></table>"

        // When / Then
        assertEquals("Batman fights.", ComicVineText.toPlainText(html))
    }

    @Test
    fun testListsAndLineBreaks() {
        assertEquals("Prologue\n\n• One\n• Two", ComicVineText.toPlainText("<h3>Prologue</h3><ol><li>One</li><li>Two</li></ol>"))
        assertEquals("one\ntwo", ComicVineText.toPlainText("one<br>two"))
        assertEquals("one\ntwo", ComicVineText.toPlainText("one<BR />two"))
    }

    @Test
    fun testEntitiesAreDecoded() {
        val html = "Tom &amp; Jerry &mdash; &quot;Cat&quot; &lt;3 &#39; &rsquo; &#233; &#xE9;"
        assertEquals("Tom & Jerry \u2014 \"Cat\" <3 ' \u2019 \u00e9 \u00e9", ComicVineText.toPlainText(html))
    }

    @Test
    fun testUnknownOrBadEntitiesStayAsWritten() {
        assertEquals("&bogus; &#0; &#xD800;", ComicVineText.toPlainText("&bogus; &#0; &#xD800;"))
    }

    @Test
    fun testSpacesAndBlankLinesCollapse() {
        assertEquals("a b\n\nc", ComicVineText.toPlainText("<p>a&nbsp;&nbsp;   b</p>\n\n\n<p>  c  </p>"))
    }

    @Test
    fun testNothingIsNull() {
        assertNull(ComicVineText.toPlainText(null))
        assertNull(ComicVineText.toPlainText("  "))
        assertNull(ComicVineText.toPlainText("<p></p><table><tr><td>x</td></tr></table>"))
    }
}
