package com.jtn.opentaskmanager.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** No HTML tag or Markdown link survives sanitizing, however it is nested or written. */
class ReleaseNotesSanitizerTest {
    private fun sanitize(raw: String) = sanitizeReleaseNotes(raw)

    private fun assertNoMarkup(notes: String) {
        assertFalse("A tag is left in: $notes", TAG.containsMatchIn(notes))
        assertFalse("A link is left in: $notes", LINK.containsMatchIn(notes))
    }

    @Test
    fun aLinkWhoseTargetHasABracketIsReducedToItsLabel() {
        assertEquals("Download the fixed APK", sanitize("[Download the fixed APK](https://[2001:db8::1]/app.apk)"))
        assertEquals("Install", sanitize("[Install](https://elsewhere.example/?q=[1])"))
        assertEquals("See Install now", sanitize("See [Install](https://elsewhere.example/?q=[1]&r=[2]) now"))
    }

    @Test
    fun tagsNestedDeeperThanAnyPassCountAreRemovedWhole() {
        val deep = "Fixed. <script src=https://elsewhere.example/x.js" + "<x".repeat(8) + ">".repeat(8) + ">"
        assertEquals("Fixed.", sanitize(deep))
        val deeper = "Fixed. <script src=https://elsewhere.example/x.js" + "<x".repeat(500) + ">".repeat(501) + " after"
        assertEquals("Fixed.  after", sanitize(deeper))
        assertEquals("x", sanitize("<".repeat(40) + "b" + ">".repeat(40) + "x"))
    }

    @Test
    fun linksNestedDeeperThanAnyPassCountAreReducedToTheInnermostLabel() {
        val deep = "[".repeat(50) + "Read me" + "](https://elsewhere.example)".repeat(50)
        assertEquals("Read me", sanitize(deep))
        // Each removal brings a ']' and a '(' together into another link, nine times over.
        assertEquals("a", sanitize("[a][](x)(y)"))
        // Each pass leaves one level less: "[a][][](z)(x)(y)" → "[a][](x)(y)" → "[a](y)" → "a".
        for (levels in listOf(3, 8, 9, 20, 200)) {
            val chained = "[a]" + "[]".repeat(levels - 2) + "[](z)" + "(x)".repeat(levels - 2) + "(https://elsewhere.example)"
            assertNoMarkup(sanitize(chained))
        }
        assertEquals("a", sanitize("[a][][](z)(x)(y)"))
    }

    @Test
    fun aLinkNestedInTagsAndATagNestedInLinksBothGo() {
        assertEquals("x", sanitize("<a [x](<b>https://elsewhere.example) >x"))
        assertEquals("label", sanitize("[label]<b>(https://elsewhere.example)"))
        assertEquals("label", sanitize("[la<i>bel</i>](https://elsewhere.example)"))
    }

    @Test
    fun plainBracketsParenthesesAndComparisonsAreLeftAlone() {
        for (plain in listOf("1 > 0 and 2 < 3", "a > b < c", "[x] done (soon)", "f(x) = [1, 2]", "a] (b", "<b", "x](y", "[a]b](c)")) {
            assertEquals(plain, sanitize(plain))
        }
    }

    @Test
    fun aTagOrLinkThatTidyingTheMarkdownPutsTogetherIsRemovedToo() {
        assertEquals("Download", sanitize("[Download]`(`https://elsewhere.example)"))
        // Bold markers inside a word stay, so this one is not put together into a link.
        assertEquals("[Download]**(**https://elsewhere.example)", sanitize("[Download]**(**https://elsewhere.example)"))
        // A continuation line joins its list item, which can complete a tag or a link.
        assertEquals("•", sanitize("- <img\n  src=https://elsewhere.example onerror=x>"))
        assertEquals("• Install fix", sanitize("- [Install fix](\n  https://elsewhere.example)"))
    }

