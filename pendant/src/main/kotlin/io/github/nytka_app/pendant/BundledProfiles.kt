package io.github.nytka_app.pendant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * The profiles shipped inside the app (the JSON files in `recorders/` in this module's resources, listed in
 * `recorders/index.json`). Only these may name a `session`, a `driver` or a `commands` characteristic: the app's own
 * reviewed code is what those names select.
 */
object BundledProfiles {
    private const val INDEX = "recorders/index.json"

    /** The profiles that parse, and the sentence of each file that did not (a packaging error the tests catch). */
    class Loaded(
        val profiles: List<RecorderProfile>,
        val refused: Map<String, String>,
    )

    fun load(): Loaded = load(::resource)

    private fun resource(path: String): String? =
        BundledProfiles::class.java.classLoader
            ?.getResourceAsStream(path)
            ?.use { it.readBytes().decodeToString() }

    internal fun load(read: (String) -> String?): Loaded {
        val names = names(read(INDEX))
        val profiles = ArrayList<RecorderProfile>()
        val refused = LinkedHashMap<String, String>()
        for (name in names) {
            val text = read("recorders/$name")
            if (text == null) {
                refused[name] = "Profile refused: the file is missing from the app."
                continue
            }
            when (val result = RecorderProfiles.parse(text, bundled = true)) {
                is ProfileResult.Valid -> profiles += result.profile
                is ProfileResult.Refused -> refused[name] = result.sentence
            }
        }
        return Loaded(profiles, refused)
    }

    private fun names(index: String?): List<String> {
        val parsed = index?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
        val array = parsed as? JsonArray ?: return emptyList()
        return array.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
    }
}
