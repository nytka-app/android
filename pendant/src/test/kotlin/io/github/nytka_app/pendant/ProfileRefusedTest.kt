package io.github.nytka_app.pendant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every refusal is a fixed sentence that names the field, so a person can fix the file without reading code. */
class ProfileRefusedTest {
    private fun refusal(
        text: String,
        bundled: Boolean = false,
    ): String =
        when (val result = RecorderProfiles.parse(text, bundled)) {
            is ProfileResult.Refused -> result.sentence
            is ProfileResult.Valid -> error("accepted a profile that should be refused")
        }

    @Test
    fun `malformed profile refused - not json`() {
        assertEquals("Profile refused: the file is not valid JSON.", refusal("{ not json"))
        assertEquals("Profile refused: the file is not valid JSON.", refusal("[1, 2]"))
    }

    @Test
    fun `malformed profile refused - a missing field is named`() {
        val text = ProfileFixtures.edit("\"serviceUuid\": \"${ProfileFixtures.SERVICE}\", ", "")

        assertEquals("Profile refused: `discovery.serviceUuid` is missing.", refusal(text))
    }

    @Test
    fun `malformed profile refused - a wrong value is named`() {
        assertEquals(
            "Profile refused: `discovery.serviceUuid` is not valid.",
            refusal(ProfileFixtures.edit(ProfileFixtures.SERVICE, "not-a-uuid")),
        )
        assertEquals(
            "Profile refused: `audio.frames.counterBytes` is not valid.",
            refusal(ProfileFixtures.edit("\"counterBytes\": 2", "\"counterBytes\": 9")),
        )
        assertEquals(
            "Profile refused: `sourceDate` is not valid.",
            refusal(ProfileFixtures.edit("2026-12-15", "last week")),
        )
        assertEquals(
            "Profile refused: `audio.codec.id` is not valid.",
            refusal(ProfileFixtures.edit("\"id\": 21", "\"id\": \"opus\"")),
        )
        assertEquals(
            "Profile refused: `audio.join` is not valid.",
            refusal(ProfileFixtures.edit("\"join\": \"none\"", "\"join\": \"triple\"")),
        )
        assertEquals(
            "Profile refused: `button.events` is not valid.",
            refusal(ProfileFixtures.edit("\"1\": \"single-tap\"", "\"x\": \"single-tap\"")),
        )
    }

    @Test
    fun `malformed profile refused - an unknown field is named, never ignored`() {
        assertEquals(
            "Profile refused: `audio.erase` is not a field of schema 1.",
            refusal(ProfileFixtures.edit("\"join\": \"none\"", "\"join\": \"none\", \"erase\": true")),
        )
        assertEquals(
            "Profile refused: `onConnect` is not a field of schema 1.",
            refusal(ProfileFixtures.edit("\"storage\": \"none\"", "\"storage\": \"none\", \"onConnect\": \"x\"")),
        )
    }

    @Test
    fun `malformed profile refused - a newer schema is not guessed at`() {
        assertEquals(
            "Profile refused: schema version 2 is not supported.",
            refusal(ProfileFixtures.edit("\"schema\": 1", "\"schema\": 2")),
        )
        assertEquals("Profile refused: `schema` is missing.", refusal("{}"))
    }

    @Test
    fun `malformed profile refused - storage other than none has no driver to carry it`() {
        assertEquals(
            "Profile refused: `storage` is not valid.",
            refusal(ProfileFixtures.edit("\"storage\": \"none\"", "\"storage\": \"custody\"")),
        )
    }

    @Test
    fun `an imported profile cannot carry code or commands`() {
        val session = ProfileFixtures.edit("\"storage\": \"none\"", "\"session\": \"plaud\"")
        val commands =
            ProfileFixtures.edit(
                "\"storage\": \"none\"",
                "\"commands\": {\"characteristic\": \"${ProfileFixtures.CODEC}\"}",
            )

        assertEquals(
            "Profile refused: `session` is only allowed in a profile bundled with the app.",
            refusal(session),
        )
        assertEquals(
            "Profile refused: `commands` is only allowed in a profile bundled with the app.",
            refusal(commands),
        )
    }

    @Test
    fun `a bundled profile may name only the sessions and drivers the app has`() {
        val unknown = ProfileFixtures.edit("\"storage\": \"none\"", "\"session\": \"made-up\"")

        assertEquals("Profile refused: `session` is not valid.", refusal(unknown, bundled = true))
        assertTrue(refusal(unknown, bundled = true).startsWith("Profile refused: "))
    }
}
