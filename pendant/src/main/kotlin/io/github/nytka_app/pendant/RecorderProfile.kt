package io.github.nytka_app.pendant

import java.util.UUID

/** Which byte of a multi-byte header field comes first. */
enum class Endian { Little, Big }

/**
 * The header in front of every audio notification of a recorder that cuts a frame into fragments: a counter that
 * rises by one per notification (wrapping at its width) and a fragment index that restarts at 0 for each frame.
 * A [counterBytes] of 0 means the recorder sends no counter.
 */
data class HeaderLayout(
    val counterBytes: Int,
    val fragmentBytes: Int,
    val endian: Endian,
) {
    val size: Int get() = counterBytes + fragmentBytes

    companion object {
        /** Omi: u16 little-endian counter, one fragment byte (firmware `push_to_gatt`). */
        val Omi = HeaderLayout(counterBytes = 2, fragmentBytes = 1, endian = Endian.Little)
    }
}

/** How a recorder's audio notifications become Opus frames. */
sealed interface FrameRule {
    /** A frame is spread over notifications that start with a [header]; fragment 0 completes the frame before it. */
    data class Fragmented(
        val header: HeaderLayout,
    ) : FrameRule

    /**
     * A notification holds whole frames of [length] bytes each, after [skipBytes] of header. With [carry] a frame
     * may continue in the next notification; without it, bytes left over after the last whole frame are dropped.
     */
    data class Fixed(
        val length: Int,
        val skipBytes: Int,
        val carry: Boolean,
    ) : FrameRule
}

/** What is done with the frames after they are cut. */
enum class JoinRule {
    None,

    /** The recorder sends 10 ms Opus packets; every pair becomes one 20 ms packet, which is all the server decodes. */
    PairTenMs,
}

/** The button characteristic of a recorder: a code of [codeBytes] bytes (little-endian) per event in [events]. */
data class ButtonProfile(
    val characteristic: UUID,
    val codeBytes: Int,
    val events: Map<Int, ButtonEvent>,
)

/**
 * A recorder described as data: what to look for when pairing, where its audio arrives and how to reassemble it.
 * A profile read from a file never runs code and never writes anything but the notification switch; [session] and
 * [commands] exist only in profiles bundled with the app, where a reviewed session class uses them.
 */
@Suppress("LongParameterList") // one field per line of the schema
data class RecorderProfile(
    val id: String,
    val name: String,
    /** Where the facts in this profile come from. */
    val source: String,
    /** The day [source] was read, `YYYY-MM-DD`. */
    val sourceDate: String,
    /** True only when someone has recorded from the real hardware with this profile. */
    val verifiedOnHardware: Boolean,
    val serviceUuid: UUID,
    /** A literal, case-insensitive part of the advertised name; for recorders that share another's service. */
    val namePattern: String?,
    val audioCharacteristic: UUID,
    val codec: Int,
    /** The characteristic that says which codec the recorder sends; when present it must read [codec]. */
    val codecCharacteristic: UUID?,
    val frames: FrameRule,
    val join: JoinRule,
    val battery: UUID?,
    val button: ButtonProfile?,
    /** Bundled only: the reviewed session class that runs the recorder's own start-up exchange. */
    val session: String? = null,
    /** Bundled only: the reviewed driver this profile documents. */
    val driver: String? = null,
    /** Bundled only: the characteristic a [session] writes its commands to. */
    val commands: UUID? = null,
) {
    /** A profile promises no storage, haptic, audio switch or settings: nothing of those can be described in it. */
    fun capabilities() =
        Capabilities(
            storage = StorageKind.None,
            buttons =
                button
                    ?.events
                    ?.values
                    ?.toSet()
                    .orEmpty(),
            haptic = false,
            audioSwitch = false,
            settings = SettingsSupport(),
            firmware = null,
            codec = codec.toByte(),
        )

    /** True when [advertised] contains [namePattern] (a literal, never a pattern language); always true without one. */
    fun matchesName(advertised: String?): Boolean =
        namePattern == null || advertised?.contains(namePattern, ignoreCase = true) == true
}

/** The outcome of reading a profile: one that can be used, or the fixed sentence that says why not. */
sealed interface ProfileResult {
    data class Valid(
        val profile: RecorderProfile,
    ) : ProfileResult

    data class Refused(
        val sentence: String,
    ) : ProfileResult
}
