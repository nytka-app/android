package io.github.nytka_app.pendant

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * The generic driver: one Bluetooth link to any recorder a [RecorderProfile] describes. It reads the profile and does
 * three things with it: subscribes to the characteristics the profile names, turns the audio notifications into
 * 20 ms Opus frames ([ProfileFrames]), and reports the battery and button. The only bytes it ever writes are the
 * notification switch of those characteristics. A profile that names a bundled `session` also gets that session's
 * commands written to the profile's `commands` characteristic ([PlaudSession]); nothing in an imported profile can
 * reach that path.
 *
 * Differences from [OmiPendant], on purpose: no audio switch (a muted recorder keeps streaming and the frames are
 * dropped here), no storage, haptic or settings, and no silence watchdog (Android reports a lost link, and a recorder
 * that streams only while someone talks would look dead to a watchdog). A lost link reconnects after a pause.
 */
@SuppressLint("MissingPermission")
@Suppress("TooManyFunctions") // one Bluetooth link, one setUp: cohesive but wide
class ProfilePendant(
    private val context: Context,
    scope: CoroutineScope,
    private val profile: RecorderProfile,
    private val now: () -> Long = System::currentTimeMillis,
    private val logger: PendantLogger = PendantLogger.Android,
) : Pendant {
    private val scope =
        scope +
            CoroutineExceptionHandler { _, e ->
                logger.log(Log.ERROR, TAG, "uncaught ${e.javaClass.simpleName}, reconnecting")
                recoverLink()
            }
    private val mutableConnection = MutableStateFlow<PendantConnection>(PendantConnection.Disconnected)
    private val mutableBattery = MutableStateFlow<Int?>(null)
    private val mutableStats = MutableStateFlow(LinkStats())
    private val mutableFrames = MutableSharedFlow<AudioFrame>(extraBufferCapacity = 1024)
    private val mutableButtons = MutableSharedFlow<ButtonEvent>(extraBufferCapacity = 8)

    override val model = RecorderModel.fromProfile(profile)
    override val capabilities = profile.capabilities()
    override val connection: StateFlow<PendantConnection> = mutableConnection
    override val battery: StateFlow<Int?> = mutableBattery
    override val stats: StateFlow<LinkStats> = mutableStats
    override val frames: Flow<AudioFrame> = mutableFrames
    override val buttons: Flow<ButtonEvent> = mutableButtons
    override val storage: RecorderStorage =
        NoStorage("${profile.name} keeps nothing Nytka can read while the phone is away.")
    override val settings: PendantSettings = NoSettings()

    private val decoder = ProfileFrames.of(profile, now)
    private val plaud = if (profile.session == PLAUD) PlaudSession(CommandLink(), ::warn) else null
    private val operations = Mutex()
    private val link = Any()
    private val audioIntent = AudioIntent()
    private val busy = BusyClient()
    private val connectTimeout =
        ConnectTimeout(
            scope,
            CONNECT_TIMEOUT_MS,
            isConnecting = { address != null && mutableConnection.value == PendantConnection.Connecting },
            retry = {
                warn("connect timeout after ${CONNECT_TIMEOUT_MS}ms, opening a new client")
                synchronized(link) {
                    close()
                    open()
                }
            },
        )

    @Volatile
    private var pending: PendingOperation? = null

    @Volatile
    private var gatt: BluetoothGatt? = null

    @Volatile
    private var address: String? = null
    private var watchingAdapter = false
    private var emittedFrames = 0L
    private var overflowFrames = 0L
    private var session: Job? = null

    override fun connect(address: String) =
        synchronized(link) {
            close()
            this.address = address
            mutableConnection.value = PendantConnection.Connecting
            watchAdapter(true)
            open()
        }

    override fun disconnect() {
        synchronized(link) {
            info("disconnect requested")
            address = null
            audioIntent.clear()
            connectTimeout.cancel()
            watchAdapter(false)
            mutableConnection.value = PendantConnection.Disconnected
            val running = plaud?.takeIf { it.running }
            if (running == null) {
                close()
            } else {
                // The session ends its stream and its recording while the link is still up; a new connect closes it.
                scope.launch {
                    withTimeoutOrNull(STOP_TIMEOUT_MS) { running.stop() }
                    synchronized(link) { if (address == null) close() }
                }
            }
        }
    }

    /** Records the intent only: the recorder has no audio switch, so frames are dropped here while muted. */
    override suspend fun setAudio(enabled: Boolean) {
        audioIntent.set(enabled)
        synchronized(decoder) { decoder.reset() }
    }

    /** A profile cannot describe a haptic motor, so there is nothing to buzz. */
    override suspend fun buzz(haptic: Haptic) = Unit

    private fun info(message: String) = logger.log(Log.INFO, TAG, message)

    private fun warn(message: String) = logger.log(Log.WARN, TAG, message)

    private fun open() = synchronized(link) { openLocked() }

    private fun openLocked() {
        val target = address ?: return
        val adapter = guarded(null) { context.getSystemService(BluetoothManager::class.java)?.adapter }
        val enabled = guarded(null) { adapter?.isEnabled }
        if (adapter == null || enabled == null) {
            warn("open: Bluetooth stack unreachable, retrying")
            return reopenLater()
        }
        if (!enabled) {
            info("open: Bluetooth is off, waiting for STATE_ON")
            return
        }
        releaseGatt()
        info("open: connectGatt ${redactAddress(target)}")
        gatt =
            guarded(
                null,
            ) { adapter.getRemoteDevice(target).connectGatt(context, true, callback, BluetoothDevice.TRANSPORT_LE) }
        if (gatt == null) reopenLater() else connectTimeout.arm()
    }

    private fun recoverLink() {
        synchronized(link) {
            if (address == null) return
            close()
            mutableConnection.value = PendantConnection.Connecting
        }
        reopenLater()
    }

    private fun reopenLater() {
        scope.launch {
            delay(RECONNECT_DELAY_MS)
            synchronized(link) { if (address != null && gatt == null) open() }
        }
    }

    private val adapterState =
        object : BroadcastReceiver() {
            override fun onReceive(
                receiver: Context,
                intent: Intent,
            ) {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                val action = adapterAction(state)
                if (action == AdapterAction.None) return
                synchronized(link) {
                    if (address == null) return
                    close()
                    mutableConnection.value = PendantConnection.Connecting
                    if (action == AdapterAction.Reopen) openLocked() else connectTimeout.cancel()
                }
            }
        }

    private fun watchAdapter(on: Boolean) {
        if (on == watchingAdapter) return
        watchingAdapter = on
        if (!on) {
            context.unregisterReceiver(adapterState)
            return
        }
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(adapterState, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(adapterState, filter)
        }
    }

    private fun close() {
        session?.cancel()
        pending?.done?.complete(null)
        releaseGatt()
        busy.reset()
        mutableStats.update { it.copy(rssi = null) }
        synchronized(decoder) { decoder.reset() }
    }

    private fun releaseGatt() {
        gatt?.let {
            guarded(Unit) { it.disconnect() }
            guarded(Unit) { it.close() }
        }
        gatt = null
    }

    /** Runs after every connection: MTU, services, codec check, the profile's subscriptions, and a session if any. */
    private suspend fun setUp(current: BluetoothGatt) {
        operation(OperationKind.Mtu) { current.requestMtu(MTU) }
        if (operation(OperationKind.Services) { current.discoverServices() } == null) {
            warn("setUp: service discovery failed")
            return recoverLink()
        }
        if (!codecAccepted(current)) return
        if (!subscribe(current, profile.audioCharacteristic, true)) {
            warn("setUp: audio subscription failed")
            return recoverLink()
        }
        profile.battery?.let {
            subscribe(current, it, true)
            mutableBattery.value = OmiParsing.battery(read(current, it)) ?: mutableBattery.value
        }
        profile.button?.let { subscribe(current, it.characteristic, true) }
        if (plaud != null && !startSession(plaud)) return
        mutableConnection.value = PendantConnection.Connected(PendantInfo(name = deviceName(current)))
        connectTimeout.cancel()
        info("setUp: connected")
        if (plaud != null) pollBattery(plaud)
    }

    /** False (and the connection refused or reconnecting) when the recorder's codec is not the one the profile says. */
    private suspend fun codecAccepted(current: BluetoothGatt): Boolean {
        val characteristic = profile.codecCharacteristic ?: return true
        val raw =
            read(current, characteristic) ?: run {
                warn("setUp: codec read failed")
                recoverLink()
                return false
            }
        val codec = OmiParsing.codec(raw)
        if (codec == profile.codec) return true
        mutableConnection.value =
            PendantConnection.Refused(
                "The recorder sends audio codec ${codec ?: "unknown"}; Nytka needs Opus FS320 (${profile.codec}). " +
                    "Update the recorder's firmware with its own app.",
            )
        return false
    }

    private suspend fun startSession(started: PlaudSession): Boolean {
        if (profile.commands == null || started.start()) return true
        mutableConnection.value =
            PendantConnection.Refused(
                "${profile.name} did not answer its start-up. Hold its button to wake it, then pair again.",
            )
        return false
    }

    /** The recorder has no battery notification: ask on a slow beat while the link is up. */
    private suspend fun pollBattery(polled: PlaudSession) {
        while (true) {
            polled.battery()?.let { mutableBattery.value = it }
            delay(BATTERY_POLL_MS)
        }
    }

    private fun deviceName(current: BluetoothGatt) = guarded(profile.name) { current.device.name ?: profile.name }

    private fun onNotification(
        uuid: UUID,
        value: ByteArray,
    ) {
        when (uuid) {
            profile.audioCharacteristic -> onAudio(value)
            profile.button?.characteristic -> profile.button?.event(value)?.let { mutableButtons.tryEmit(it) }
            profile.battery -> mutableBattery.value = OmiParsing.battery(value)
        }
    }

    private fun onAudio(value: ByteArray) {
        val encoded = if (plaud == null) value else plaud.onNotification(value) ?: return
        if (!audioIntent.wanted) return // no audio switch on the recorder: muted frames are dropped here
        val out = synchronized(decoder) { decoder.accept(encoded) }
        for (frame in out) if (mutableFrames.tryEmit(frame)) emittedFrames++ else overflowFrames++
        mutableStats.update {
            synchronized(decoder) {
                it.copy(
                    notifications = decoder.notifications,
                    lostNotifications = decoder.lostNotifications,
                    droppedFrames = decoder.droppedFrames + overflowFrames,
                    frames = emittedFrames,
                )
            }
        }
    }

    private fun find(
        current: BluetoothGatt,
        uuid: UUID,
    ): BluetoothGattCharacteristic? =
        guarded(null) {
            current.services
                .asSequence()
                .flatMap { it.characteristics.asSequence() }
                .firstOrNull { it.uuid == uuid }
        }

    private suspend fun read(
        current: BluetoothGatt,
        uuid: UUID,
    ): ByteArray? {
        val characteristic = find(current, uuid) ?: return null
        return operation(OperationKind.Read, uuid) { current.readCharacteristic(characteristic) }
    }

    /** The only write to a recorder this driver makes by itself: a characteristic's notification switch. */
    private suspend fun subscribe(
        current: BluetoothGatt,
        uuid: UUID,
        enabled: Boolean,
    ): Boolean {
        val name = uuid.toString().take(UUID_HEAD)
        val characteristic = find(current, uuid)
        val descriptor = characteristic?.getDescriptor(OmiUuids.CCCD)
        if (characteristic == null || descriptor == null) {
            warn("subscribe: no notifiable characteristic $name")
            return false
        }
        val value =
            if (enabled) {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            } else {
                BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            }
        return retrying(
            SUBSCRIBE_ATTEMPTS,
            onFailed = { warn("notification write for $name failed (enabled=$enabled, attempt $it)") },
        ) {
            guarded(false) { current.setCharacteristicNotification(characteristic, enabled) }
            operation(OperationKind.DescriptorWrite, uuid) { write(current, descriptor, value) } != null
        }
    }

    private suspend fun operation(
        kind: OperationKind,
        characteristic: UUID? = null,
        start: () -> Boolean,
    ): ByteArray? =
        operations.withLock {
            val op = PendingOperation(kind, characteristic)
            pending = op
            val started = guarded(false, start)
            val result = if (started) withTimeoutOrNull(OPERATION_TIMEOUT_MS) { op.done.await() } else null
            pending = null
            if (started && !op.done.isCompleted) {
                busy.timedOut(kind)
                warn("$kind timed out after ${OPERATION_TIMEOUT_MS}ms")
            }
            result
        }

    private inline fun <T> guarded(
        fallback: T,
        call: () -> T,
    ): T = gattCall(fallback, { warn("GATT call failed: ${it.javaClass.simpleName}") }, call)

    private fun finish(
        kind: OperationKind,
        characteristic: UUID?,
        value: ByteArray?,
    ) {
        val op = pending
        if (op?.complete(kind, characteristic, value) == true) return
        if (busy.lateCallback(kind)) info("late $kind callback, the client takes requests again")
    }

    // agent-checks: allow suppress-warning -- the pre-Android-13 GATT calls are the only ones below API 33
    @Suppress("DEPRECATION")
    private fun write(
        current: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
    ): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            current.writeCharacteristic(characteristic, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            characteristic.value = value
            current.writeCharacteristic(characteristic)
        }

    // agent-checks: allow suppress-warning -- the pre-Android-13 GATT calls are the only ones below API 33
    @Suppress("DEPRECATION")
    private fun write(
        current: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray,
    ): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            current.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
        } else {
            descriptor.value = value
            current.writeDescriptor(descriptor)
        }

    /** Where a bundled session's commands go: the profile's `commands` characteristic, and nowhere else. */
    private inner class CommandLink : PlaudLink {
        override suspend fun write(command: ByteArray): Boolean {
            val target = profile.commands ?: return false
            val current = gatt ?: return false
            val characteristic = find(current, target) ?: return false
            return operation(OperationKind.Write, target) { write(current, characteristic, command) } != null
        }
    }

    private val callback =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(
                current: BluetoothGatt,
                status: Int,
                newState: Int,
            ) {
                info("onConnectionStateChange status=$status newState=$newState")
                val stale =
                    synchronized(link) {
                        if (current !== gatt) return@synchronized true
                        when (newState) {
                            BluetoothProfile.STATE_CONNECTED -> {
                                busy.reset()
                                connectTimeout.cancel()
                                session?.cancel()
                                session = scope.launch { setUp(current) }
                            }

                            BluetoothProfile.STATE_DISCONNECTED -> {
                                mutableStats.update { it.copy(lastDisconnectStatus = status) }
                                close()
                                if (address != null) {
                                    mutableConnection.value = PendantConnection.Connecting
                                    reopenLater()
                                }
                            }
                        }
                        false
                    }
                if (stale) guarded(Unit) { current.close() }
            }

            override fun onMtuChanged(
                current: BluetoothGatt,
                mtu: Int,
                status: Int,
            ) {
                if (synchronized(link) { current !== gatt }) return
                pending?.complete(OperationKind.Mtu, null, byteArrayOf())
            }

            override fun onServicesDiscovered(
                current: BluetoothGatt,
                status: Int,
            ) = finish(OperationKind.Services, null, if (status == BluetoothGatt.GATT_SUCCESS) byteArrayOf() else null)

            override fun onCharacteristicRead(
                current: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int,
            ) = finish(OperationKind.Read, characteristic.uuid, value.takeIf { status == BluetoothGatt.GATT_SUCCESS })

            @Deprecated("Called before Android 13 only")
            // agent-checks: allow suppress-warning -- the pre-Android-13 GATT calls are the only ones below API 33
            @Suppress("DEPRECATION")
            override fun onCharacteristicRead(
                current: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    val value = characteristic.value.takeIf { status == BluetoothGatt.GATT_SUCCESS }
                    finish(OperationKind.Read, characteristic.uuid, value)
                }
            }

            override fun onCharacteristicWrite(
                current: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) = finish(
                OperationKind.Write,
                characteristic.uuid,
                byteArrayOf().takeIf { status == BluetoothGatt.GATT_SUCCESS },
            )

            override fun onDescriptorWrite(
                current: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) = finish(
                OperationKind.DescriptorWrite,
                descriptor.characteristic.uuid,
                byteArrayOf().takeIf { status == BluetoothGatt.GATT_SUCCESS },
            )

            override fun onCharacteristicChanged(
                current: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) = onNotification(characteristic.uuid, value)

            @Deprecated("Called before Android 13 only")
            // agent-checks: allow suppress-warning -- the pre-Android-13 GATT calls are the only ones below API 33
            @Suppress("DEPRECATION")
            override fun onCharacteristicChanged(
                current: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    characteristic.value?.let { onNotification(characteristic.uuid, it) }
                }
            }
        }

    private companion object {
        const val PLAUD = "plaud"
        const val MTU = 247
        const val UUID_HEAD = 8
        const val SUBSCRIBE_ATTEMPTS = 2
        const val OPERATION_TIMEOUT_MS = 5_000L
        const val RECONNECT_DELAY_MS = 3_000L
        const val CONNECT_TIMEOUT_MS = 30_000L
        const val STOP_TIMEOUT_MS = 2_000L
        const val BATTERY_POLL_MS = 60_000L
        const val TAG = "ProfilePendant"
    }
}
