package com.hydrogen.ai.model

/**
 * Lets one message carry far more photos than a service takes in a request, without squeezing them into tiny grid
 * tiles or leaving any out. Up to [perRequest] photos go in one request as usual (as they are, then in 2 by 2 grids).
 * Past that, Orbit first reads the photos in rounds: each round is its own ordinary request with a share of the
 * photos, and asks the model for short numbered notes on each one. The final request then carries every note, plus
 * a smaller overview of the photos, and the model answers from both. Each round stays within the service's own
 * per-request limit; the cost is one extra request per round.
 */
object PhotoReadingPlan {

    /** Tiles per grid that still keep each photo readable, a 2 by 2 grid. Denser grids shrink each photo too far. */
    const val READABLE_TILES = 4

    /** The longest one round's notes may be once they come back; anything past it is cut. */
    const val MAX_ROUND_NOTES_CHARS = 8_000

    /** The words each photo's note may run to, asked of the model. */
    const val WORDS_PER_NOTE = 60

    /** About what one photo's note costs in the answer request: up to 60 words plus its "Photo N:" label. */
    const val NOTE_TOKENS_PER_PHOTO = 100

    /**
     * About how many tokens the notes for [total] photos add to the answer request when they are read in parts, or 0
     * when they aren't. Each part's notes are clipped at [MAX_ROUND_NOTES_CHARS], so that bounds the total too.
     */
    fun notesTokens(total: Int, cap: Int, canCombine: Boolean = true): Int {
        if (!needsReading(total, cap, canCombine)) return 0
        val clipped = rounds(total, cap, canCombine).size * ((MAX_ROUND_NOTES_CHARS + 3) / 3.5).toInt()
        return minOf(total * NOTE_TOKENS_PER_PHOTO, clipped) + NOTE_TOKENS_PER_PHOTO
    }

    /** The most photos one request can carry with each still readable. */
    fun perRequest(cap: Int, canCombine: Boolean = true): Int = when {
        cap <= 0 -> 0
        canCombine -> cap * READABLE_TILES
        else -> cap
    }

    /** True when the photos are more than one request can carry readably, so Orbit reads them in rounds first. */
    fun needsReading(photoCount: Int, cap: Int, canCombine: Boolean = true): Boolean {
        val per = perRequest(cap, canCombine)
        return per > 0 && photoCount > per
    }

    /**
     * True when every reading request fits [budgetTokens]. A request carries at most [cap] images, because a round's
     * photos are combined into grids; the notes are short and not counted here.
     */
    fun everyRoundFits(photoCount: Int, cap: Int, tokensPerImage: Int, budgetTokens: Int, canCombine: Boolean = true): Boolean {
        val sizes = rounds(photoCount, cap, canCombine).map { it.count() }
        return sizes.isNotEmpty() && sizes.all { minOf(it, cap).toLong() * tokensPerImage <= budgetTokens }
    }

    /**
     * The rounds, as 0-based index ranges in the original order, each at most [perRequest] photos and as even as
     * possible, so 40 photos at 32 a round read as 20 and 20 rather than 32 and 8.
     */
    fun rounds(photoCount: Int, cap: Int, canCombine: Boolean = true): List<IntRange> {
        val per = perRequest(cap, canCombine)
        if (per <= 0 || photoCount <= 0) return emptyList()
        val count = (photoCount + per - 1) / per
        val base = photoCount / count
        val remainder = photoCount % count
        val ranges = ArrayList<IntRange>(count)
        var start = 0
        for (i in 0 until count) {
            val size = base + if (i < remainder) 1 else 0
            ranges += start until start + size
            start += size
        }
        return ranges
    }

