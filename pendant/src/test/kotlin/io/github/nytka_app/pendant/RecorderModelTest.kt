package io.github.nytka_app.pendant

import org.junit.Assert.assertEquals
import org.junit.Test

class RecorderModelTest {
    @Test
    fun `a missing model reads as Omi`() {
        assertEquals(RecorderModel.Omi, RecorderModel.of(null))
    }

    @Test
    fun `a stored id reads back as its model and an unknown one as Omi`() {
        assertEquals(RecorderModel.Omi, RecorderModel.of(RecorderModel.Omi.id))
        assertEquals(RecorderModel.Omi, RecorderModel.of("a-model-from-a-newer-app"))
    }

    @Test
    fun `Omi pairs on its audio service`() {
        assertEquals(OmiUuids.AUDIO_SERVICE, RecorderModel.Omi.serviceUuid)
    }

    @Test
    fun `Limitless reads back from its id and pairs on its own service`() {
        assertEquals(RecorderModel.Limitless, RecorderModel.of(RecorderModel.Limitless.id))
        assertEquals(LimitlessUuids.SERVICE, RecorderModel.Limitless.serviceUuid)
    }

    @Test
    fun `Limitless keeps its audio on the phone until the app says so`() {
        val capabilities = RecorderModel.Limitless.capabilities
        assertEquals(StorageKind.Custody, capabilities.storage)
        assertEquals(setOf(ButtonEvent.DoubleTap), capabilities.buttons)
        assertEquals(false, capabilities.haptic)
        assertEquals(true, capabilities.audioSwitch)
    }

    @Test
    fun `the catalog lists Omi, Limitless and then the bundled profiles that are models`() {
        assertEquals(
            listOf("omi", "limitless", "omi-glass", "fieldy", "plaud-notepin"),
            RecorderModel.entries.map { it.id },
        )
    }

    @Test
    fun `a model made from a profile carries its source, date and verified flag`() {
        val fieldy = RecorderModel.of("fieldy")

        assertEquals("Fieldy", fieldy.displayName)
        assertEquals(false, fieldy.verifiedOnHardware)
        assertEquals("2026-08-20", fieldy.sourceDate)
        assertEquals(StorageKind.None, fieldy.capabilities.storage)
        assertEquals(fieldy.profile?.serviceUuid, fieldy.serviceUuid)
    }

    @Test
    fun `an imported profile joins the catalog and cannot take a taken id`() {
        val imported = (RecorderProfiles.parse(ProfileFixtures.full) as ProfileResult.Valid).profile
        val clash = imported.copy(id = "fieldy")
        try {
            RecorderModel.install(listOf(imported, clash))

            assertEquals("test-band", RecorderModel.entries.last().id)
            assertEquals(1, RecorderModel.entries.count { it.id == "fieldy" })
            assertEquals(RecorderProfiles.taken("fieldy"), RecorderModel.refusalFor(clash))
        } finally {
            RecorderModel.install(emptyList())
        }
        assertEquals(RecorderModel.Omi, RecorderModel.of("test-band"))
    }
}
