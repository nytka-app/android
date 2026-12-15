package io.github.nytka_app.pendant

import java.util.UUID

/**
 * The kinds of recorder Nytka can pair with. [id] is what settings store; pairing filters the companion
 * chooser on [serviceUuid] (and [namePattern], where a model shares its service with another), so the app never
 * guesses the model from an advertisement.
 *
 * Omi and Limitless are code drivers. Every other model is a [RecorderProfile]: data the generic driver reads. The
 * catalog ([entries]) holds the built-in two, the profiles bundled with the app, and the ones the user imported.
 */
class RecorderModel(
    val id: String,
    val displayName: String,
    val serviceUuid: UUID,
    /** Where the protocol comes from. */
    val source: String,
    val capabilities: Capabilities,
    /** Only an advertisement whose name contains this (ignoring case) is offered; null offers every one. */
    val namePattern: String? = null,
    /** False until someone has run the driver on the real recorder and said so in the profile or the code. */
    val verifiedOnHardware: Boolean = true,
    /** The day [source] was read; null where the source is a commit named in [source] alone. */
    val sourceDate: String? = null,
    /** The definition this model was made from; null for a code driver. */
    val profile: RecorderProfile? = null,
) {
    override fun equals(other: Any?) = other is RecorderModel && other.id == id

    override fun hashCode() = id.hashCode()

    override fun toString() = "RecorderModel($id)"

    companion object {
        /** The service is declared in `transport.c:135-136` and advertised at `:298`. */
        val Omi =
            RecorderModel(
                id = "omi",
                displayName = "Omi",
                serviceUuid = OmiUuids.AUDIO_SERVICE,
                source = "BasedHardware/omi at 2e34261, omi/firmware/omi/src/lib/core/transport.c",
                capabilities = OmiDriver.capabilities,
            )

        /** Untested on real hardware: no Limitless pendant has been in reach. */
        val Limitless =
            RecorderModel(
                id = "limitless",
                displayName = "Limitless",
                serviceUuid = LimitlessUuids.SERVICE,
                source = "BasedHardware/omi at afad3b7, app/android/.../limitless/LimitlessProtocol.kt",
                capabilities = LimitlessDriver.capabilities,
                verifiedOnHardware = false,
            )

        private val builtIn = listOf(Omi, Limitless)

        /** The models made from the bundled profiles; `omi.json` documents the Omi driver and is not a model. */
        private val bundled: List<RecorderModel> by lazy {
            BundledProfiles
                .load()
                .profiles
                .filter { it.driver == null }
                .map(::fromProfile)
        }

        @Volatile
        private var imported: List<RecorderModel> = emptyList()

        /** Every recorder the chooser offers, in the order it lists them. */
        val entries: List<RecorderModel> get() = builtIn + bundled + imported

        /** A missing or unknown id reads as [Omi]: installs from before models paired only an Omi. */
        fun of(id: String?): RecorderModel = entries.firstOrNull { it.id == id } ?: Omi

        fun fromProfile(profile: RecorderProfile) =
            RecorderModel(
                id = profile.id,
                displayName = profile.name,
                serviceUuid = profile.serviceUuid,
                source = profile.source,
                capabilities = profile.capabilities(),
                namePattern = profile.namePattern,
                verifiedOnHardware = profile.verifiedOnHardware,
                sourceDate = profile.sourceDate,
                profile = profile,
            )

        /** The refusal sentence if [profile]'s id is already a recorder's, else null. */
        fun refusalFor(profile: RecorderProfile): String? =
            if (entries.any { it.id == profile.id }) RecorderProfiles.taken(profile.id) else null

        /** Replaces the imported models; call it with every imported profile that is still valid. */
        fun install(profiles: List<RecorderProfile>) {
            val taken = (builtIn + bundled).map { it.id }.toSet()
            imported = profiles.filter { it.id !in taken }.distinctBy { it.id }.map(::fromProfile)
        }
    }
}
