package io.github.nytka_app.pendant

/** Profile text for the tests: a complete one, and helpers to break it one field at a time. */
object ProfileFixtures {
    const val SERVICE = "11110000-0000-1000-8000-00805f9b34fb"
    const val AUDIO = "11110001-0000-1000-8000-00805f9b34fb"
    const val CODEC = "11110002-0000-1000-8000-00805f9b34fb"
    const val BUTTON = "11110003-0000-1000-8000-00805f9b34fb"

    /** A fragmented recorder with a u16 counter, a codec check, a battery and a button. */
    val full =
        """
        {
          "schema": 1,
          "id": "test-band",
          "name": "Test Band",
          "source": "a made-up recorder for tests",
          "sourceDate": "2026-12-15",
          "verifiedOnHardware": false,
          "discovery": { "serviceUuid": "$SERVICE", "namePattern": "Test Band" },
          "audio": {
            "characteristic": "$AUDIO",
            "codec": { "id": 21, "characteristic": "$CODEC" },
            "frames": { "kind": "fragmented", "counterBytes": 2, "fragmentBytes": 1, "endian": "little" },
            "join": "none"
          },
          "battery": { "characteristic": "00002a19-0000-1000-8000-00805f9b34fb" },
          "button": { "characteristic": "$BUTTON", "codeBytes": 1, "events": { "1": "single-tap", "2": "double-tap" } },
          "storage": "none"
        }
        """.trimIndent()

    /** [full] with [from] replaced by [to]; fails the test if [from] is not in it, so a typo cannot pass silently. */
    fun edit(
        from: String,
        to: String,
        text: String = full,
    ): String {
        require(text.contains(from)) { "fixture does not contain: $from" }
        return text.replace(from, to)
    }
}
