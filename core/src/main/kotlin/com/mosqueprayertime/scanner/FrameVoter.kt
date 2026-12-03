package com.mosqueprayertime.scanner

/**
 * Combines scan results from many camera frames. LED clocks flicker (multiplexing) and phone
 * cameras add noise, so a single frame can misread a digit. A value is accepted only when the
 * same reading wins a clear majority across recent frames.
 */
class FrameVoter(
    private val requiredVotes: Int = 4,
    private val window: Int = 12,
    private val minAgreement: Double = 0.6,
) {
    data class Consensus(
        val times: List<ClockTime>,
        /** Fraction of frames agreeing with the chosen value, per prayer. */
        val agreement: List<Double>,
        val highlighted: Int?,
        val frames: Int,
    )

    private val history = ArrayDeque<ScanResult>()

    val frameCount get() = history.size

    fun reset() = history.clear()

    /** Adds a frame's result; incomplete results are ignored. */
    fun add(result: ScanResult) {
        if (!result.isComplete) return
        history.addLast(result)
        while (history.size > window) history.removeFirst()
    }

    /** 0..1, how close we are to a confident reading (for a progress indicator). */
    fun progress(): Float {
        val c = bestGuess() ?: return 0f
        val minVotes = c.agreement.minOf { it } * c.frames
        return (minVotes / requiredVotes).toFloat().coerceIn(0f, 1f)
    }

    /** The current majority reading, whether or not it is confident yet. */
    fun bestGuess(): Consensus? {
        if (history.isEmpty()) return null
        val n = Prayer.entries.size
        val times = ArrayList<ClockTime>(n)
        val agreement = ArrayList<Double>(n)
        for (slot in 0 until n) {
            val counts = history.groupingBy { it.times!![slot] }.eachCount()
            val (value, votes) = counts.maxBy { it.value }
            times.add(value)
            agreement.add(votes.toDouble() / history.size)
        }
        val highlight = history.mapNotNull { it.highlighted }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        return Consensus(times, agreement, highlight, history.size)
    }

    /** Non-null once every prayer has a clear, repeated reading. */
    fun consensus(): Consensus? {
        val c = bestGuess() ?: return null
        val ok = c.agreement.all { it >= minAgreement && it * c.frames >= requiredVotes - 1e-9 }
        return if (ok) c else null
    }
}
