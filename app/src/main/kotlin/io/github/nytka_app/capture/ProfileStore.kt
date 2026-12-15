package io.github.nytka_app.capture

import android.content.Context
import android.util.Log
import io.github.nytka_app.pendant.PendantLogger
import io.github.nytka_app.pendant.ProfileResult
import io.github.nytka_app.pendant.RecorderModel
import io.github.nytka_app.pendant.RecorderProfile
import io.github.nytka_app.pendant.RecorderProfiles
import java.io.File

/**
 * The recorder profiles the user imported, kept as the files they chose in `files/recorders/`. An imported profile is
 * parsed as untrusted data ([RecorderProfiles.parse] with `bundled = false`): it can describe where audio arrives and
 * how to reassemble it, and nothing more. A file that no longer parses is skipped and logged, never deleted.
 */
class ProfileStore(
    context: Context,
    private val logger: PendantLogger = PendantLogger.Android,
) {
    private val dir = File(context.filesDir, DIR)

    /** Reads every stored profile into the catalog; call once at start. */
    fun load() {
        val valid = ArrayList<RecorderProfile>()
        dir.listFiles { file -> file.extension == "json" }?.sortedBy { it.name }?.forEach { file ->
            when (val result = RecorderProfiles.parse(file.readText())) {
                is ProfileResult.Valid -> valid += result.profile
                is ProfileResult.Refused -> logger.log(Log.WARN, TAG, "${file.name}: ${result.sentence}")
            }
        }
        RecorderModel.install(valid)
    }

    /** Adds the profile in [text] to the catalog and keeps it. Null when it was accepted, else the refusal sentence. */
    fun import(text: String): String? =
        when (val result = RecorderProfiles.parse(text)) {
            is ProfileResult.Refused -> result.sentence
            is ProfileResult.Valid -> accept(result.profile, text)
        }

    private fun accept(
        profile: RecorderProfile,
        text: String,
    ): String? {
        RecorderModel.refusalFor(profile)?.let { return it }
        dir.mkdirs()
        File(dir, "${profile.id}.json").writeText(text)
        load()
        return null
    }

    private companion object {
        const val DIR = "recorders"
        const val TAG = "ProfileStore"
    }
}
