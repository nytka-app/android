package io.github.nytka_app.pendant

import java.io.ByteArrayOutputStream

/** One reassembled Opus frame and the phone's wall-clock time when its last fragment arrived. */
class AudioFrame(
    val payload: ByteArray,
    val capturedAtMs: Long,
)

/**
 * Turns audio notifications back into Opus frames. Each notification starts with a [layout] header: by default
 * (Omi) a u16 little-endian counter that rises by one per notification (65535 wraps to 0) and a fragment
 * index that restarts at 0 for each frame (firmware `push_to_gatt`). Fragment 0 completes the
 * previous frame. A jump in the counter or the fragment index means lost notifications: the
 * partial frame is dropped and assembly waits for the next fragment 0. A layout without a counter only checks
 * the fragment index.
 *
 * Not thread-safe; the Bluetooth callback thread owns it.
 */
class FrameAssembler(
    private val layout: HeaderLayout = HeaderLayout.Omi,
    private val now: () -> Long = System::currentTimeMillis,
) {
    var notifications = 0L
        private set
    var lostNotifications = 0L
        private set
    var droppedFrames = 0L
        private set

    private val partial = ByteArrayOutputStream()
    private var assembling = false
    private var lastFragmentAtMs = 0L
    private var lastCounter = NONE
    private var lastFragment = NO_FRAGMENT
    private val counterMask = (1L shl (BITS_PER_BYTE * layout.counterBytes)) - 1

    fun accept(notification: ByteArray): AudioFrame? {
        if (notification.size < layout.size) return null
        notifications++

        val counter = unsigned(notification, 0, layout.counterBytes)
        val fragment = unsigned(notification, layout.counterBytes, layout.fragmentBytes).toInt()
        val arrivedAtMs = now()

        val counted = layout.counterBytes > 0
        val inStep = !counted || lastCounter == NONE || counter == ((lastCounter + 1) and counterMask)
        if (!inStep) lostNotifications += (counter - lastCounter - 1) and counterMask
        lastCounter = counter

        var completed: AudioFrame? = null
        when {
            fragment == 0 -> {
                if (inStep) completed = take() else drop()
                start(notification, arrivedAtMs)
            }

            inStep && assembling && fragment == lastFragment + 1 -> append(notification, arrivedAtMs)
            else -> drop()
        }
        lastFragment = fragment
        return completed
    }

    fun reset() {
        partial.reset()
        assembling = false
        lastCounter = NONE
        lastFragment = NO_FRAGMENT
    }

    /** [width] bytes of [bytes] from [offset], as an unsigned number in the layout's byte order. */
    private fun unsigned(
        bytes: ByteArray,
        offset: Int,
        width: Int,
    ): Long {
        var value = 0L
        for (i in 0 until width) {
            val at = if (layout.endian == Endian.Little) offset + i else offset + width - 1 - i
            value = value or ((bytes[at].toLong() and BYTE_MASK) shl (BITS_PER_BYTE * i))
        }
        return value
    }

    private fun start(
        notification: ByteArray,
        arrivedAtMs: Long,
    ) {
        partial.reset()
        assembling = true
        append(notification, arrivedAtMs)
    }

    private fun append(
        notification: ByteArray,
        arrivedAtMs: Long,
    ) {
        partial.write(notification, layout.size, notification.size - layout.size)
        lastFragmentAtMs = arrivedAtMs
    }

    private fun take(): AudioFrame? {
        if (!assembling || partial.size() == 0) return null
        val frame = AudioFrame(partial.toByteArray(), lastFragmentAtMs)
        partial.reset()
        assembling = false
        return frame
    }

    private fun drop() {
        if (assembling) droppedFrames++
        partial.reset()
        assembling = false
    }

    private companion object {
        const val NONE = -1L
        const val NO_FRAGMENT = -1
        const val BITS_PER_BYTE = 8
        const val BYTE_MASK = 0xFFL
    }
}
