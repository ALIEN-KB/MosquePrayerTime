package com.mosqueprayertime.scanner

/**
 * Seven-segment lookup. Segment bit order (MSB→LSB): a b c d e f g
 *
 *    aaa
 *   f   b
 *    ggg
 *   e   c
 *    ddd
 */
object SevenSegment {
    const val A = 0b1000000
    const val B = 0b0100000
    const val C = 0b0010000
    const val D = 0b0001000
    const val E = 0b0000100
    const val F = 0b0000010
    const val G = 0b0000001

    /** Canonical patterns plus common font variants (6/7/9 with or without tails). */
    private val PATTERNS: List<Pair<Int, Int>> = listOf(
        (A or B or C or D or E or F) to 0,
        (B or C) to 1,
        (A or B or D or E or G) to 2,
        (A or B or C or D or G) to 3,
        (B or C or F or G) to 4,
        (A or C or D or F or G) to 5,
        (A or C or D or E or F or G) to 6,
        (C or D or E or F or G) to 6,          // 6 without top bar
        (A or B or C) to 7,
        (A or B or C or F) to 7,               // 7 with left tail
        (A or B or C or D or E or F or G) to 8,
        (A or B or C or D or F or G) to 9,
        (A or B or C or F or G) to 9,          // 9 without bottom bar
    )

    data class Match(val digit: Int, val distance: Int)

    /** Nearest digit by Hamming distance over the 7 segment bits. */
    fun decode(code: Int): Match {
        var best = Match(-1, Int.MAX_VALUE)
        for ((pattern, digit) in PATTERNS) {
            val d = Integer.bitCount(pattern xor code)
            if (d < best.distance) best = Match(digit, d)
        }
        return best
    }
}
