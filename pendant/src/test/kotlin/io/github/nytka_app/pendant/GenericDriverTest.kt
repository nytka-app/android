package io.github.nytka_app.pendant

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** The generic driver's frame side: what a profile makes of the notifications of a recorder. */
class GenericDriverTest {
    private var clock = 5_000L

    private fun frames(profileText: String): ProfileFrames {
        val profile =
            (RecorderProfiles.parse(profileText) as? ProfileResult.Valid)?.profile ?: error("fixture refused")
        return ProfileFrames.of(profile) { clock }
    }

    private fun feed(
        decoder: ProfileFrames,
        vararg notifications: ByteArray,
    ): List<AudioFrame> =
        notifications.flatMap {
            clock += 10
            decoder.accept(it)
        }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun `frames are reassembled across a counter wrap`() {
        val decoder = frames(ProfileFixtures.edit("\"counterBytes\": 2", "\"counterBytes\": 1"))

        val out =
            feed(
                decoder,
                bytes(254, 0, 0xA1),
                bytes(255, 1, 0xA2),
                bytes(0, 0, 0xB1),
                bytes(1, 1, 0xB2),
                bytes(2, 0, 0xC1),
            )

        assertEquals(2, out.size)
        assertArrayEquals(bytes(0xA1, 0xA2), out[0].payload)
        assertArrayEquals(bytes(0xB1, 0xB2), out[1].payload)
        assertEquals(0L, decoder.lostNotifications)
        assertEquals(0L, decoder.droppedFrames)
    }

    @Test
    fun `a u16 little endian counter wraps at 65535`() {
        val decoder = frames(ProfileFixtures.full)

        val out = feed(decoder, bytes(0xFF, 0xFF, 0, 1), bytes(0x00, 0x00, 0, 2), bytes(0x01, 0x00, 0, 3))

        assertEquals(2, out.size)
        assertEquals(0L, decoder.lostNotifications)
    }

    @Test
    fun `a u16 big endian counter reads the high byte first`() {
        val decoder = frames(ProfileFixtures.edit("\"endian\": \"little\"", "\"endian\": \"big\""))

        val out = feed(decoder, bytes(0x01, 0xFF, 0, 1), bytes(0x02, 0x00, 0, 2), bytes(0x02, 0x01, 0, 3))

        assertEquals(2, out.size)
        assertEquals(0L, decoder.lostNotifications)
    }

    @Test
    fun `a gap in the counter drops the partial frame and counts the loss`() {
        val decoder = frames(ProfileFixtures.full)

        val out =
            feed(
                decoder,
                bytes(0, 0, 0, 1),
                bytes(1, 0, 1, 2),
                bytes(5, 0, 2, 3),
                bytes(6, 0, 0, 4),
                bytes(7, 0, 0, 5),
            )

        assertEquals(1, out.size)
        assertArrayEquals(bytes(4), out.single().payload)
        assertEquals(3L, decoder.lostNotifications)
        assertEquals(1L, decoder.droppedFrames)
    }

    @Test
    fun `a pair of ten millisecond packets becomes one twenty millisecond packet`() {
        val decoder = frames(ProfileFixtures.edit("\"join\": \"none\"", "\"join\": \"pair-10ms\""))

        val out =
            feed(
                decoder,
                bytes(0, 0, 0, 0xB0, 1, 2),
                bytes(1, 0, 0, 0xB0, 3, 4),
                bytes(2, 0, 0, 0xB0, 5, 6),
                bytes(3, 0, 0, 0xB0, 7, 8),
                bytes(4, 0, 0, 0xB0, 9, 9),
            )

        assertEquals(2, out.size)
        assertArrayEquals(bytes(0xB1, 1, 2, 3, 4), out[0].payload)
        assertArrayEquals(bytes(0xB1, 5, 6, 7, 8), out[1].payload)
    }

    @Test
    fun `twenty millisecond packets pass a pair rule unchanged`() {
        val decoder = frames(ProfileFixtures.edit("\"join\": \"none\"", "\"join\": \"pair-10ms\""))

        val out = feed(decoder, bytes(0, 0, 0, 0xB8, 1), bytes(1, 0, 0, 0xB8, 2))

        assertEquals(1, out.size)
        assertArrayEquals(bytes(0xB8, 1), out.single().payload)
    }

    private val fixed =
        """
        {"schema":1,"id":"fixed","name":"Fixed","source":"s","sourceDate":"2026-01-02","verifiedOnHardware":false,
         "discovery":{"serviceUuid":"${ProfileFixtures.SERVICE}"},
         "audio":{"characteristic":"${ProfileFixtures.AUDIO}","codec":{"id":21},
                  "frames":{"kind":"fixed","length":4,"skipBytes":1}}}
        """.trimIndent()

    @Test
    fun `a fixed length profile cuts every notification into whole frames`() {
        val decoder = frames(fixed)

        val out = feed(decoder, bytes(9, 1, 2, 3, 4, 5, 6, 7, 8, 7, 7))

        assertEquals(2, out.size)
        assertArrayEquals(bytes(1, 2, 3, 4), out[0].payload)
        assertArrayEquals(bytes(5, 6, 7, 8), out[1].payload)
        assertEquals(1L, decoder.droppedFrames)
        assertEquals(5_010L, out[0].capturedAtMs)
    }

    @Test
    fun `a fixed length profile with carry joins a frame split across notifications`() {
        val decoder = frames(fixed.replace("\"skipBytes\":1", "\"skipBytes\":0,\"carry\":true"))

        val out = feed(decoder, bytes(1, 2, 3), bytes(4, 5, 6), bytes(7, 8))

        assertEquals(2, out.size)
        assertArrayEquals(bytes(1, 2, 3, 4), out[0].payload)
        assertArrayEquals(bytes(5, 6, 7, 8), out[1].payload)
        assertEquals(0L, decoder.droppedFrames)
    }

    @Test
    fun `reset forgets a half assembled frame`() {
        val decoder = frames(ProfileFixtures.full)
        feed(decoder, bytes(0, 0, 0, 1), bytes(1, 0, 1, 2))

        decoder.reset()
        val out = feed(decoder, bytes(9, 0, 0, 7), bytes(10, 0, 0, 8))

        assertEquals(1, out.size)
        assertArrayEquals(bytes(7), out.single().payload)
    }
}
