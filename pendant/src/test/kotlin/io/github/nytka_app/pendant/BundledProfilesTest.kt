package io.github.nytka_app.pendant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

class BundledProfilesTest {
    private val loaded = BundledProfiles.load()

    private fun bundled(id: String) = loaded.profiles.single { it.id == id }

    @Test
    fun `every bundled profile file is read and none is refused`() {
        assertEquals(emptyMap<String, String>(), loaded.refused)
        assertEquals(
            listOf("omi", "omi-glass", "fieldy", "plaud-notepin"),
            loaded.profiles.map { it.id },
        )
    }

    @Test
    fun `a file the index names but the app lacks is refused with a sentence`() {
        val result = BundledProfiles.load { path -> if (path.endsWith("index.json")) "[\"gone.json\"]" else null }

        assertTrue(result.profiles.isEmpty())
        assertEquals("Profile refused: the file is missing from the app.", result.refused["gone.json"])
    }

    @Test
    fun `no bundled profile promises storage, and none can write more than the notification switch`() {
        loaded.profiles.forEach {
            assertEquals(it.id, StorageKind.None, it.capabilities().storage)
            assertFalse(it.id, it.capabilities().haptic)
            assertFalse(it.id, it.capabilities().audioSwitch)
        }
    }

    @Test
    fun `only the profile that needs a session names one and its commands`() {
        assertEquals(listOf("plaud-notepin"), loaded.profiles.filter { it.session != null }.map { it.id })
        assertEquals(listOf("plaud-notepin"), loaded.profiles.filter { it.commands != null }.map { it.id })
    }

    @Test
    fun `the Omi profile says what the Omi driver does`() {
        val omi = bundled("omi")

        assertEquals(OmiUuids.AUDIO_SERVICE, omi.serviceUuid)
        assertEquals(OmiUuids.AUDIO_DATA, omi.audioCharacteristic)
        assertEquals(OmiUuids.AUDIO_CODEC, omi.codecCharacteristic)
        assertEquals(OPUS_FS320, omi.codec)
        assertEquals(OmiUuids.BATTERY_LEVEL, omi.battery)
        assertEquals(OmiUuids.BUTTON, omi.button?.characteristic)
        assertEquals(FrameRule.Fragmented(HeaderLayout.Omi), omi.frames)
        assertEquals(JoinRule.None, omi.join)
        assertEquals("omi", omi.driver)
        for (code in 0..MAX_CODE) {
            assertEquals("code $code", OmiDriver.button(code), omi.button?.events?.get(code))
        }
        assertEquals(OmiDriver.capabilities.buttons, omi.capabilities().buttons)
    }

    @Test
    fun `the Omi button profile reads the bytes the Omi parser reads`() {
        val button = bundled("omi").button
        assertNotNull(button)
        for (code in 0..MAX_CODE) {
            val bytes = byteArrayOf(code.toByte(), 0, 0, 0, 0, 0, 0, 0)
            assertEquals("code $code", OmiParsing.button(bytes), button?.event(bytes))
        }
    }

    @Test
    fun `the Omi profile is documentation, so it is not a model and the Omi driver stays Omi`() {
        assertEquals(1, RecorderModel.entries.count { it.id == "omi" })
        assertEquals(RecorderModel.Omi.capabilities, RecorderModel.of("omi").capabilities)
    }

    @Test
    fun `OmiGlass shares the Omi service, so it is told apart by its name`() {
        val glass = bundled("omi-glass")

        assertEquals(OmiUuids.AUDIO_SERVICE, glass.serviceUuid)
        assertTrue(glass.matchesName("OMI Glass 2"))
        assertFalse(glass.matchesName("Omi"))
        assertEquals(FrameRule.Fragmented(HeaderLayout.Omi), glass.frames)
    }

    @Test
    fun `the Plaud and Fieldy services are theirs alone`() {
        assertEquals(UUID.fromString("00001910-0000-1000-8000-00805f9b34fb"), bundled("plaud-notepin").serviceUuid)
        assertEquals(UUID.fromString("4fafc201-1fb5-459e-8fcc-c5c9c331914b"), bundled("fieldy").serviceUuid)
        assertEquals(JoinRule.PairTenMs, bundled("plaud-notepin").join)
    }

    @Test
    fun `no hardware has verified a profile that came from a source read only`() {
        assertEquals(
            listOf("omi"),
            loaded.profiles.filter { it.verifiedOnHardware }.map { it.id },
        )
    }

    @Test
    fun `docs devices lists every bundled profile with its source commit, its date and its verified flag`() {
        val docs = devicesDoc().lines()

        loaded.profiles.forEach { profile ->
            val row = docs.firstOrNull { it.startsWith("| `${profile.id}` |") }
            assertNotNull("docs/devices.md has no row for ${profile.id}", row)
            assertTrue("${profile.id}: date", row!!.contains(profile.sourceDate))
            val flag = if (profile.verifiedOnHardware) "| yes |" else "| no |"
            assertTrue("${profile.id}: verified flag", row.contains(flag))
            COMMIT.findAll(profile.source).forEach {
                assertTrue("${profile.id}: commit ${it.value}", row.contains(it.value.take(COMMIT_SHOWN)))
            }
        }
    }

    @Test
    fun `docs devices names every recorder the chooser offers`() {
        val docs = devicesDoc()

        RecorderModel.entries.forEach { assertTrue(it.id, docs.contains(it.displayName)) }
    }

    private fun devicesDoc(): String =
        listOf("../docs/devices.md", "docs/devices.md").map(::File).first { it.exists() }.readText()

    private companion object {
        const val MAX_CODE = 8
        const val COMMIT_SHOWN = 8
        val COMMIT = Regex("\\b(?=[0-9a-f]*\\d)[0-9a-f]{8,40}\\b")
    }
}
