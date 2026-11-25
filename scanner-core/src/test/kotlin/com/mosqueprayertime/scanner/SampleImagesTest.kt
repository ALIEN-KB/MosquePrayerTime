package com.mosqueprayertime.scanner

import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Runs the scanner against real photos of mosque clocks (src/test/resources/samples).
 * Expected values were read by hand from the photos.
 */
class SampleImagesTest {

    private fun load(name: String): RgbImage {
        val url = javaClass.getResource("/samples/$name") ?: error("missing sample $name")
        val bi = ImageIO.read(File(url.toURI()))
        val px = IntArray(bi.width * bi.height)
        bi.getRGB(0, 0, bi.width, bi.height, px, 0, bi.width)
        return RgbImage(bi.width, bi.height, px)
    }

    private fun t(s: String): ClockTime = s.split(":").let { ClockTime(it[0].toInt(), it[1].toInt()) }

    private fun check(name: String, expected: List<String>, expectedHighlight: Int? = null) {
        val dbg = System.getenv("SCANNER_DEBUG_DIR")?.let { File(it, name.substringBefore('.')).apply { mkdirs() } }
        val sink: ((String, BooleanArray, Int, Int) -> Unit)? = dbg?.let { dir ->
            { label, bin, w, h ->
                val bi = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
                for (y in 0 until h) for (x in 0 until w) bi.setRGB(x, y, if (bin[y * w + x]) 0xFFFFFF else 0)
                ImageIO.write(bi, "png", File(dir, "$label.png"))
            }
        }
        val result = ClockScanner(sink).scan(load(name))
        println("== $name")
        result.allRows.forEach {
            println("  row y=${it.top}-${it.bottom} x=${it.left}-${it.right} '${it.text}' -> ${it.time} alts=${it.alternatives} green=${it.isGreen} dist=${it.totalDistance}")
        }
        println("  times=${result.times} highlighted=${result.highlighted} violations=${result.ruleViolations}")
        assertEquals(expected.map(::t), result.times, name)
        if (expectedHighlight != null) assertEquals(expectedHighlight, result.highlighted, "$name highlight")
    }

    // Readable photos: the scanner must get every time right.
    @Test fun clockA() = check("clock_a.jpg", listOf("4:20", "1:30", "5:15", "6:55", "8:45", "2:00"), expectedHighlight = 2)

    @Test fun clockBWithReflections() = check("clock_b.jpg", listOf("5:15", "1:30", "4:15", "5:42", "7:15", "2:00"), expectedHighlight = 2)

    @Test fun springfieldLowRes() = check("springfield_lowres.jpg", listOf("5:45", "1:30", "6:00", "7:29", "9:05", "1:15"), expectedHighlight = 1)

    /**
     * Hard cases kept as a benchmark (prints accuracy, does not fail the build):
     *  - clock_a_zoomed: digital zoom + heavy over-exposure; the glow fills digit counters.
     *    The live scanner avoids this by locking exposure low and voting across frames.
     *  - spt30_lowres: 196 px web thumbnail.
     */
    @Test fun benchmarkHardCases() {
        val cases = mapOf(
            "clock_a_zoomed.jpg" to listOf("4:20", "1:30", "5:15", "6:55", "8:45", "2:00"),
            "spt30_lowres.jpg" to listOf("5:30", "1:15", "5:00", "6:59", "8:30", "1:30"),
        )
        for ((name, expected) in cases) {
            val result = ClockScanner().scan(load(name))
            val rowsRight = result.allRows.count { r -> r.time != null && r.time.toString() in expected }
            println("BENCHMARK $name: complete=${result.isComplete} times=${result.times} rowsReadCorrectly=$rowsRight/6")
        }
    }
}
