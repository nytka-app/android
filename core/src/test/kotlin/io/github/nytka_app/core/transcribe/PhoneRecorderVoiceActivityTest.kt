package io.github.nytka_app.core.transcribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneRecorderVoiceActivityTest {
    /** [pattern]: one character per 20 ms buffer, `s` speech (loud), `.` silence (zero amplitude). */
    private fun frames(pattern: String) =
        pattern.map { c -> FloatArray(320) { if (c == 's') 0.5f else 0f } }

    @Test
    fun `silence alone makes no span`() {
        assertTrue(PhoneRecorderVoiceActivity.find(frames(".".repeat(500))).isEmpty())
    }

    @Test
    fun `speech is padded on both sides`() {
        val spans = PhoneRecorderVoiceActivity.find(frames(".".repeat(50) + "s".repeat(30) + ".".repeat(100)))

        assertEquals(listOf(40..89), spans)
    }

    @Test
    fun `a short pause stays inside one span and a long one splits it`() {
        val short = PhoneRecorderVoiceActivity.find(frames("s".repeat(20) + ".".repeat(30) + "s".repeat(20)))
        val long = PhoneRecorderVoiceActivity.find(frames("s".repeat(20) + ".".repeat(60) + "s".repeat(20)))

        assertEquals(1, short.size)
        assertEquals(2, long.size)
    }

    @Test
    fun `a click shorter than the minimum is dropped`() {
        assertTrue(PhoneRecorderVoiceActivity.find(frames(".".repeat(50) + "s".repeat(5) + ".".repeat(50))).isEmpty())
    }

    @Test
    fun `padding never crosses the start or end of the run`() {
        val spans = PhoneRecorderVoiceActivity.find(frames("s".repeat(20)))

        assertEquals(listOf(0..19), spans)
    }

    @Test
    fun `long speech is cut into pieces no longer than the maximum`() {
        val spans = PhoneRecorderVoiceActivity.find(frames("s".repeat(4000)))

        assertTrue(spans.all { it.count() <= PhoneRecorderVoiceActivity.MAX_FRAMES })
        assertEquals(4000, spans.sumOf { it.count() })
        assertEquals(0, spans.first().first)
        spans.zipWithNext().forEach { (a, b) -> assertEquals(a.last + 1, b.first) }
    }
}
