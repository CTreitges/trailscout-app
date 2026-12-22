package de.ctreitges.locuscraft.recording

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RecordingTextsTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(day: Int, hour: Int, minute: Int) =
        LocalDateTime.of(2026, 12, day, hour, minute).atZone(berlin).toInstant().toEpochMilli()

    @Test
    fun gapOnOneDayShowsOnlyTheTimes() {
        assertEquals("10:12" to "10:40", RecordingTexts.gapTimes(RecordingGap(at(22, 10, 12), at(22, 10, 40)), berlin))
    }

    @Test
    fun gapOverMidnightShowsTheDates() {
        val gap = RecordingGap(at(21, 18, 5), at(22, 9, 30))
        assertEquals("21.12.2026 18:05" to "22.12.2026 09:30", RecordingTexts.gapTimes(gap, berlin))
    }

    @Test
    fun everyProblemHasItsOwnText() {
        val texts = RecordingProblem.entries.map(RecordingTexts::problem)
        assertEquals(texts.size, texts.toSet().size)
    }
}
