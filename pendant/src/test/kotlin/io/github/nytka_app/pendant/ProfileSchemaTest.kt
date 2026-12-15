package io.github.nytka_app.pendant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ProfileSchemaTest {
    private fun valid(text: String): RecorderProfile =
        when (val result = RecorderProfiles.parse(text)) {
            is ProfileResult.Valid -> result.profile
            is ProfileResult.Refused -> error("refused: ${result.sentence}")
        }

    @Test
    fun `a complete profile reads into its fields`() {
        val profile = valid(ProfileFixtures.full)

        assertEquals("test-band", profile.id)
        assertEquals("Test Band", profile.name)
        assertEquals("2026-12-15", profile.sourceDate)
        assertFalse(profile.verifiedOnHardware)
        assertEquals(UUID.fromString(ProfileFixtures.SERVICE), profile.serviceUuid)
        assertEquals("Test Band", profile.namePattern)
        assertEquals(UUID.fromString(ProfileFixtures.AUDIO), profile.audioCharacteristic)
        assertEquals(21, profile.codec)
        assertEquals(UUID.fromString(ProfileFixtures.CODEC), profile.codecCharacteristic)
        assertEquals(FrameRule.Fragmented(HeaderLayout(2, 1, Endian.Little)), profile.frames)
        assertEquals(JoinRule.None, profile.join)
        assertEquals(mapOf(1 to ButtonEvent.SingleTap, 2 to ButtonEvent.DoubleTap), profile.button?.events)
        assertNull(profile.session)
    }

    @Test
    fun `optional parts may be left out`() {
        val text =
            """
            {"schema":1,"id":"bare","name":"Bare","source":"s","sourceDate":"2026-01-02","verifiedOnHardware":false,
             "discovery":{"serviceUuid":"${ProfileFixtures.SERVICE}"},
             "audio":{"characteristic":"${ProfileFixtures.AUDIO}","codec":{"id":21},
                      "frames":{"kind":"fixed","length":40}}}
            """.trimIndent()

        val profile = valid(text)

        assertNull(profile.namePattern)
        assertNull(profile.codecCharacteristic)
        assertNull(profile.battery)
        assertNull(profile.button)
        assertEquals(FrameRule.Fixed(length = 40, skipBytes = 0, carry = false), profile.frames)
        assertEquals(JoinRule.None, profile.join)
    }

    @Test
    fun `a ten millisecond pair rule and a big endian counter read`() {
        val text =
            ProfileFixtures.edit("\"join\": \"none\"", "\"join\": \"pair-10ms\"").let {
                ProfileFixtures.edit("\"endian\": \"little\"", "\"endian\": \"big\"", it)
            }

        val profile = valid(text)

        assertEquals(JoinRule.PairTenMs, profile.join)
        assertEquals(FrameRule.Fragmented(HeaderLayout(2, 1, Endian.Big)), profile.frames)
    }

    @Test
    fun `capabilities follow the profile and promise nothing it cannot do`() {
        val capabilities = valid(ProfileFixtures.full).capabilities()

        assertEquals(StorageKind.None, capabilities.storage)
        assertEquals(setOf(ButtonEvent.SingleTap, ButtonEvent.DoubleTap), capabilities.buttons)
        assertFalse(capabilities.haptic)
        assertFalse(capabilities.audioSwitch)
        assertFalse(capabilities.settings.any)
        assertNull(capabilities.firmware)
        assertEquals(21.toByte(), capabilities.codec)
    }

    @Test
    fun `a profile that names a driver or a session is accepted only when bundled`() {
        val withSession = ProfileFixtures.edit("\"storage\": \"none\"", "\"storage\": \"none\", \"session\": \"plaud\"")

        assertTrue(RecorderProfiles.parse(withSession) is ProfileResult.Refused)
        assertTrue(RecorderProfiles.parse(withSession, bundled = true) is ProfileResult.Valid)
    }

    @Test
    fun `the name pattern is a literal that matches anywhere in the name, ignoring case`() {
        val profile = valid(ProfileFixtures.edit("\"namePattern\": \"Test Band\"", "\"namePattern\": \"a.b\""))

        assertTrue(profile.matchesName("my A.B pin"))
        assertFalse(profile.matchesName("my axb pin"))
    }
}
