package io.github.nytka_app.pendant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.util.UUID

/**
 * Reads a recorder profile (schema 1, see docs/reference/recorder-profiles.md) from JSON text.
 *
 * The reader only ever builds a [RecorderProfile]: nothing in a profile is executed, a field it does not know is a
 * refusal (never ignored), and every refusal is one of five fixed sentences that name the field. [bundled] is true
 * only for the profiles shipped inside the app; the fields that select reviewed code (`session`, `driver`,
 * `commands`) are refused in any other.
 */
object RecorderProfiles {
    const val SCHEMA = 1

    fun parse(
        text: String,
        bundled: Boolean = false,
    ): ProfileResult =
        try {
            ProfileResult.Valid(read(root(text), bundled))
        } catch (refusal: ProfileRefusal) {
            ProfileResult.Refused(refusal.sentence)
        }

    /** The sentence for a profile whose id another recorder already uses. */
    fun taken(id: String) = "Profile refused: the id `$id` is already used by another recorder."

    private fun root(text: String): JsonObject {
        val element = runCatching { Json.parseToJsonElement(text) }.getOrNull()
        return element as? JsonObject ?: throw ProfileRefusal(NOT_JSON)
    }

    private fun read(
        json: JsonObject,
        bundled: Boolean,
    ): RecorderProfile {
        val root = Fields(json)
        root.schema()
        if (!bundled) root.refuseBundledOnly()
        val id = root.string("id") { ID.matches(it) }
        val name = root.string("name")
        val source = root.string("source")
        val sourceDate = root.string("sourceDate") { validDate(it) }
        val verified = root.boolean("verifiedOnHardware")
        val discovery = root.obj("discovery")
        val serviceUuid = discovery.uuid("serviceUuid")
        val namePattern = discovery.optionalString("namePattern")
        discovery.finish()
        val audio = readAudio(root.obj("audio"))
        val battery = root.optionalObj("battery")?.let { onlyCharacteristic(it) }
        val button = root.optionalObj("button")?.let { readButton(it) }
        root.choice("storage", mapOf("none" to Unit))
        val session = root.choice("session", mapOf("plaud" to "plaud"))
        val driver = root.choice("driver", mapOf("omi" to "omi"))
        val commands = root.optionalObj("commands")?.let { onlyCharacteristic(it) }
        root.finish()
        return RecorderProfile(
            id = id,
            name = name,
            source = source,
            sourceDate = sourceDate,
            verifiedOnHardware = verified,
            serviceUuid = serviceUuid,
            namePattern = namePattern,
            audioCharacteristic = audio.characteristic,
            codec = audio.codec,
            codecCharacteristic = audio.codecCharacteristic,
            frames = audio.frames,
            join = audio.join,
            battery = battery,
            button = button,
            session = session,
            driver = driver,
            commands = commands,
        )
    }

    private class Audio(
        val characteristic: UUID,
        val codec: Int,
        val codecCharacteristic: UUID?,
        val frames: FrameRule,
        val join: JoinRule,
    )

    private fun readAudio(audio: Fields): Audio {
        val characteristic = audio.uuid("characteristic")
        val codec = audio.obj("codec")
        val codecId = codec.int("id", CODEC_IDS)
        val codecCharacteristic = codec.optionalUuid("characteristic")
        codec.finish()
        val frames = readFrames(audio.obj("frames"))
        val join = audio.choice("join", JOINS) ?: JoinRule.None
        audio.finish()
        return Audio(characteristic, codecId, codecCharacteristic, frames, join)
    }

    private fun readFrames(frames: Fields): FrameRule {
        val rule =
            when (frames.choice("kind", KINDS) ?: frames.missingField("kind")) {
                "fragmented" ->
                    FrameRule.Fragmented(
                        HeaderLayout(
                            counterBytes = frames.int("counterBytes", COUNTER_BYTES),
                            fragmentBytes = frames.int("fragmentBytes", FRAGMENT_BYTES),
                            endian = frames.choice("endian", ENDIANS) ?: Endian.Little,
                        ),
                    )

                else ->
                    FrameRule.Fixed(
                        length = frames.int("length", 1..Int.MAX_VALUE),
                        skipBytes = frames.optionalInt("skipBytes", 0..Int.MAX_VALUE) ?: 0,
                        carry = frames.optionalBoolean("carry") ?: false,
                    )
            }
        frames.finish()
        return rule
    }

    /** An object whose only field is `characteristic`. */
    private fun onlyCharacteristic(fields: Fields): UUID {
        val characteristic = fields.uuid("characteristic")
        fields.finish()
        return characteristic
    }

    private fun readButton(button: Fields): ButtonProfile {
        val profile =
            ButtonProfile(
                characteristic = button.uuid("characteristic"),
                codeBytes = button.int("codeBytes", CODE_BYTES),
                events = button.events("events"),
            )
        button.finish()
        return profile
    }

