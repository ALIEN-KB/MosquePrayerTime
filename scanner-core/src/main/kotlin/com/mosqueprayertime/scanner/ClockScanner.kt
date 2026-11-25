package com.mosqueprayertime.scanner

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One decoded digit inside a row (x in working-image coordinates). */
data class Digit(val value: Int, val distance: Int, val left: Int, val right: Int)

/** A horizontal band of LED digits found on the clock. */
data class LedRow(
    val left: Int, val top: Int, val right: Int, val bottom: Int,
    val digits: List<Digit>,
    /** Parsed H:MM if the row looks like a time, else null. */
    val time: ClockTime?,
    /** Green rows mark the current/next prayer on many clocks. */
    val isGreen: Boolean,
    /** Number of segments whose reading was borderline; lower means a cleaner read. */
    val uncertainSegments: Int = 0,
    /** Every distinct time this row decoded to under different thresholds, best first. */
    val alternatives: List<ClockTime> = listOfNotNull(time),
) {
    val centerY get() = (top + bottom) / 2.0
    val height get() = bottom - top
    val text get() = digits.joinToString("") { it.value.toString() }
    val totalDistance get() = digits.sumOf { it.distance }
}

data class ScanResult(
    /** Six times in [Prayer] order, or null if the six prayer rows were not found. */
    val times: List<ClockTime>?,
    /** Index into [Prayer.entries] of the highlighted (green) row, if any. */
    val highlighted: Int?,
    /** The six rows used for [times], in order. */
    val prayerRows: List<LedRow>,
    /** Every row that was detected, for debugging/overlays. */
    val allRows: List<LedRow>,
    /** Scale from working image back to the input image. */
    val scaleToInput: Double,
    /** Count of rule violations (implausible hour, wrong order). 0 is best. */
    val ruleViolations: Int,
) {
    val isComplete get() = times != null
}

/**
 * Reads the six prayer times from a photo/frame of an LED mosque clock.
 *
 * Pipeline:
 *  1. Find LED-coloured pixels (red/orange or green glow) → connected components.
 *  2. Group components into horizontal rows.
 *  3. For each row: adaptive brightness threshold, italic de-skew, split into digit cells,
 *     decode each cell by sampling the 7 segments.
 *  4. Pick the 6 consecutive H:MM rows that are most evenly spaced, aligned and plausible.
 *
 * No OCR and no Arabic text recognition are involved: the prayer is identified by row order.
 */
