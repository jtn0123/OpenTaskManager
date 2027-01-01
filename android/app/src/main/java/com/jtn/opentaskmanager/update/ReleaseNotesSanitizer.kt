package com.jtn.opentaskmanager.update

/** Bidirectional formatting characters, which can make text read differently than it is. */
private val BIDI_CONTROLS = setOf(
    '\u061C', '\u200E', '\u200F', '\u202A', '\u202B', '\u202C', '\u202D', '\u202E',
    '\u2066', '\u2067', '\u2068', '\u2069',
)

/** Long enough for a full release's notes. They are saved with the update they belong to. */
internal const val MAX_RELEASE_NOTES_CHARS = 8_000

/** Raw notes are cut at this many times the shown limit before anything else reads them. */
internal const val RAW_NOTES_MULTIPLIER = 4

/**
 * Most link passes before [breakLeftoverLinks] finishes the job. One pass removes every link,
 * nested ones included; another is needed only where removing a link brought a ']' and a '('
 * together, as in "[a][](x)(y)".
 */
private const val MAX_LINK_PASSES = 8

/**
 * Release notes as plain text of a limited length: no control or bidirectional characters, no HTML
 * tags, only the labels of Markdown links, and little of the other Markdown markers. Every step is
 * linear in the input.
 *
 * Tidying joins lines and drops markers, which can bring the parts of a tag or link together, so
 * the text is stripped once more after it.
 *
 * [view] lets a test count the characters each step reads.
 */
internal fun sanitizeReleaseNotes(
    raw: String?,
    maxChars: Int = MAX_RELEASE_NOTES_CHARS,
    view: (CharSequence) -> CharSequence = { it },
): String {
    if (raw.isNullOrBlank()) return ""
    val rawCap = maxChars * RAW_NOTES_MULTIPLIER
    val truncatedRaw = raw.length > rawCap
    val bounded = if (truncatedRaw) raw.take(rawCap) else raw
    val normalized = bounded
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .filterNot { (it.isISOControl() && it != '\n' && it != '\t') || it in BIDI_CONTROLS }
    val tidied = tidyReleaseNotesMarkdown(stripReleaseNotesMarkup(normalized, view), view)
    val plain = stripReleaseNotesMarkup(tidied, view).trim()
    return if (!truncatedRaw && plain.length <= maxChars) {
        plain
    } else {
        // Never end on half of a surrogate pair, which would show as a broken character.
        val cut = plain.take(maxChars).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
        cut.trimEnd() + "…"
    }
}

/**
 * Removes every HTML tag and replaces every Markdown link with its label, nested ones included,
 * so that no `<…>` (without a '<' or line break inside) and no `[label](target)` (label without
 * ']', target without ')', neither with a line break) is left.
 */
internal fun stripReleaseNotesMarkup(text: String, view: (CharSequence) -> CharSequence = { it }): String {
    var current = removeTags(view(text))
    repeat(MAX_LINK_PASSES) {
        val next = removeLinks(view(current))
        if (next == current) return current
        current = next
    }
    return if (containsLink(view(current))) breakLeftoverLinks(view(current)) else current
}

/**
 * One pass that leaves no tag: each '<' is kept on a stack (per line) and each '>' removes
 * everything from the latest open '<', so "<<b>i>" goes whole, as the innermost-first rewriting
 * of `<[^<>\n]*>` would remove it. What is left has no '<' with a '>' after it on its line, so
 * removing more characters later cannot make a tag.
 */
private fun removeTags(text: CharSequence): String {
    val out = StringBuilder(text.length)
    val opens = ArrayDeque<Int>()
    for (i in text.indices) {
        val c = text[i]
        when {
            c == '\n' -> opens.clear()
            c == '<' -> opens.addLast(out.length)
            c == '>' && opens.isNotEmpty() -> {
                out.setLength(opens.removeLast())
                continue
            }
        }
        out.append(c)
    }
    return out.toString()
}

/** For each index, the first ')' at or after it on its line, or -1. */
private fun nextCloseParens(text: CharSequence): IntArray {
    val next = IntArray(text.length + 1)
    next[text.length] = -1
    for (i in text.length - 1 downTo 0) {
        next[i] = when (text[i]) {
            ')' -> i
            '\n' -> -1
            else -> next[i + 1]
        }
    }
    return next
}

/** Where the target ends (its ')') if a "](" starts at [i] and a ')' follows on its line; -1 otherwise. */
private fun targetEnd(text: CharSequence, nextClose: IntArray, i: Int): Int =
    if (text[i] == ']' && text.getOrNull(i + 1) == '(') nextClose[i + 2] else -1

/**
 * One pass over the links: '[' goes on a stack (per line), a ']' not followed by "(" closes the
 * latest one as plain brackets, and "](" with a ')' later on the line ends a link: its target up
 * to that ')' and its '[' are removed and its label stays. Nested links go in the same pass. The
 * ')' is looked up, not searched for, so "[a](x[a](x…" without one stays linear.
 */
private fun removeLinks(text: CharSequence): String {
    val nextClose = nextCloseParens(text)
    val kept = StringBuilder(text.length)
    val dropped = BooleanArray(text.length)
    val opens = ArrayDeque<Int>()
    var i = 0
    while (i < text.length) {
        val c = text[i]
        val end = if (opens.isEmpty()) -1 else targetEnd(text, nextClose, i)
        if (end >= 0) {
            dropped[opens.removeLast()] = true
            i = end + 1
            continue
        }
        when (c) {
            '\n' -> opens.clear()
            '[' -> opens.addLast(kept.length)
            ']' -> opens.removeLastOrNull()
        }
        kept.append(c)
        i++
    }
    val out = StringBuilder(kept.length)
    for (k in kept.indices) {
        if (!dropped[k]) out.append(kept[k])
    }
    return out.toString()
}

/** Whether a `[label](target)` link is left: a '[' with no ']' after it, then "](", then a ')', all on one line. */
private fun containsLink(text: CharSequence): Boolean {
    val nextClose = nextCloseParens(text)
    var open = false
    for (i in text.indices) {
        when (text[i]) {
            '\n' -> open = false
            '[' -> open = true
            ']' -> {
                if (open && targetEnd(text, nextClose, i) >= 0) return true
                open = false
            }
        }
    }
    return false
}

/**
 * For the hostile notes that [MAX_LINK_PASSES] did not settle: removes the links once more,
 * then drops every '(' that would follow a ']', so no "](" and so no link can be left. Only
 * removing characters, it cannot make a tag either.
 */
private fun breakLeftoverLinks(text: CharSequence): String {
    val linkless = removeLinks(text)
    val out = StringBuilder(linkless.length)
    for (c in linkless) {
        if (c == '(' && out.lastOrNull() == ']') continue
        out.append(c)
    }
    return out.toString()
}