    private fun validDate(text: String): Boolean {
        val parts = DATE.matchEntire(text)?.groupValues ?: return false
        return parts[2].toInt() in 1..12 && parts[3].toInt() in 1..31
    }

    private val ID = Regex("[a-z0-9]+(-[a-z0-9]+)*")
    private val DATE = Regex("(\\d{4})-(\\d{2})-(\\d{2})")
    private val UUID_TEXT = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    private val CODEC_IDS = 0..255
    private val COUNTER_BYTES = 0..4
    private val FRAGMENT_BYTES = 1..2
    private val CODE_BYTES = 1..4
    private val BUNDLED_ONLY = listOf("session", "driver", "commands")
    private val KINDS = mapOf("fragmented" to "fragmented", "fixed" to "fixed")
    private val ENDIANS = mapOf("little" to Endian.Little, "big" to Endian.Big)
    private val JOINS = mapOf("none" to JoinRule.None, "pair-10ms" to JoinRule.PairTenMs)
    private val BUTTON_EVENTS =
        mapOf(
            "single-tap" to ButtonEvent.SingleTap,
            "double-tap" to ButtonEvent.DoubleTap,
            "release" to ButtonEvent.Release,
        )
    private const val NOT_JSON = "Profile refused: the file is not valid JSON."

    private class ProfileRefusal(
        val sentence: String,
    ) : RuntimeException(sentence)

    private fun missing(field: String) = ProfileRefusal("Profile refused: `$field` is missing.")

    private fun invalid(field: String) = ProfileRefusal("Profile refused: `$field` is not valid.")

    /** One JSON object being read: it knows its path, and [finish] refuses any key nobody asked for. */
    private class Fields(
        private val json: JsonObject,
        private val path: String = "",
    ) {
        private val asked = mutableSetOf<String>()

        private fun name(key: String) = if (path.isEmpty()) key else "$path.$key"

        private fun take(key: String): JsonElement? {
            asked += key
            return json[key]
        }

        private fun <T> T?.orInvalid(key: String): T = this ?: throw invalid(name(key))

        fun missingField(key: String): Nothing = throw missing(name(key))

        fun schema() {
            val version = take("schema") ?: missingField("schema")
            val number = (version as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull.orInvalid("schema")
            if (number != SCHEMA) throw ProfileRefusal("Profile refused: schema version $number is not supported.")
        }

        fun refuseBundledOnly() {
            BUNDLED_ONLY.firstOrNull { it in json }?.let {
                throw ProfileRefusal("Profile refused: `$it` is only allowed in a profile bundled with the app.")
            }
        }

        fun optionalString(
            key: String,
            valid: (String) -> Boolean = { true },
        ): String? {
            val element = take(key) ?: return null
            val text = (element as? JsonPrimitive)?.takeIf { it.isString }?.content
            return text?.takeIf { it.isNotBlank() && valid(it) }.orInvalid(key)
        }

        fun string(
            key: String,
            valid: (String) -> Boolean = { true },
        ): String = optionalString(key, valid) ?: missingField(key)

        fun optionalInt(
            key: String,
            range: IntRange,
        ): Int? {
            val element = take(key) ?: return null
            val number = (element as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
            return number?.takeIf { it in range }.orInvalid(key)
        }

        fun int(
            key: String,
            range: IntRange,
        ): Int = optionalInt(key, range) ?: missingField(key)

        fun optionalBoolean(key: String): Boolean? {
            val element = take(key) ?: return null
            return (element as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull.orInvalid(key)
        }

        fun boolean(key: String): Boolean = optionalBoolean(key) ?: missingField(key)

        fun optionalUuid(key: String): UUID? = optionalString(key) { UUID_TEXT.matches(it) }?.let(UUID::fromString)

        fun uuid(key: String): UUID = optionalUuid(key) ?: missingField(key)

        fun optionalObj(key: String): Fields? {
            val element = take(key) ?: return null
            return Fields(element as? JsonObject ?: throw invalid(name(key)), name(key))
        }

        fun obj(key: String): Fields = optionalObj(key) ?: missingField(key)

        /** The value is one of [options]' keys; null when the field is absent. */
        fun <T> choice(
            key: String,
            options: Map<String, T>,
        ): T? {
            val chosen = optionalString(key) ?: return null
            return options[chosen].orInvalid(key)
        }

        fun events(key: String): Map<Int, ButtonEvent> {
            val element = take(key) ?: missingField(key)
            val entries = (element as? JsonObject).orInvalid(key)
            val events =
                entries.entries.associate { (code, value) ->
                    val named = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                    code.toIntOrNull()?.takeIf { it >= 0 }.orInvalid(key) to BUTTON_EVENTS[named].orInvalid(key)
                }
            return events.takeIf { it.isNotEmpty() }.orInvalid(key)
        }

        fun finish() {
            json.keys.firstOrNull { it !in asked }?.let {
                throw ProfileRefusal("Profile refused: `${name(it)}` is not a field of schema $SCHEMA.")
            }
        }
    }
}
