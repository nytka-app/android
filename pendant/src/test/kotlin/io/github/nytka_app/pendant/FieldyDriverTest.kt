package io.github.nytka_app.pendant

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** Fieldy is a profile and no code: these tests read the bundled file and run it through the generic decoder. */
class FieldyDriverTest {
    private val profile = BundledProfiles.load().profiles.single { it.id == "fieldy" }

    private fun frame(fill: Int) = ByteArray(40) { if (it == 0) 0xB8.toByte() else fill.toByte() }

    @Test
    fun `FieldyDriver is read from its definition file and is not verified on hardware`() {
        assertEquals(UUID.fromString("4fafc201-1fb5-459e-8fcc-c5c9c331914b"), profile.serviceUuid)
        assertEquals(UUID.fromString("82a48422-3ca9-4156-ae67-4170f58666e0"), profile.audioCharacteristic)
        assertEquals(FrameRule.Fixed(length = 40, skipBytes = 0, carry = false), profile.frames)
        assertEquals(21, profile.codec)
        assertEquals("2026-08-20", profile.sourceDate)
        assertTrue(profile.source.contains("290db6c9"))
        assertFalse(profile.verifiedOnHardware)
        assertNull(profile.session)
        assertNull(profile.commands)
    }

    @Test
    fun `FieldyDriver stores nothing, so audio said while the phone is away is lost`() {
        val capabilities = profile.capabilities()

        assertEquals(StorageKind.None, capabilities.storage)
        assertFalse(capabilities.audioSwitch)
        assertFalse(capabilities.haptic)
    }

    @Test
    fun `FieldyDriver cuts a notification of six frames into six 40 byte frames`() {
        val frames = ProfileFrames.of(profile) { 2_000 }
        val notification = (1..6).fold(ByteArray(0)) { all, i -> all + frame(i) }

        val out = frames.accept(notification)

        assertEquals(6, out.size)
        out.forEachIndexed { i, f -> assertArrayEquals(frame(i + 1), f.payload) }
        assertEquals(2_000L, out[0].capturedAtMs)
        assertEquals(0L, frames.droppedFrames)
    }

    @Test
    fun `FieldyDriver counts the bytes that make no whole frame as dropped`() {
        val frames = ProfileFrames.of(profile) { 0 }

        val out = frames.accept(frame(1) + ByteArray(7))

        assertEquals(1, out.size)
        assertEquals(1L, frames.droppedFrames)
    }
}