    @Test
    fun noHostileNotesLeaveATagALinkAControlCharacterOrMoreThanTheBound() {
        var seed = 0x5DEECE66DL
        fun next(bound: Int): Int {
            seed = (seed * 6364136223846793005L + 1442695040888963407L)
            return ((seed ushr 33) % bound).toInt()
        }
        repeat(PROPERTY_CASES) { case ->
            val raw = buildString { repeat(next(MAX_TOKENS)) { append(HOSTILE_TOKENS[next(HOSTILE_TOKENS.size)]) } }
            val maxChars = if (case % 4 == 0) 1 + next(SMALL_BOUND) else MAX_RELEASE_NOTES_CHARS
            val notes = sanitizeReleaseNotes(raw, maxChars)
            assertNoMarkup(notes)
            assertTrue("Case $case: ${notes.length} > $maxChars + 1", notes.length <= maxChars + 1)
            val bad = notes.filter { (it.isISOControl() && it != '\n' && it != '\t') || it.category == CharCategory.FORMAT }
            assertTrue("Case $case keeps ${bad.map { it.code }} from: $raw", bad.isEmpty())
        }
    }

    @Test
    fun worstCaseNotesAtTheFullRawBoundReadEachCharacterABoundedNumberOfTimes() {
        val raw = MAX_RELEASE_NOTES_CHARS * 4
        for ((name, notes) in worstCases(raw)) {
            assertTrue("$name is at the raw bound", notes.length >= raw)
            val counter = ReadCounter()
            val result = sanitizeReleaseNotes(notes, MAX_RELEASE_NOTES_CHARS, counter::view)
            assertNoMarkup(result)
            // A quadratic step would read hundreds of millions; every step here reads each
            // character a handful of times.
            assertTrue("$name read ${counter.reads} characters", counter.reads <= MAX_READS_PER_CHAR * raw)
        }
    }

    private fun worstCases(raw: Int): List<Pair<String, String>> {
        fun fill(unit: String) = unit.repeat(raw / unit.length + 1)
        val half = raw / 2
        return listOf(
            "opening brackets" to fill("["),
            "opening angles" to fill("<"),
            "unclosed links" to fill("[a](x"),
            "unclosed link starts" to fill("[]("),
            "nested links" to "[".repeat(raw / 4) + "x" + "](y)".repeat(raw / 4) + "z".repeat(raw / 4),
            "nested tags" to "<x".repeat(half / 2) + ">".repeat(half),
            "joining links" to "[a]" + "[".repeat(raw / 5) + "](x)".repeat(raw / 5) + fill("(y)").take(raw / 5),
            "bold markers" to fill("**a "),
            "code markers" to fill("`"),
            "list items" to "- item\n" + fill("  more\n"),
        )
    }

    /** Counts the characters read through the views it hands out. */
    private class ReadCounter {
        var reads = 0L

        fun view(text: CharSequence): CharSequence = Counted(text)

        private inner class Counted(private val text: CharSequence) : CharSequence {
            override val length: Int get() = text.length

            override fun get(index: Int): Char {
                reads++
                return text[index]
            }

            override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = Counted(text.subSequence(startIndex, endIndex))

            override fun toString(): String = text.toString()
        }
    }

    private companion object {
        val TAG = Regex("<[^<>\n]*>")
        val LINK = Regex("""\[[^\]\n]*]\([^)\n]*\)""")
        const val MAX_READS_PER_CHAR = 64L
        const val PROPERTY_CASES = 20_000
        const val MAX_TOKENS = 60
        const val SMALL_BOUND = 40

        /** What hostile notes are made of: markup, Markdown, line breaks and invisible characters. */
        val HOSTILE_TOKENS = listOf(
            "<", ">", "[", "]", "(", ")", "](", "<b>", "[x](y)", "\n", "\r\n", "\r", "  ", "\t", "- ", "* ", "1. ",
            "**", "`", "```\n", "~~~\n", "# ", "a", "word ", "https://elsewhere.example", "\u202E", "\u2066", "\u0000",
            "\u001B", "\u0085", "\uD83D\uDE00", "\uD83D",
        )
    }
}
