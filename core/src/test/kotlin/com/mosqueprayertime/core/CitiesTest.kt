package com.mosqueprayertime.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CitiesTest {
    @Test fun loadsBundledList() {
        assertTrue(Cities.all.size > 50)
        assertTrue(Cities.all.any { it.name == "Lahore" && it.zone.id == "Asia/Karachi" })
    }

    @Test fun nearestNamesAGpsFix() {
        assertEquals("Lahore", Cities.nearest(31.47, 74.27)?.name)
        assertNull(Cities.nearest(0.0, 0.0), "middle of the ocean")
    }

    @Test fun searchPrefersPrefixMatches() {
        val r = Cities.search("hyd")
        assertEquals(2, r.size)
        assertTrue(r.all { it.name.startsWith("Hyderabad") })
        assertEquals("Multan", Cities.search("mult").first().name)
    }

    @Test fun suggestsMethodByCountry() {
        assertEquals(CalcMethod.KARACHI, Cities.search("Lahore").first().suggestedMethod)
        assertEquals(CalcMethod.UMM_AL_QURA, Cities.search("Riyadh").first().suggestedMethod)
    }
}
