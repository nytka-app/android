package io.github.nytka_app.core.transcribe

import kotlin.math.sqrt

/**
 * Finds the stretches of speech in a run of 20 ms PCM buffers from the phone's own microphone, before any of them
 * is handed to [OnDeviceTranscriber] or leaves the phone (nytka-app/android#165: "This phone" recorder,
 * `docs/specs/phone-recorder.md`). The sibling of [SpeechSegments] for raw samples instead of already-encoded Opus
 * frames: same shape (a hang time, padding on both sides, a floor below which a span is a click not speech, a cap
 * on how long one span can run), amplitude instead of packet size, and no gap handling, since buffers read from one
 * `AudioRecord` session have no sequence numbers to gap.
 */
object PhoneRecorderVoiceActivity {
    /** A buffer whose RMS amplitude is at least this loud carries sound worth recognising. 16-bit PCM, -1 to 1. */
    const val SPEECH_RMS = 0.02

    /** This much silence ends a span: 0.8 s at one 20 ms buffer per frame. */
    const val HANG_FRAMES = 40

    /** Kept on each side of the speech, so the first and last syllables are whole: 0.2 s. */
    const val PAD_FRAMES = 10

    /** Less speech than this is a cough or a door: 0.3 s. */
    const val MIN_SPEECH_FRAMES = 15

    /** The longest span handed to the recogniser: 30 s, which keeps its memory flat. */
    const val MAX_FRAMES = 1500

    /** Index ranges into [frames], in order. */
    fun find(frames: List<FloatArray>): List<IntRange> {
        val spans = mutableListOf<IntRange>()
        var start = -1
        var lastSpeech = -1
        var speech = 0

        fun close() {
            if (start >= 0 && speech >= MIN_SPEECH_FRAMES) {
                val from = pad(frames, start, -1)
                val to = pad(frames, lastSpeech, 1)
                spans += split(from..to)
            }
            start = -1
            speech = 0
        }
        for (i in frames.indices) {
            if (rms(frames[i]) >= SPEECH_RMS) {
                if (start < 0) start = i
                lastSpeech = i
                speech++
            } else if (start >= 0 && i - lastSpeech >= HANG_FRAMES) {
                close()
            }
        }
        close()
        return spans
    }

    private fun rms(buffer: FloatArray): Double {
        if (buffer.isEmpty()) return 0.0
        var sumSquares = 0.0
        for (sample in buffer) sumSquares += sample.toDouble() * sample.toDouble()
        return sqrt(sumSquares / buffer.size)
    }

    /** Cuts a range longer than [MAX_FRAMES] at evenly sized pieces (no byte-size signal to cut on, unlike Opus). */
    private fun split(range: IntRange): List<IntRange> {
        val pieces = mutableListOf<IntRange>()
        var from = range.first
        while (range.last - from + 1 > MAX_FRAMES) {
            val to = from + MAX_FRAMES - 1
            pieces += from..to
            from = to + 1
        }
        pieces += from..range.last
        return pieces
    }

    /** Up to [PAD_FRAMES] steps from [index] in [direction], never past the ends of [frames]. */
    private fun pad(
        frames: List<FloatArray>,
        index: Int,
        direction: Int,
    ): Int {
        var i = index
        repeat(PAD_FRAMES) {
            val next = i + direction
            if (next !in frames.indices) return i
            i = next
        }
        return i
    }
}