    /**
     * The text of one round's request. [first] and [last] are 1-based photo numbers within the whole set of
     * [total]; the person's own words go in quoted, so the notes look for what they asked about.
     */
    fun readingPrompt(userText: String, first: Int, last: Int, total: Int): String {
        val asked = userText.trim().ifEmpty { "(No words, just the photos.)" }
        return "I'm sending $total photos, more than fit in one message, so you're seeing them in parts. " +
            "This part has photos $first to $last.\n\n" +
            "My message about all $total photos is:\n\"\"\"\n$asked\n\"\"\"\n\n" +
            "Don't answer my message yet. Write one short note per photo in this part, starting with its number, " +
            "like \"Photo $first:\". Say what matters for my message, and copy any text, numbers, names or prices " +
            "that might be needed exactly as they appear. Keep each note under $WORDS_PER_NOTE words. " +
            "Write only the notes."
    }

    /**
     * What one round brought back: the notes, or null when that round couldn't be read. [maybeCounted] says the
     * service may have read and charged for a round whose notes never arrived.
     */
    data class RoundNotes(
        val first: Int,
        val last: Int,
        val notes: String?,
        val missing: List<Int> = if (notes == null) (first..last).toList() else emptyList(),
        val maybeCounted: Boolean = false
    )

    /** The block added to the final request's copy of the message, with every round's notes in order. */
    fun notesBlock(total: Int, rounds: List<RoundNotes>): String {
        val overview = if (rounds.all { it.missing.isEmpty() }) {
            "The images attached here are a smaller overview of the same photos."
        } else {
            "Some photos couldn't be read. Only rely on the overview images for numbers actually present. " +
                "Do not infer the contents of missing photos."
        }
        val lead = "[Orbit note: this message has $total photos, more than this service can look at closely at " +
            "once, so Orbit read them in ${rounds.size} parts first. The notes below cover the photos by number, " +
            "in the order they were attached. $overview]"
        val sections = rounds.map { round ->
            val range = if (round.first == round.last) "Photo ${round.first}" else "Photos ${round.first} to ${round.last}"
            val body = round.notes?.let(::boundedNotes) ?: "These couldn't be read this time."
            val gaps = if (round.notes != null && round.missing.isNotEmpty())
                "\n[Orbit note: missing from this part: ${round.missing.joinToString()}.]" else ""
            "$range:\n$body$gaps"
        }
        return (listOf(lead) + sections + "[End of Orbit's photo notes]").joinToString("\n\n")
    }

    /** The line under the reply while a round is being read. */
    fun progressLabel(first: Int, last: Int, total: Int): String =
        if (first == last) "Reading photo $first of $total" else "Reading photos $first to $last of $total"

    /** Describe capacity, not a fixed batch size: uneven rounds can mix grids and single photos. */
    fun trayText(total: Int, cap: Int, rounds: Int): String {
        if (rounds < 2 || cap <= 0) return ""
        val capacity = if (total > rounds.toLong() * cap) {
            val grids = if (cap == 1) "1 grid" else "$cap grids"
            "$grids of up to $READABLE_TILES photos"
        } else {
            if (cap == 1) "1 photo" else "$cap photos"
        }
        return "$total photos in $rounds rounds. Each round fits $capacity. That's $rounds extra requests."
    }

    /** The warning shown with the message once it's sent. */
    fun sendNote(total: Int, rounds: Int): String =
        "This message has $total photos, more than fit clearly in one request, so Orbit will read " +
            "them in $rounds parts before answering."

    /** Apply the limit before retaining notes in memory as well as when formatting a request. */
    internal fun boundedNotes(text: String): String {
        val notes = text.trim()
        val marker = " [cut for length]"
        if (notes.length <= MAX_ROUND_NOTES_CHARS ||
            (notes.length <= MAX_ROUND_NOTES_CHARS + marker.length && notes.endsWith(marker))) return notes
        return takeWhole(notes, MAX_ROUND_NOTES_CHARS).trimEnd() + marker
    }

    /** At most [max] chars, never ending on the first half of an emoji's surrogate pair. */
    private fun takeWhole(text: String, max: Int): String =
        text.take(max).let { if (it.isNotEmpty() && it.last().isHighSurrogate()) it.dropLast(1) else it }
}
