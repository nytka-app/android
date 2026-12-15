package io.github.nytka_app.pendant

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/** Where a [PlaudSession] writes: one characteristic of the recorder. False when the write did not go out. */
interface PlaudLink {
    suspend fun write(command: ByteArray): Boolean
}

/**
 * The few commands a Plaud NotePin needs before it streams live audio to the phone, as `plaud.dart` (BasedHardware/omi
 * at af9dab9a, 2026-12-14) sends them. This is reviewed code, not profile data: the commands are a conversation, and an
 * imported profile can never reach it (`session` is a bundled-only field).
 *
 * Only the commands in [ALLOWED] can be sent, and none of them erases audio: 9 reads the battery, 20 and 23 start and
 * stop the recording this phone asked for, 28 and 30 start and stop the live stream. [send] refuses any other number
 * before a byte is written, so a later edit cannot add an erase without failing [PlaudDriverTest].
 */
class PlaudSession(
    private val link: PlaudLink,
    private val log: (String) -> Unit = {},
) {
    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<ByteArray>>()

    @Volatile
    private var sessionId: Long? = null

    /** True once [start] got the recorder streaming. */
    val running: Boolean get() = sessionId != null

    /** Runs the setup the recorder needs, up to three times, backing off 0 s, 1 s, 2 s. False if every try failed. */
    suspend fun start(): Boolean {
        repeat(ATTEMPTS) { attempt ->
            if (attempt > 0) delay(attempt * MS_PER_S)
            if (attemptOnce()) return true
            log("plaud: setup attempt ${attempt + 1} of $ATTEMPTS failed")
        }
        return false
    }

    private suspend fun attemptOnce(): Boolean {
        send(CMD_STOP_RECORD, u32(0) + u32(0)) // ends whatever was running; the recording on the device is kept
        delay(AFTER_STOP_MS)
        val reply = send(CMD_START_RECORD, u32(1) + u32(0) + u32(0))
        if (reply == null || reply.size < MIN_RECORD_REPLY) return false
        val id = readU32(reply, 0)
        val startedAt = readU32(reply, SESSION_ID_BYTES)
        delay(AFTER_START_MS)
        if (send(CMD_SYNC_START, u64(id) + u64(startedAt) + u64(SYNC_TO)) == null) return false
        sessionId = id
        return true
    }

    /** Asks the recorder to stop the stream and its recording; never throws, the link may already be gone. */
    suspend fun stop() {
        val id = sessionId ?: return
        sessionId = null
        link.write(frame(CMD_SYNC_STOP, byteArrayOf(1)))
        send(CMD_STOP_RECORD, u32(id) + u32(0))
    }

    /** Percent, or null when the recorder did not answer. */
    suspend fun battery(): Int? {
        val reply = send(CMD_BATTERY, ByteArray(0)) ?: return null
        return if (reply.size >= 2) reply[1].toInt() and BYTE else null
    }

    /**
     * One notification from the recorder: audio is returned as the encoded chunk it carries (null for an end marker
     * or a short packet), anything else answers a pending command and returns null.
     */
    fun onNotification(value: ByteArray): ByteArray? {
        if (value.isEmpty()) return null
        if (value[0] == AUDIO_KIND) return audioChunk(value.copyOfRange(1, value.size))
        if (value.size < MIN_REPLY) return null
        val command = (value[1].toInt() and BYTE) or ((value[2].toInt() and BYTE) shl BITS)
        waiting.remove(command)?.complete(value.copyOfRange(MIN_REPLY, value.size))
        return null
    }

    private fun audioChunk(payload: ByteArray): ByteArray? {
        if (payload.size < AUDIO_HEADER) return null
        if (readU32(payload, POSITION_AT) == END_MARKER) return null
        val length = payload[LENGTH_AT].toInt() and BYTE
        if (AUDIO_HEADER + length > payload.size) return null
        return payload.copyOfRange(AUDIO_HEADER, AUDIO_HEADER + length)
    }

    /** Writes [command] and waits for its answer; null on a failed write or after ten seconds of silence. */
    private suspend fun send(
        command: Int,
        payload: ByteArray,
    ): ByteArray? {
        require(command in ALLOWED) { "command $command is not one this driver may send" }
        val answer = CompletableDeferred<ByteArray>()
        waiting[command] = answer
        if (!link.write(frame(command, payload))) {
            waiting.remove(command)
            return null
        }
        val reply = withTimeoutOrNull(REPLY_TIMEOUT_MS) { answer.await() }
        waiting.remove(command)
        return reply
    }

    private fun frame(
        command: Int,
        payload: ByteArray,
    ): ByteArray {
        require(command in ALLOWED) { "command $command is not one this driver may send" }
        return byteArrayOf(1, (command and BYTE).toByte(), ((command shr BITS) and BYTE).toByte()) + payload
    }

    companion object {
        const val CMD_BATTERY = 9
        const val CMD_START_RECORD = 20
        const val CMD_STOP_RECORD = 23
        const val CMD_SYNC_START = 28
        const val CMD_SYNC_STOP = 30

        /** The only commands that can leave the phone. None erases audio. */
        val ALLOWED = setOf(CMD_BATTERY, CMD_START_RECORD, CMD_STOP_RECORD, CMD_SYNC_START, CMD_SYNC_STOP)

        private const val ATTEMPTS = 3
        private const val MS_PER_S = 1_000L
        private const val AFTER_STOP_MS = 500L
        private const val AFTER_START_MS = 1_000L
        private const val REPLY_TIMEOUT_MS = 10_000L
        private const val AUDIO_KIND: Byte = 2
        private const val MIN_REPLY = 3
        private const val MIN_RECORD_REPLY = 10
        private const val SESSION_ID_BYTES = 4
        private const val AUDIO_HEADER = 9
        private const val POSITION_AT = 4
        private const val LENGTH_AT = 8
        private const val END_MARKER = 0xFFFFFFFFL
        private const val SYNC_TO = 0x7FFFFFFFL
        private const val BYTE = 0xFF
        private const val BITS = 8

        private fun u32(value: Long) = ByteArray(4) { (value shr (BITS * it)).toByte() }

        private fun u64(value: Long) = ByteArray(8) { (value shr (BITS * it)).toByte() }

        private fun readU32(
            bytes: ByteArray,
            at: Int,
        ): Long = (0 until 4).fold(0L) { sum, i -> sum or ((bytes[at + i].toLong() and BYTE.toLong()) shl (BITS * i)) }
    }
}
