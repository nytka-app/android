package io.github.nytka_app.pendant

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/** The storage of a recorder a profile describes: there is none, so nothing is read and nothing is ever freed. */
internal class NoStorage(
    reason: String,
) : RecorderStorage {
    override val support: StateFlow<StorageSupport> = MutableStateFlow(StorageSupport.Unsupported(reason))
    override val clockSkew: StateFlow<Long?> = MutableStateFlow(null)
    override val lastStatus: StateFlow<Int?> = MutableStateFlow(StorageStatus.UNAVAILABLE)

    override suspend fun status(): StoredRange? = null

    override fun read(
        from: Long,
        count: Int,
    ): Flow<StoredEvent> = emptyFlow()

    override suspend fun advance(through: Long): Int = StorageStatus.UNAVAILABLE
}

/** The settings of a recorder a profile describes: none; a profile cannot name a characteristic to write them to. */
internal class NoSettings : PendantSettings {
    override val support: StateFlow<SettingsSupport> = MutableStateFlow(SettingsSupport())
    override val values: StateFlow<SettingsValues> = MutableStateFlow(SettingsValues())

    override suspend fun setLed(percent: Int): Boolean = false

    override suspend fun setGain(level: Int): Boolean = false
}

/** The button event of a notification: its little-endian code of [ButtonProfile.codeBytes] bytes, found in `events`. */
internal fun ButtonProfile.event(value: ByteArray): ButtonEvent? {
    if (value.size < codeBytes) return null
    val code = (0 until codeBytes).fold(0) { sum, i -> sum or ((value[i].toInt() and BYTE_MASK) shl (BITS * i)) }
    return events[code]
}

private const val BYTE_MASK = 0xFF
private const val BITS = 8