class ClockScanner(
    /** Optional hook receiving each chosen de-skewed binary row image (for debugging/tuning). */
    private val debugSink: ((label: String, bin: BooleanArray, width: Int, height: Int) -> Unit)? = null,
) {

    fun scan(input: RgbImage): ScanResult {
        val img = input.resizedToFit(maxSide = 1280, minSide = 900)
        val scaleToInput = input.width.toDouble() / img.width
        val rows = findRows(img).mapNotNull { readRow(img, it) }.sortedBy { it.centerY }
        return selectPrayerRows(rows, scaleToInput)
    }

    // ---------------------------------------------------------------- step 1+2: rows

    private class Box(var minX: Int, var minY: Int, var maxX: Int, var maxY: Int, var area: Int, var green: Int, var red: Int) {
        val h get() = maxY - minY + 1
        val w get() = maxX - minX + 1
        fun absorb(o: Box) {
            minX = min(minX, o.minX); minY = min(minY, o.minY)
            maxX = max(maxX, o.maxX); maxY = max(maxY, o.maxY)
            area += o.area; green += o.green; red += o.red
        }
        fun vOverlap(o: Box) = min(maxY, o.maxY) - max(minY, o.minY) + 1
    }

    /** 0 = not LED, 1 = red/orange glow, 2 = green glow. */
    private fun ledColor(p: Int): Int {
        val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
        if (r >= 120 && r - g >= 60 && r - b >= 60) return 1
        if (g >= 120 && g - b >= 55 && g - r >= -40) return 2
        return 0
    }

    private fun findRows(img: RgbImage): List<Box> {
        val w = img.width; val h = img.height
        val color = ByteArray(w * h)
        for (i in color.indices) color[i] = ledColor(img.pixels[i]).toByte()

        // Connected components (8-connected) of LED-coloured pixels.
        val label = IntArray(w * h)
        val stack = IntArray(w * h)
        val boxes = ArrayList<Box>()
        val minArea = max(8, (w * h) / 60000)
        for (start in color.indices) {
            if (color[start].toInt() == 0 || label[start] != 0) continue
            val id = boxes.size + 1
            var sp = 0; stack[sp++] = start; label[start] = id
            val box = Box(w, h, -1, -1, 0, 0, 0)
            while (sp > 0) {
                val p = stack[--sp]
                val x = p % w; val y = p / w
                box.minX = min(box.minX, x); box.maxX = max(box.maxX, x)
                box.minY = min(box.minY, y); box.maxY = max(box.maxY, y)
                box.area++
                if (color[p].toInt() == 2) box.green++ else box.red++
                for (dy in -1..1) {
                    val ny = y + dy; if (ny < 0 || ny >= h) continue
                    for (dx in -1..1) {
                        val nx = x + dx; if (nx < 0 || nx >= w) continue
                        val q = ny * w + nx
                        if (color[q].toInt() != 0 && label[q] == 0) { label[q] = id; stack[sp++] = q }
                    }
                }
            }
            boxes.add(box)
        }
        val comps = boxes.filter { it.area >= minArea && it.h >= 6 }
        if (comps.isEmpty()) return emptyList()

        // Group components whose vertical extents overlap strongly into rows.
        val rows = ArrayList<Box>()
        for (c in comps.sortedBy { it.minY + it.maxY }) {
            val row = rows.firstOrNull { it.vOverlap(c) >= 0.5 * min(it.h, c.h) }
            if (row != null) row.absorb(c)
            else rows.add(Box(c.minX, c.minY, c.maxX, c.maxY, c.area, c.green, c.red))
        }
        // Rows can be chained together through glare; merge again until stable.
        var merged = true
        while (merged) {
            merged = false
            loop@ for (i in rows.indices) for (j in i + 1 until rows.size) {
                if (rows[i].vOverlap(rows[j]) >= 0.5 * min(rows[i].h, rows[j].h)) {
                    rows[i].absorb(rows[j]); rows.removeAt(j); merged = true; break@loop
                }
            }
        }
        return splitTallRows(mergeFragmentedRows(rows), color, w)
    }

    /**
     * At low resolution a digit's top and bottom halves can become separate components,
     * producing two thin "rows" stacked on each other. Merge such neighbours.
     */
    private fun mergeFragmentedRows(rows: MutableList<Box>): MutableList<Box> {
        if (rows.size < 3) return rows
        rows.sortBy { it.minY }
        val medianH = rows.map { it.h }.sorted()[rows.size / 2]
        var i = 0
        while (i < rows.size - 1) {
            val a = rows[i]; val b = rows[i + 1]
            val gap = b.minY - a.maxY
            val unionH = max(a.maxY, b.maxY) - min(a.minY, b.minY) + 1
            val hOverlap = min(a.maxX, b.maxX) - max(a.minX, b.minX)
            if (gap <= 0.25 * medianH && unionH <= 1.3 * medianH && max(a.h, b.h) < 0.85 * medianH && hOverlap > 0) {
                a.absorb(b); rows.removeAt(i + 1)
            } else i++
        }
        return rows
    }

    /**
     * Glare or reflections can glue two LED rows into one tall box. Split boxes that are much
     * taller than the typical row at the emptiest horizontal line.
     */
    private fun splitTallRows(rows: List<Box>, color: ByteArray, w: Int): List<Box> {
        if (rows.size < 3) return rows
        val medianH = rows.map { it.h }.sorted()[rows.size / 2]
        val out = ArrayList<Box>()
        val queue = ArrayDeque(rows)
        while (queue.isNotEmpty()) {
            val r = queue.removeFirst()
            if (r.h < 1.5 * medianH) { out.add(r); continue }
            val counts = IntArray(r.h) { dy ->
                var n = 0
                val base = (r.minY + dy) * w
                for (x in r.minX..r.maxX) if (color[base + x].toInt() != 0) n++
                n
            }
            val lo = (medianH * 0.6).toInt(); val hi = r.h - lo
            if (lo >= hi) { out.add(r); continue }
            var cut = lo
            for (dy in lo until hi) if (counts[dy] < counts[cut]) cut = dy
            val topH = cut; val y = r.minY + cut
            queue.addFirst(Box(r.minX, y + 1, r.maxX, r.maxY, r.area / 2, r.green / 2, r.red / 2))
            queue.addFirst(Box(r.minX, r.minY, r.maxX, y - 1, r.area / 2, r.green / 2, r.red / 2).takeIf { topH > 2 } ?: continue)
        }
        return out
    }

    // ---------------------------------------------------------------- step 3: digits

    private fun luminance(p: Int): Int =
        (77 * ((p shr 16) and 0xFF) + 150 * ((p shr 8) and 0xFF) + 29 * (p and 0xFF)) shr 8

    private fun readRow(img: RgbImage, box: Box): LedRow? {
        if (box.h < 8) return null
        val padY = (box.h * 0.08).roundToInt()
        val padX = (box.h * 0.15).roundToInt()
        val left = max(0, box.minX - padX); val right = min(img.width - 1, box.maxX + padX)
        val top = max(0, box.minY - padY); val bottom = min(img.height - 1, box.maxY + padY)
        val bw = right - left + 1; val bh = bottom - top + 1
        // Two brightness measures: luminance works for well-exposed LEDs; "whiteness" (min of
        // R,G,B) works for over-exposed shots where the segment cores clip to white while the
        // glow around them stays saturated red/green.
        val lum = IntArray(bw * bh)
        val white = IntArray(bw * bh)
        for (y in 0 until bh) for (x in 0 until bw) {
            val p = img.pixels[(top + y) * img.width + left + x]
            lum[y * bw + x] = luminance(p)
            white[y * bw + x] = min((p shr 16) and 0xFF, min((p shr 8) and 0xFF, p and 0xFF))
        }

        // The scene has up to 3 brightness classes: dark panel, coloured glow, over-exposed core.
        // Try several thresholds and keep the one that decodes most cleanly.
        val green = box.green >= 0.35 * (box.green + box.red)
        val variants = ArrayList<Pair<LedRow, Pair<BooleanArray, Int>?>>()
        for (channel in listOf(lum, white)) {
            val t1 = otsu(channel, 0)
            val t2 = otsu(channel, t1 + 1)
            for (t in listOf(t1, t2, (t1 + t2) / 2).distinct()) {
                val bin = BooleanArray(channel.size) { channel[it] > t }
                val row = decodeBinaryRow(bin, bw, bh, left, top, green) ?: continue
                variants.add(row to lastSheared)
            }
        }
        if (variants.isEmpty()) return null
        variants.sortBy { rowQuality(it.first) }
        val (best, bestBin) = variants.first()
        bestBin?.let { (b, bw2) -> debugSink?.invoke("row_${box.minY}_${best.text}", b, bw2, bh) }
        val alternatives = variants.filter { rowQuality(it.first) < 100.0 }.mapNotNull { it.first.time }.distinct()
        return best.copy(alternatives = alternatives, isGreen = isGreenRow(img, best, box) ?: green)
    }

    /**
     * Colour of the minutes digits only: reflections and neighbouring glow tend to pollute the
     * left side of a row, while the last two digits are reliably the LED colour.
     */
    private fun isGreenRow(img: RgbImage, row: LedRow, box: Box): Boolean? {
        if (row.digits.size < 2) return null
        val x0 = max(0, row.digits[row.digits.size - 2].left)
        val x1 = min(img.width - 1, row.digits.last().right)
        var g = 0; var r = 0
        for (y in box.minY..box.maxY) for (x in x0..x1) {
            when (ledColor(img.pixels[y * img.width + x])) { 1 -> r++; 2 -> g++ }
        }
        if (g + r == 0) return null
        return g > r
    }

    /** Lower is better: invalid rows are heavily penalised, then segment mismatches. */
    private fun rowQuality(r: LedRow): Double =
        (if (r.time == null) 100.0 else 0.0) + r.totalDistance * 2.0 + r.uncertainSegments * 0.75 + abs(r.digits.size - 3.5)

    private fun otsu(values: IntArray, minValue: Int): Int {
        val hist = IntArray(256)
        var n = 0
        for (v in values) if (v >= minValue) { hist[v]++; n++ }
        if (n == 0) return 255
        var sum = 0.0
        for (i in 0..255) sum += i.toDouble() * hist[i]
        var sumB = 0.0; var wB = 0; var bestVar = -1.0; var best = minValue
        for (t in 0..255) {
            wB += hist[t]; if (wB == 0) continue
            val wF = n - wB; if (wF == 0) break
            sumB += t.toDouble() * hist[t]
            val mB = sumB / wB; val mF = (sum - sumB) / wF
            val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (between > bestVar) { bestVar = between; best = t }
        }
        return best
    }

    /** Finds the italic slant (shift per pixel of height) that maximises empty columns. */
    private fun estimateShear(bin: BooleanArray, w: Int, h: Int): Double {
        var bestS = 0.0; var bestEmpty = -1
        var s = -0.05
        while (s <= 0.40001) {
            val off = ceil(abs(s) * h).toInt()
            val cols = IntArray(w + 2 * off + 1)
            for (y in 0 until h) {
                val shift = (-s * (h - 1 - y)).roundToInt() + off
                val base = y * w
                for (x in 0 until w) if (bin[base + x]) cols[x + shift]++
            }
            var first = -1; var last = -1
            for (i in cols.indices) if (cols[i] > 0) { if (first < 0) first = i; last = i }
            var empty = 0
            if (first >= 0) for (i in first..last) if (cols[i] == 0) empty++
            if (empty > bestEmpty || (empty == bestEmpty && abs(s) < abs(bestS))) { bestEmpty = empty; bestS = s }
            s += 0.025
        }
        return bestS
    }

    private var lastSheared: Pair<BooleanArray, Int>? = null

    private data class Blob(var x0: Int, var x1: Int, var top: Int, var bottom: Int) {
        val w get() = x1 - x0 + 1
        val h get() = bottom - top + 1
    }

    /**
     * The glow box of a row is taller than its digits and often clips the neighbouring rows'
     * digits. Keep only the vertical band of lit lines that carries the most pixels.
     */
    private fun keepMainBand(bin: BooleanArray, w: Int, h: Int) {
        val rowCount = IntArray(h) { y -> var n = 0; for (x in 0 until w) if (bin[y * w + x]) n++; n }
        val tolerance = max(1, h / 40)
        var bestStart = 0; var bestEnd = -1; var bestMass = -1
        var y = 0
        while (y < h) {
            if (rowCount[y] == 0) { y++; continue }
            val start = y; var end = y; var mass = 0; var empty = 0
            while (y < h && empty <= tolerance) {
                if (rowCount[y] == 0) empty++ else { empty = 0; end = y; mass += rowCount[y] }
                y++
            }
            if (mass > bestMass) { bestMass = mass; bestStart = start; bestEnd = end }
            y = end + 1
        }
        for (yy in 0 until h) if (yy < bestStart || yy > bestEnd) for (x in 0 until w) bin[yy * w + x] = false
    }

    private fun decodeBinaryRow(bin0: BooleanArray, w0: Int, h: Int, left: Int, top: Int, green: Boolean): LedRow? {
        keepMainBand(bin0, w0, h)
        // De-skew italic digits with a horizontal shear so segments become axis-aligned.
        val s = estimateShear(bin0, w0, h)
        val off = ceil(abs(s) * h).toInt()
        val w = w0 + 2 * off
        val bin = BooleanArray(w * h)
        for (y in 0 until h) {
            val shift = (-s * (h - 1 - y)).roundToInt() + off
            for (x in 0 until w0) if (bin0[y * w0 + x]) bin[y * w + x + shift] = true
        }
        lastSheared = bin to w

        // Column runs → candidate blobs.
        val noise = max(1, h / 30)
        val colCount = IntArray(w) { x -> var n = 0; for (y in 0 until h) if (bin[y * w + x]) n++; n }
        var blobs = ArrayList<Blob>()
        var x = 0
        while (x < w) {
            if (colCount[x] < noise) { x++; continue }
            val x0 = x
            while (x < w && colCount[x] >= noise) x++
            blobs.add(verticalExtent(bin, w, h, x0, x - 1))
        }
        if (blobs.isEmpty()) return null
        val maxH = blobs.maxOf { it.h }
        if (maxH < h * 0.4) return null
        blobs = ArrayList(blobs.filter { it.h >= 0.55 * maxH })   // drop colons, dots, specks
        if (blobs.isEmpty()) return null

        val digitTop = median(blobs.map { it.top })
        val digitBottom = median(blobs.map { it.bottom })
        val dh = digitBottom - digitTop + 1
        if (dh < 7) return null

        // Merge pieces of one digit that broke apart (e.g. a dark middle column).
        var i = 0
        while (i < blobs.size - 1) {
            val a = blobs[i]; val b = blobs[i + 1]
            if (b.x0 - a.x1 - 1 <= dh * 0.05 && b.x1 - a.x0 + 1 <= dh * 0.75) {
                blobs[i] = Blob(a.x0, b.x1, min(a.top, b.top), max(a.bottom, b.bottom)); blobs.removeAt(i + 1)
            } else i++
        }

        // Split blobs where neighbouring digits glued together through glow.
        val wide = blobs.filter { it.w >= 0.35 * dh }.map { it.w }
        val dw = if (wide.isEmpty()) (dh * 0.55).roundToInt() else median(wide.filter { it <= dh * 0.9 }.ifEmpty { listOf((dh * 0.55).roundToInt()) })
        val cells = ArrayList<Blob>()
        for (b in blobs) {
            val n = (b.w.toDouble() / (dw * 1.08)).roundToInt()
            if (n >= 2 && b.w > dw * 1.5) {
                val step = b.w.toDouble() / n
                for (k in 0 until n) {
                    val cx0 = b.x0 + (k * step).roundToInt()
                    val cx1 = b.x0 + ((k + 1) * step).roundToInt() - 1
                    cells.add(Blob(cx0, cx1, b.top, b.bottom))
                }
            } else cells.add(b)
        }
        if (cells.size > 8) return null

        lastUncertain = 0
        val digits = cells.map { c ->
            // Every digit except "1" has vertical segments reaching its own top and bottom,
            // so the cell's own extent is the most accurate frame for sampling segments.
            val ownTop = if (c.h >= 0.7 * dh) c.top else digitTop
            val ownBottom = if (c.h >= 0.7 * dh) c.bottom else digitBottom
            val m = decodeCell(bin, w, c, ownTop, ownBottom, dw)
            // Map sheared x back to (approximate) image x at the row's middle.
            Digit(m.digit, m.distance, left + c.x0 - off, left + c.x1 - off)
        }
        val time = parseTime(digits, cells)
        return LedRow(left, top, left + w0 - 1, top + h - 1, digits, time, green, lastUncertain)
    }

    private fun verticalExtent(bin: BooleanArray, w: Int, h: Int, x0: Int, x1: Int): Blob {
        var t = h; var b = -1
        for (y in 0 until h) {
            val base = y * w
            for (x in x0..x1) if (bin[base + x]) { if (y < t) t = y; b = y; break }
        }
        return Blob(x0, x1, t, max(t, b))
    }

    private fun decodeCell(bin: BooleanArray, w: Int, c: Blob, top: Int, bottom: Int, dw: Int): SevenSegment.Match {
        val dh = bottom - top + 1
        // A "1" only lights the right-hand vertical segments: a narrow cell.
        if (c.w < 0.34 * dh && c.w < 0.6 * dw) return SevenSegment.Match(1, 0)

        fun frac(fx0: Double, fx1: Double, fy0: Double, fy1: Double): Double {
            val x0 = c.x0 + (fx0 * c.w).toInt(); val x1 = c.x0 + (fx1 * c.w).toInt()
            val y0 = top + (fy0 * dh).toInt(); val y1 = top + (fy1 * dh).toInt()
            var on = 0; var n = 0
            for (y in y0 until max(y0 + 1, y1)) for (x in x0 until max(x0 + 1, x1)) {
                if (x < 0 || x >= w || y < 0 || y * w + x >= bin.size) continue
                n++; if (bin[y * w + x]) on++
            }
            return if (n == 0) 0.0 else on.toDouble() / n
        }

        val seg = doubleArrayOf(
            frac(0.36, 0.64, 0.00, 0.16), // a
            frac(0.72, 1.00, 0.14, 0.40), // b
            frac(0.72, 1.00, 0.60, 0.86), // c
            frac(0.36, 0.64, 0.84, 1.00), // d
            frac(0.00, 0.28, 0.60, 0.86), // e
            frac(0.00, 0.28, 0.14, 0.40), // f
            frac(0.36, 0.64, 0.42, 0.58), // g
        )
        val peak = seg.max()
        val thr = max(0.18, peak * 0.42)
        var code = 0
        var uncertain = 0
        for (v in seg) {
            code = (code shl 1) or (if (v >= thr) 1 else 0)
            if (v > thr * 0.6 && v < thr * 1.6) uncertain++
        }
        val m = SevenSegment.decode(code)
        lastUncertain += uncertain
        return m
    }

    /** Segments that were close to the on/off threshold in the last decoded row. */
    private var lastUncertain = 0

    /**
     * A prayer row reads "H MM" or "HH MM". The minutes are the last two cells; the hour
     * cells come before the widest gap.
     */
    private fun parseTime(digits: List<Digit>, cells: List<Blob>): ClockTime? {
        if (digits.size !in 3..4) return null
        if (digits.any { it.distance > 1 }) return null
        val hour = if (digits.size == 3) digits[0].value else digits[0].value * 10 + digits[1].value
        val minute = digits[digits.size - 2].value * 10 + digits.last().value
        if (hour !in 1..12 || minute !in 0..59) return null
        // The hour/minute gap should be the widest gap in the row.
        val gaps = (1 until cells.size).map { cells[it].x0 - cells[it - 1].x1 }
        val hmGap = gaps[cells.size - 3]
        if (gaps.any { it > hmGap * 1.25 }) return null
        return ClockTime(hour, minute)
    }

    // ---------------------------------------------------------------- step 4: choose rows

    private fun selectPrayerRows(rows: List<LedRow>, scale: Double): ScanResult {
        val candidates = rows.filter { it.alternatives.isNotEmpty() }
        val n = Prayer.entries.size
        if (candidates.size < n) return ScanResult(null, null, emptyList(), rows, scale, Int.MAX_VALUE)

        var best: List<LedRow>? = null; var bestTimes: List<ClockTime>? = null
        var bestScore = Double.MAX_VALUE; var bestViolations = 0
        for (start in 0..candidates.size - n) {
            val win = candidates.subList(start, start + n)
            // For each slot prefer the cleanest reading that is plausible for that prayer;
            // e.g. a "7" misread in the Asr row is replaced by the next-best reading "5".
            val times = win.mapIndexed { i, r ->
                r.alternatives.firstOrNull { it.hour in Prayer.entries[i].plausibleHours } ?: r.alternatives.first()
            }
            val heights = win.map { it.height.toDouble() }
            val meanH = heights.average()
            val gaps = (1 until n).map { win[it].centerY - win[it - 1].centerY }
            val gapCv = stdDev(gaps) / gaps.average()
            val hCv = stdDev(heights) / meanH
            val rightAlign = stdDev(win.map { it.digits.last().right.toDouble() }) / meanH
            val violations = PrayerRules.violations(times)
            val fallbacks = win.indices.count { times[it] != win[it].alternatives.first() }
            val score = gapCv * 10 + hCv * 5 + rightAlign * 2 + violations * 3 + fallbacks * 0.5
            if (score < bestScore) { bestScore = score; best = win; bestTimes = times; bestViolations = violations }
        }
        val chosen = best!!
        val greens = chosen.indices.filter { chosen[it].isGreen }
        return ScanResult(
            times = bestTimes,
            highlighted = greens.singleOrNull(),
            prayerRows = chosen,
            allRows = rows,
            scaleToInput = scale,
            ruleViolations = bestViolations,
        )
    }

    private fun median(v: List<Int>): Int = v.sorted()[v.size / 2]

    private fun stdDev(v: List<Double>): Double {
        val m = v.average()
        return sqrt(v.sumOf { (it - m) * (it - m) } / v.size)
    }
}
