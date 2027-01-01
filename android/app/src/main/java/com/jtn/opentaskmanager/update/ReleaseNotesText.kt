package com.jtn.opentaskmanager.update

/** "## Fixes": up to three spaces, one to six '#', then the heading's text (if any). */
private val HEADING = Regex("""^ {0,3}#{1,6}(?:[ \t]+(.*))?$""")

/** "- item", "* item" or "+ item", kept at its indentation so nested items stay nested. */
private val BULLET = Regex("""^([ \t]*)[-*+][ \t]+(.*)$""")

/** "1. item" or "1) item", kept as written. */
private val NUMBERED = Regex("""^[ \t]*\d{1,9}[.)][ \t]+.*$""")

/** A code fence: up to three spaces, then three or more backticks or tildes, then its info text. */
private val FENCE = Regex("""^ {0,3}(`{3,}|~{3,})(.*)$""")

/**
 * "**bold**" on one line. The text neither starts nor ends with a space and the markers are not
 * inside a word, so "x**2 + y**2" and "a ** b" stay as they are. The text stops at the next '*',
 * so a pass stays linear.
 */
private val BOLD = Regex("""(?<![\p{L}\p{N}])\*\*([^*\s](?:[^*\n]*[^*\s])?)\*\*(?![\p{L}\p{N}])""")

/** "`code`" on one line. */
private val INLINE_CODE = Regex("""`([^`\n]+)`""")

/** An open code fence: its character and how many of them opened it. */
private data class Fence(val char: Char, val length: Int)

private fun openingFence(line: CharSequence): Fence? {
    val match = FENCE.matchEntire(line) ?: return null
    val marker = match.groupValues[1]
    // A backtick fence's info text has no backtick: "```a``` b" is inline code, not a fence.
    if (marker[0] == '`' && '`' in match.groupValues[2]) return null
    return Fence(marker[0], marker.length)
}

private fun closesFence(line: CharSequence, fence: Fence): Boolean {
    val match = FENCE.matchEntire(line) ?: return false
    val marker = match.groupValues[1]
    return marker[0] == fence.char && marker.length >= fence.length && match.groupValues[2].isBlank()
}

/**
 * The tidied lines, built in one buffer: continuation lines are appended to the line being built
 * instead of copying it, so joining stays linear however many lines join. Bold and code lose
 * their markers once a line is finished (joins included); code block lines are kept as written.
 */
private class PlainLines(capacity: Int, private val view: (CharSequence) -> CharSequence) {
    private val out = StringBuilder(capacity)
    private val current = StringBuilder()
    private var currentIsCode = false
    private var started = false
    private var finished = 0

    fun start(line: CharSequence, code: Boolean = false) {
        finish()
        current.setLength(0)
        current.append(line)
        currentIsCode = code
        started = true
    }

    fun join(continuation: String) {
        current.append(' ').append(continuation)
    }

    private fun finish() {
        if (!started) return
        if (finished++ > 0) out.append('\n')
        if (currentIsCode) {
            out.append(current)
        } else {
            val bold = BOLD.replace(view(current.toString())) { it.groupValues[1] }
            out.append(INLINE_CODE.replace(view(bold)) { it.groupValues[1] })
        }
    }

    fun build(): String {
        finish()
        return out.toString()
    }
}

/** Adds one line outside a code block to [lines]; returns whether a list item is open after it. */
private fun tidyLine(rawLine: String, line: CharSequence, inItem: Boolean, lines: PlainLines): Boolean {
    val heading = HEADING.matchEntire(line)
    val bullet = BULLET.matchEntire(line)
    return when {
        heading != null -> {
            lines.start(heading.groupValues[1].trim())
            false
        }
        bullet != null -> {
            lines.start(bullet.groupValues[1] + "• " + bullet.groupValues[2].trimEnd())
            true
        }
        NUMBERED.matches(line) -> {
            lines.start(rawLine.trimEnd())
            true
        }
        inItem && rawLine.isNotBlank() && rawLine.first().isWhitespace() -> {
            lines.join(rawLine.trim())
            true
        }
        else -> {
            lines.start(rawLine)
            false
        }
    }
}

/**
 * Tidies the Markdown that release notes are written in, so it reads as plain text instead of
 * showing its markers: a heading loses its '#'s, a list item's marker becomes "•", bold and code
 * lose their '**' and backticks, and the indented lines that continue a list item, bulleted or
 * numbered (Markdown wrapped at a fixed width), join it, so the screen wraps the item once
 * instead of twice. Lines inside a fenced code block are kept exactly as written (the fences
 * themselves go). Everything else, emphasis with one '*' or '_' included, is left as written: it
 * is plain text either way, and the markers are too easily part of a name or a sum.
 *
 * [view] lets a test count the characters read.
 */
internal fun tidyReleaseNotesMarkdown(text: String, view: (CharSequence) -> CharSequence = { it }): String {
    val lines = PlainLines(text.length, view)
    var fence: Fence? = null
    var inItem = false
    for (rawLine in text.split('\n')) {
        val line = view(rawLine)
        val open = fence
        if (open != null) {
            if (closesFence(line, open)) fence = null else lines.start(rawLine, code = true)
            continue
        }
        fence = openingFence(line)
        inItem = fence == null && tidyLine(rawLine, line, inItem, lines)
    }
    return lines.build()
}
