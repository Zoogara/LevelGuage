package com.example.levelgauge.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

enum class Link { IDLE, SCANNING, CONNECTING, PAIRING, CONNECTED }

data class GaugeState(
    val link: Link = Link.IDLE,
    val angles: Angles? = null,
    val config: GaugeConfig? = null,
    /** Human-readable problem or hint, null when all is well. */
    val message: String? = null,
)

/**
 * Finds the LevelGuage device by service UUID, connects, subscribes to angle
 * notifications and exposes everything as [state]. Reconnects automatically
 * while [start]ed.
 *
 * Threading: all mutable internals are touched on the main thread only. GATT
 * callbacks arrive on a binder thread and immediately hop to [handler].
 * Callers need the Bluetooth runtime permissions before calling [start].
 */
@SuppressLint("MissingPermission")
class GaugeClient(context: Context) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(GaugeState())
    val state: StateFlow<GaugeState> = _state.asStateFlow()

    private var wanted = false
    private val owners = mutableSetOf<String>()
    private val retryScan = Runnable { scan() }
    private var gatt: BluetoothGatt? = null
    private var anglesChar: BluetoothGattCharacteristic? = null
    private var configChar: BluetoothGattCharacteristic? = null
    private var commandChar: BluetoothGattCharacteristic? = null

    // Pairing: the device only talks to a bonded (passkey-authenticated) phone. We bond
    // before discovering services; Android shows the passkey dialog.
    private var awaitingBond = false
    private var failure: String? = null  // reason to show after the link drops
    private var retryDelayMs = RETRY_MS

    private val bondReceiver = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(c: Context, i: Intent) {
            val dev = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
            val now = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
            val before = i.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE)
            handler.post {
                val g = gatt ?: return@post
                if (dev?.address != g.device.address || !awaitingBond) return@post
                when {
                    now == BluetoothDevice.BOND_BONDED -> {
                        awaitingBond = false
                        g.discoverServices()
                    }
                    now == BluetoothDevice.BOND_NONE && before == BluetoothDevice.BOND_BONDING ->
                        failLink("Pairing failed or cancelled. Retrying shortly.")
                }
            }
        }
    }

    init {
        ContextCompat.registerReceiver(
            appContext, bondReceiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED,  // sent by the system Bluetooth service
        )
    }

    /** Drop the link and show [reason] once the disconnect completes; retry after a pause. */
    private fun failLink(reason: String) {
        awaitingBond = false
        failure = reason
        retryDelayMs = LONG_RETRY_MS  // do not spam pairing dialogs
        gatt?.disconnect() ?: run {
            _state.update { GaugeState(link = Link.IDLE, message = reason) }
            if (wanted) retryLater()
        }
    }

    // GATT allows one operation at a time, so everything goes through a queue.
    private val queue = ArrayDeque<() -> Boolean>()
    private var busy = false

    fun hasPermissions(): Boolean = requiredPermissions().all {
        ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Ask for the connection on behalf of [owner] (e.g. "app" for the phone UI, "car" for
     * Android Auto). The link stays up while at least one owner wants it.
     */
    fun start(owner: String) {
        handler.post {
            owners.add(owner)
            if (wanted) return@post
            wanted = true
            scan()
        }
    }

    fun stop(owner: String) {
        handler.post {
            owners.remove(owner)
            if (owners.isNotEmpty() || !wanted) return@post
            wanted = false
            // Only cancel our own retry timer: other queued work, such as a start() from
            // another owner posted right behind this stop(), must still run.
            handler.removeCallbacks(retryScan)
            stopScan()
            teardown()
            _state.value = GaugeState()
        }
    }

    /** Writes new calibration, then re-reads it so the UI shows what the device kept. */
    fun writeConfig(config: GaugeConfig) {
        handler.post {
            val c = configChar ?: return@post
            enqueue { write(c, Protocol.encodeConfig(config)) }
            enqueue { read(c) }
        }
    }

    /** Zero the angles to the current attitude (the device must be level). */
    fun zeroNow() = command(Protocol.CMD_ZERO_NOW)

    fun clearZero() = command(Protocol.CMD_CLEAR_ZERO)

    private fun command(opcode: Byte) {
        handler.post {
            val c = commandChar ?: return@post
            enqueue { write(c, byteArrayOf(opcode)) }
        }
    }

    // ---- scanning and connecting ----------------------------------------

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handler.post {
                if (!wanted || _state.value.link != Link.SCANNING) return@post
                stopScan()
                connect(result.device)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            handler.post {
                _state.update { it.copy(link = Link.IDLE, message = "Scan failed (code $errorCode)") }
                retryLater()
            }
        }
    }

    private fun scan() {
        if (!wanted) return
        if (!hasPermissions()) {
            _state.update { it.copy(link = Link.IDLE, message = "Bluetooth permission needed") }
            return
        }
        val scanner = appContext.getSystemService(BluetoothManager::class.java)
            ?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (scanner == null) {
            _state.update { it.copy(link = Link.IDLE, message = "Bluetooth is off") }
            retryLater()
            return
        }
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(Protocol.SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        _state.update { it.copy(link = Link.SCANNING, message = failure) }
        scanner.startScan(listOf(filter), settings, scanCallback)
    }

    private fun stopScan() {
        appContext.getSystemService(BluetoothManager::class.java)
            ?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner?.stopScan(scanCallback)
    }

    private fun retryLater() {
        handler.removeCallbacks(retryScan)
        handler.postDelayed(retryScan, retryDelayMs)
        retryDelayMs = RETRY_MS
    }

    private fun connect(device: BluetoothDevice) {
        _state.update { it.copy(link = Link.CONNECTING) }
        gatt = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun teardown() {
        awaitingBond = false
        queue.clear()
        busy = false
        anglesChar = null
        configChar = null
        commandChar = null
        gatt?.close()
        gatt = null
    }

    // ---- GATT callbacks (binder thread: hop to main) ---------------------

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                if (g != gatt) { g.close(); return@post }
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    val dev = g.device
                    if (dev.bondState == BluetoothDevice.BOND_BONDED) {
                        g.discoverServices()
                    } else {
                        // Not paired yet: pair first (user types the passkey on the phone).
                        awaitingBond = true
                        _state.update { it.copy(link = Link.PAIRING, message = null) }
                        if (dev.bondState != BluetoothDevice.BOND_BONDING && !dev.createBond()) {
                            failLink("Could not start pairing")
                        }
                    }
                } else {
                    teardown()
                    val reason = failure ?: "Disconnected"
                    failure = null
                    _state.update { GaugeState(link = Link.IDLE, message = reason) }
                    if (wanted) retryLater()
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                if (g != gatt) return@post
                val svc = g.getService(Protocol.SERVICE)
                anglesChar = svc?.getCharacteristic(Protocol.ANGLES)
                configChar = svc?.getCharacteristic(Protocol.CONFIG)
                commandChar = svc?.getCharacteristic(Protocol.COMMAND)
                val a = anglesChar
                val c = configChar
                if (status != BluetoothGatt.GATT_SUCCESS || a == null || c == null || commandChar == null) {
                    _state.update { it.copy(message = "Not a LevelGuage device") }
                    g.disconnect()
                    return@post
                }
                failure = null
                _state.update { it.copy(link = Link.CONNECTED, message = null) }
                enqueue { read(c) }
                enqueue { subscribe(a) }
            }
        }

        // API 33+
        override fun onCharacteristicRead(
            g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray, status: Int,
        ) = handleRead(g, ch.uuid, value, status)

        @Deprecated("Used on API < 33")
        override fun onCharacteristicRead(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION")
            handleRead(g, ch.uuid, ch.value ?: ByteArray(0), status)
        }

        // API 33+
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) =
            handleChanged(g, ch.uuid, value)

        @Deprecated("Used on API < 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            handleChanged(g, ch.uuid, ch.value ?: ByteArray(0))
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            handler.post { if (g == gatt) opDone() }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            handler.post { if (g == gatt) opDone() }
        }
    }

    private fun handleRead(g: BluetoothGatt, uuid: UUID, value: ByteArray, status: Int) {
        handler.post {
            if (g != gatt) return@post
            if (status == GATT_INSUFFICIENT_AUTHENTICATION || status == GATT_INSUFFICIENT_ENCRYPTION) {
                // We think we are bonded but the device does not accept the keys, e.g. it was
                // re-flashed or its bonds were erased.
                failLink("Pairing no longer valid. Forget \"LevelGuage\" in the phone's Bluetooth settings.")
                return@post
            }
            if (status == BluetoothGatt.GATT_SUCCESS && uuid == Protocol.CONFIG) {
                Protocol.parseConfig(value)?.let { cfg -> _state.update { it.copy(config = cfg) } }
            }
            opDone()
        }
    }

    private fun handleChanged(g: BluetoothGatt, uuid: UUID, value: ByteArray) {
        handler.post {
            if (g != gatt || uuid != Protocol.ANGLES) return@post
            Protocol.parseAngles(value)?.let { a -> _state.update { it.copy(angles = a) } }
        }
    }

    // ---- operation queue --------------------------------------------------

    private fun enqueue(op: () -> Boolean) {
        queue.addLast(op)
        pump()
    }

    private fun opDone() {
        busy = false
        pump()
    }

    private fun pump() {
        while (!busy) {
            val op = queue.removeFirstOrNull() ?: return
            busy = true
            // If the call could not even be started no callback will come, so move on.
            if (op()) return
            busy = false
        }
    }

    private fun read(c: BluetoothGattCharacteristic): Boolean = gatt?.readCharacteristic(c) ?: false

    @Suppress("DEPRECATION")
    private fun write(c: BluetoothGattCharacteristic, value: ByteArray): Boolean {
        val g = gatt ?: return false
        return if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            c.value = value
            g.writeCharacteristic(c)
        }
    }

    @Suppress("DEPRECATION")
    private fun subscribe(c: BluetoothGattCharacteristic): Boolean {
        val g = gatt ?: return false
        if (!g.setCharacteristicNotification(c, true)) return false
        val cccd = c.getDescriptor(Protocol.CCCD) ?: return false
        return if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            g.writeDescriptor(cccd)
        }
    }

    companion object {
        private const val RETRY_MS = 3000L
        private const val LONG_RETRY_MS = 15000L
        private const val GATT_INSUFFICIENT_AUTHENTICATION = 5
        private const val GATT_INSUFFICIENT_ENCRYPTION = 15

        fun requiredPermissions(): List<String> =
            if (Build.VERSION.SDK_INT >= 31) {
                listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                listOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }
    }
}
