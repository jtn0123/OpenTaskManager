package com.jtn.opentaskmanager.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How Markdown becomes plain text, and how long that may be. */
class ReleaseNotesTextTest {
    @Test
    fun headingsListMarkersBoldAndCodeLoseTheirMarkdownMarkers() {
        assertEquals("Fixes", tidyReleaseNotesMarkdown("### Fixes"))
        assertEquals("Fixes", tidyReleaseNotesMarkdown("   # Fixes  "))
        assertEquals("", tidyReleaseNotesMarkdown("##"))
        assertEquals("• one\n• two\n• three", tidyReleaseNotesMarkdown("- one\n* two\n+ three"))
        assertEquals("• outer\n  • inner", tidyReleaseNotesMarkdown("- outer\n  - inner"))
        assertEquals("Storage. Freed space", tidyReleaseNotesMarkdown("**Storage.** Freed space"))
        assertEquals("A failed disk list", tidyReleaseNotesMarkdown("A failed `disk list`"))
    }

    @Test
    fun indentedLinesContinuingAListItemJoinItOtherLinesKeepTheirBreaks() {
        val wrapped = listOf("- Two-factor sign-in.", "  Signing in", "  now uses", "- Next item").joinToString("\n")
        assertEquals("• Two-factor sign-in. Signing in now uses\n• Next item", tidyReleaseNotesMarkdown(wrapped))
        // Not indented, after a blank line, or after a paragraph: left as written.
        assertEquals("• item\nparagraph", tidyReleaseNotesMarkdown("- item\nparagraph"))
        assertEquals("• item\n\n  indented", tidyReleaseNotesMarkdown("- item\n\n  indented"))
        assertEquals("Line one\n  indented", tidyReleaseNotesMarkdown("Line one\n  indented"))
        assertEquals("Fixes\n  indented", tidyReleaseNotesMarkdown("# Fixes\n  indented"))
    }

    @Test
    fun textThatOnlyLooksLikeMarkdownIsLeftAlone() {
        for (plain in listOf("#hashtag", "---", "-1 °C", "3 * 4 = 12", "*emphasis*", "snake_case and __init__", "a ** b", "``")) {
            assertEquals(plain, tidyReleaseNotesMarkdown(plain))
        }
    }

    @Test
    fun linesInAFencedCodeBlockAreKeptAsWrittenAndTheFencesGo() {
        val diff = """
            Changed:
            ```diff
            - old **x**
            + new `y`
              indented
            # not a heading
            ```
            - item
        """.trimIndent()
        val kept = """
            Changed:
            - old **x**
            + new `y`
              indented
            # not a heading
            • item
        """.trimIndent()
        assertEquals(kept, tidyReleaseNotesMarkdown(diff))
        // Tildes, a longer closing fence, and a fence opened inside a list item.
        val tildes = listOf("- a", "~~~", "  - b", "~~~~", "- c").joinToString("\n")
        assertEquals(listOf("• a", "  - b", "• c"), tidyReleaseNotesMarkdown(tildes).lines())
        // A fence that is never closed runs to the end.
        assertEquals("text\n- x", tidyReleaseNotesMarkdown("text\n```\n- x"))
        // Backticks after the opening ones make it inline code, not a fence.
        assertEquals("``a`` b", tidyReleaseNotesMarkdown("```a``` b"))
    }

    @Test
    fun boldNeedsTextThatIsNotSpacedOffAndMarkersOutsideAWord() {
        for (plain in listOf("Scales as x**2 + y**2 now", "a ** b ** c", "** b**", "**b **", "2**3**4")) {
            assertEquals(plain, tidyReleaseNotesMarkdown(plain))
        }
        assertEquals("Fast and safe.", tidyReleaseNotesMarkdown("**Fast** and **safe**."))
        assertEquals("(bold) x", tidyReleaseNotesMarkdown("(**bold**) x"))
    }

    @Test
    fun wrappedNumberedItemsJoinLikeBullets() {
        assertEquals("1. First item continued\n2) Second", tidyReleaseNotesMarkdown("1. First item\n   continued\n2) Second"))
        assertEquals("10. Tenth\nnot joined", tidyReleaseNotesMarkdown("10. Tenth\nnot joined"))
    }

    @Test
    fun blankLinesAtTheStartAndEndAreKept() {
        val text = listOf("", "", "foo", "").joinToString("\n")
        assertEquals(text, tidyReleaseNotesMarkdown(text))
    }

    @Test
    fun tenThousandContinuationLinesJoinIntoOneItem() {
        val lines = 10_000
        val text = "- start\n" + "  more\n".repeat(lines)
        val tidied = tidyReleaseNotesMarkdown(text)
        assertEquals("• start" + " more".repeat(lines) + "\n", tidied)
    }

    @Test
    fun longNotesFitWholeAndReadAsPlainText() {
        val item = "- **Charts.** Dragging over a chart shows the time and value, as the `Metrics` page does,\n" +
            "  and the [guide](https://example.com/guide) explains what the gaps mean.\n"
        val raw = "## Fixes\n\n" + item.repeat(30) + "\n## Speed\n\nMeasured on <b>one</b> phone:\n\n1. Start\n   is quicker"
        assertTrue(raw.length > 4_000)
        val plainItem = "• Charts. Dragging over a chart shows the time and value, as the Metrics page does, " +
            "and the guide explains what the gaps mean."
        val expected = listOf("Fixes", "") + List(30) { plainItem } +
            listOf("", "Speed", "", "Measured on one phone:", "", "1. Start is quicker")
        assertEquals(expected, sanitizeReleaseNotes(raw).lines())
    }

    @Test
    fun notesHaveALimitedLength() {
        val max = MAX_RELEASE_NOTES_CHARS
        assertEquals(8_000, max)
        val fits = "a".repeat(max)
        assertEquals(fits, sanitizeReleaseNotes(fits))
        val over = sanitizeReleaseNotes("a".repeat(max + 1))
        assertEquals("a".repeat(max) + "…", over)
        // Raw input is cut at four times the bound before anything runs, and the cut is marked
        // even when what is left after stripping would fit.
        val mostlyTags = "<b>".repeat(max * 4 / 3) + "tail"
        assertEquals("ta…", sanitizeReleaseNotes(mostlyTags))
        assertEquals("tail", sanitizeReleaseNotes("<b>".repeat(max) + "tail"))
    }

    @Test
    fun runsOfOpeningBracketsAtTheFullRawBoundAreKeptAsTextAndCapped() {
        val max = MAX_RELEASE_NOTES_CHARS
        for (opener in listOf("[", "<", "[a](", "**")) {
            val notes = sanitizeReleaseNotes(opener.repeat(max * 4 / opener.length))
            assertEquals(max + 1, notes.length)
            assertTrue(notes.endsWith("…"))
        }
        assertEquals("x and y", sanitizeReleaseNotes("<<b>i>x and [[y](a)](b)"))
    }

    @Test
    fun aCutNeverEndsOnHalfOfASurrogatePair() {
        val face = "\uD83D\uDE00"
        assertEquals("a$face…", sanitizeReleaseNotes("a" + face.repeat(10), maxChars = 4))
        assertEquals("a$face$face…", sanitizeReleaseNotes("a" + face.repeat(10), maxChars = 5))
    }
}
