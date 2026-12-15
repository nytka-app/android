package io.github.nytka_app.pendant

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaudDriverTest {
    private val plaud = FakePlaud()
    private val session = PlaudSession(plaud).also { s -> plaud.listener = { s.onNotification(it) } }

    private fun profile(): RecorderProfile =
        BundledProfiles.load().profiles.single { it.id == "plaud-notepin" }

    @Test
    fun `PlaudDriver setup runs the commands in order and the recorder starts streaming`() =
        runTest {
            assertTrue(session.start())

            assertTrue(session.running)
            assertEquals(
                listOf(PlaudSession.CMD_STOP_RECORD, PlaudSession.CMD_START_RECORD, PlaudSession.CMD_SYNC_START),
                plaud.numbers,
            )
        }

    @Test
    fun `PlaudDriver setup carries the session the recorder answered with`() =
        runTest {
            session.start()

            val sync = plaud.commands.last()
            assertEquals(7, sync[3].toInt()) // the session id, a u64 little endian after the three header bytes
            assertEquals(3 + 24, sync.size)
        }

    @Test
    fun `PlaudDriver never sends a command outside the allowlist, so it never erases`() =
        runTest {
            session.start()
            session.battery()
            session.stop()

            assertEquals(setOf(9, 20, 23, 28, 30), PlaudSession.ALLOWED)
            assertTrue(plaud.numbers.all { it in PlaudSession.ALLOWED })
            assertTrue(plaud.numbers.isNotEmpty())
        }

    @Test
    fun `PlaudDriver setup gives up after three tries when the recorder never answers`() =
        runTest {
            plaud.silentOn += PlaudSession.CMD_START_RECORD

            assertFalse(session.start())

            assertFalse(session.running)
            assertEquals(3, plaud.numbers.count { it == PlaudSession.CMD_START_RECORD })
        }

    @Test
    fun `PlaudDriver setup fails at once when the link cannot be written`() =
        runTest {
            plaud.failWrites = true

            assertFalse(session.start())
            assertTrue(plaud.commands.isEmpty())
        }

    @Test
    fun `PlaudDriver stop ends the stream and the recording and then sends nothing more`() =
        runTest {
            session.start()
            plaud.commands.clear()

            session.stop()
            session.stop()

            assertEquals(listOf(PlaudSession.CMD_SYNC_STOP, PlaudSession.CMD_STOP_RECORD), plaud.numbers)
            assertFalse(session.running)
        }

    @Test
    fun `PlaudDriver stop before a start writes nothing`() =
        runTest {
            session.stop()

            assertTrue(plaud.commands.isEmpty())
        }

    @Test
    fun `PlaudDriver reads the battery from the answer`() =
        runTest {
            plaud.batteryPercent = 63

            assertEquals(63, session.battery())
        }

    @Test
    fun `PlaudDriver has no battery when the recorder is silent`() =
        runTest {
            plaud.silentOn += PlaudSession.CMD_BATTERY

            assertNull(session.battery())
        }

    @Test
    fun `PlaudDriver audio chunks come out of the notifications`() {
        val chunks = mutableListOf<ByteArray>()
        plaud.listener = { session.onNotification(it)?.let(chunks::add) }

        plaud.audio(byteArrayOf(1, 2, 3), position = 10)
        plaud.audio(byteArrayOf(4), position = 13)
        plaud.endOfStream()

        assertEquals(2, chunks.size)
        assertArrayEquals(byteArrayOf(1, 2, 3), chunks[0])
        assertArrayEquals(byteArrayOf(4), chunks[1])
    }

    @Test
    fun `PlaudDriver ignores an audio notification cut short`() {
        assertNull(session.onNotification(byteArrayOf(2, 0, 0, 0, 0, 0, 0, 0, 0)))
        assertNull(session.onNotification(byteArrayOf(2, 0, 0, 0, 0, 1, 0, 0, 0, 9, 1)))
        assertNull(session.onNotification(ByteArray(0)))
    }

    @Test
    fun `PlaudDriver cuts the chunks into 80 byte frames across notifications`() {
        val frames = ProfileFrames.of(profile()) { 1_000 }
        val out = mutableListOf<AudioFrame>()
        plaud.listener = {
            session.onNotification(it)?.let { chunk -> out += frames.accept(chunk) }
        }
        val frame = ByteArray(80) { if (it == 0) 0xB8.toByte() else it.toByte() }

        plaud.audio(frame.copyOfRange(0, 50))
        assertTrue(out.isEmpty())
        plaud.audio(frame.copyOfRange(50, 80) + frame.copyOfRange(0, 20))

        assertEquals(1, out.size)
        assertArrayEquals(frame, out[0].payload)
    }

    @Test
    fun `PlaudDriver joins 10 ms packets in pairs to 20 ms`() {
        val frames = ProfileFrames.of(profile()) { 1_000 }
        val first = ByteArray(80) { if (it == 0) 0xB0.toByte() else 1 }
        val second = ByteArray(80) { if (it == 0) 0xB0.toByte() else 2 }

        val out = frames.accept(first) + frames.accept(second)

        assertEquals(1, out.size)
        assertEquals(0xB1.toByte(), out[0].payload[0])
        assertEquals(1 + 79 + 79, out[0].payload.size)
    }

    @Test
    fun `PlaudDriver is a bundled session with its own command characteristic and nothing stored`() {
        val plaudProfile = profile()

        assertEquals("plaud", plaudProfile.session)
        assertEquals("00002bb1-0000-1000-8000-00805f9b34fb", plaudProfile.commands.toString())
        assertEquals(StorageKind.None, plaudProfile.capabilities().storage)
        assertFalse(plaudProfile.verifiedOnHardware)
    }
}
