package io.github.nytka_app.pendant

/**
 * A Plaud NotePin as bytes: it answers the commands [PlaudSession] writes the way `plaud.dart` (BasedHardware/omi at
 * af9dab9a) reads them, and sends audio notifications in that file's layout. No real NotePin has been in reach, so
 * this is the only Plaud Nytka has been tested against. Wire it with [listener] = the session's `onNotification` and
 * give it to the session as its [PlaudLink]. Replies arrive inside [write], so a test needs no clock for them.
 */
class FakePlaud(
    private val sessionId: Long = SESSION,
    private val startTime: Long = START,
    var batteryPercent: Int = BATTERY,
) : PlaudLink {
    var listener: ((ByteArray) -> Unit)? = null

    /** Every command written, in order, as bytes: `1`, the command number (two bytes), then its payload. */
    val commands = mutableListOf<ByteArray>()

    /** The command numbers written, in order. */
    val numbers: List<Int> get() = commands.map { number(it) }

    /** Writes fail, like a link that dropped under the app. */
    var failWrites = false

    /** Commands in this set get no answer. */
    val silentOn = mutableSetOf<Int>()

    /** Number of times the start-record command answered. */
    var startsAnswered = 0
        private set

    override suspend fun write(command: ByteArray): Boolean {
        if (failWrites) return false
        commands += command
        val id = number(command)
        if (id in silentOn) return true
        when (id) {
            PlaudSession.CMD_START_RECORD -> {
                startsAnswered++
                reply(id, u32(sessionId) + u32(startTime) + byteArrayOf(0, 0))
            }

            PlaudSession.CMD_BATTERY -> reply(id, byteArrayOf(0, batteryPercent.toByte()))
            PlaudSession.CMD_STOP_RECORD, PlaudSession.CMD_SYNC_START -> reply(id, ByteArray(0))
        }
        return true
    }

    /** Audio the recorder streams: [chunk] is the encoded bytes, [position] its place in the recording. */
    fun audio(
        chunk: ByteArray,
        position: Long = 0,
    ) {
        val header = byteArrayOf(AUDIO) + ByteArray(HEADER_GAP) + u32(position) + byteArrayOf(chunk.size.toByte())
        listener?.invoke(header + chunk)
    }

    /** The marker the recorder sends when it has no more to stream. */
    fun endOfStream() = audio(ByteArray(0), END_MARKER)

    private fun reply(
        command: Int,
        payload: ByteArray,
    ) = listener?.invoke(byteArrayOf(1, command.toByte(), (command shr BITS).toByte()) + payload)

    private fun number(value: ByteArray) = (value[1].toInt() and BYTE) or ((value[2].toInt() and BYTE) shl BITS)

    private fun u32(value: Long) = ByteArray(WORD) { (value shr (BITS * it)).toByte() }

    private companion object {
        const val SESSION = 7L
        const val START = 1_000L
        const val BATTERY = 80
        const val AUDIO: Byte = 2
        const val HEADER_GAP = 4
        const val WORD = 4
        const val BITS = 8
        const val BYTE = 0xFF
        const val END_MARKER = 0xFFFFFFFFL
    }
}
