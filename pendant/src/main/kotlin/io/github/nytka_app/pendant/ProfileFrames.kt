package io.github.nytka_app.pendant

/**
 * The frame side of the generic driver: audio notifications in, 20 ms Opus frames out, as a [RecorderProfile]'s
 * [FrameRule] and [JoinRule] say. No Bluetooth in here, so a profile is tested with plain bytes. Not thread-safe; the
 * Bluetooth callback thread owns it.
 */
class ProfileFrames(
    private val rule: FrameRule,
    private val join: JoinRule,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val assembler = (rule as? FrameRule.Fragmented)?.let { FrameAssembler(it.header, now) }
    private val joiner = OpusJoiner()
    private var carried = ByteArray(0)
    private var fixedNotifications = 0L
    private var fixedDropped = 0L

    val notifications: Long get() = assembler?.notifications ?: fixedNotifications

    /** Notifications the counter shows never arrived; a rule without a counter cannot tell, so it stays 0. */
    val lostNotifications: Long get() = assembler?.lostNotifications ?: 0L

    /** Frames cut short by a loss, bytes that made no whole frame, and 10 ms packets that found no partner. */
    val droppedFrames: Long get() = (assembler?.droppedFrames ?: fixedDropped) + joiner.dropped

    /** The frames this notification completes; none when it only adds to one. */
    fun accept(notification: ByteArray): List<AudioFrame> {
        val cut =
            when (rule) {
                is FrameRule.Fragmented -> listOfNotNull(assembler?.accept(notification))
                is FrameRule.Fixed -> cutFixed(rule, notification)
            }
        return if (join == JoinRule.PairTenMs) cut.flatMap { pair(it) } else cut
    }

    /** Forgets a half-built frame and a waiting 10 ms packet: audio was switched, or the link came back. */
    fun reset() {
        assembler?.reset()
        carried = ByteArray(0)
        joiner.flush()
    }

    private fun pair(frame: AudioFrame): List<AudioFrame> {
        val out = ArrayList<ByteArray>(1)
        joiner.add(frame.payload, out)
        return out.map { AudioFrame(it, frame.capturedAtMs) }
    }

    private fun cutFixed(
        rule: FrameRule.Fixed,
        notification: ByteArray,
    ): List<AudioFrame> {
        if (notification.size <= rule.skipBytes) return emptyList()
        fixedNotifications++
        val arrivedAtMs = now()
        val body = notification.copyOfRange(rule.skipBytes, notification.size)
        val data = if (rule.carry) carried + body else body
        val whole = data.size / rule.length
        val rest = data.size - whole * rule.length
        carried = if (rule.carry) data.copyOfRange(data.size - rest, data.size) else ByteArray(0)
        if (!rule.carry && rest > 0) fixedDropped++
        return List(whole) { AudioFrame(data.copyOfRange(it * rule.length, (it + 1) * rule.length), arrivedAtMs) }
    }

    companion object {
        fun of(
            profile: RecorderProfile,
            now: () -> Long = System::currentTimeMillis,
        ) = ProfileFrames(profile.frames, profile.join, now)
    }
}
