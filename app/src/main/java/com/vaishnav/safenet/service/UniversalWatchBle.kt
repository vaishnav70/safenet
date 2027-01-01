package com.vaishnav.safenet.service

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.vaishnav.safenet.domain.UniversalWatchLogic
import java.util.UUID

data class WatchDevice(val name: String, val address: String, val rssi: Int)

/**
 * 3.1.0 Universal Watch BLE client. Scans ALL nearby BLE devices (so a
 * Noise/any watch shows even if it does not advertise heart rate),
 * connects on tap, discovers services and subscribes to the standard
 * Heart Rate Measurement characteristic if present. If the watch is
 * closed (no 0x180D), reports that honestly — Health Connect /
 * notification tiers remain. All callbacks delivered on main thread.
 * Caller must hold BLUETOOTH_SCAN/CONNECT (API 31+) permissions.
 */
class UniversalWatchBle(
    context: Context,
    private val onStatus: (String) -> Unit,
    private val onDevices: (List<WatchDevice>) -> Unit,
    private val onBpm: (Int) -> Unit
) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val found = LinkedHashMap<String, WatchDevice>()
    private var gatt: BluetoothGatt? = null
    private var scanning = false

    private fun adapter() = runCatching {
        (appContext.getSystemService(Context.BLUETOOTH_SERVICE)
            as BluetoothManager).adapter
    }.getOrNull()

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val dev = result.device ?: return
            val name = runCatching { dev.name }.getOrNull()
                ?: result.scanRecord?.deviceName ?: return
            found[dev.address] = WatchDevice(name, dev.address, result.rssi)
            val sorted = found.values.sortedByDescending { it.rssi }
            main.post { onDevices(sorted) }
        }
        override fun onScanFailed(errorCode: Int) {
            scanning = false
            main.post { onStatus("BLE scan failed (code $errorCode). " +
                "Check Bluetooth + Nearby devices permission.") }
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        val ad = adapter()
        if (ad == null || !ad.isEnabled) {
            onStatus("Bluetooth is OFF — turn it on, then scan again."); return
        }
        val scanner = ad.bluetoothLeScanner
        if (scanner == null) { onStatus("BLE scanner unavailable."); return }
        found.clear(); onDevices(emptyList())
        runCatching {
            scanner.startScan(null,
                ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                scanCallback)
            scanning = true
            onStatus("Scanning for watches/bands (15s)… keep watch nearby, " +
                "heart-rate screen open on the watch if it has one.")
            main.postDelayed({ stopScan("Scan done. Tap your watch to connect.") },
                15_000)
        }.onFailure { onStatus("Scan could not start: ${it.message}") }
    }

    @SuppressLint("MissingPermission")
    fun stopScan(message: String? = null) {
        if (scanning) runCatching {
            adapter()?.bluetoothLeScanner?.stopScan(scanCallback) }
        scanning = false
        if (message != null) onStatus(message)
    }

    @SuppressLint("MissingPermission")
    fun connect(address: String, name: String) {
        stopScan()
        val ad = adapter() ?: run { onStatus("Bluetooth unavailable."); return }
        val device: BluetoothDevice = runCatching {
            ad.getRemoteDevice(address) }.getOrElse {
            onStatus("Invalid device address."); return }
        disconnect()
        onStatus("Connecting to $name…")
        gatt = runCatching {
            if (Build.VERSION.SDK_INT >= 23)
                device.connectGatt(appContext, false, gattCallback,
                    BluetoothDevice.TRANSPORT_LE)
            else device.connectGatt(appContext, false, gattCallback)
        }.getOrNull()
        if (gatt == null) onStatus("Connect failed — try again near the watch.")
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int,
                                             newState: Int) {
            main.post {
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        onStatus("Connected ✓ Discovering heart-rate service…")
                        runCatching { g.discoverServices() }
                    }
                    BluetoothProfile.STATE_DISCONNECTED ->
                        onStatus("Watch disconnected. BPM graph keeps last " +
                            "readings; reconnect to resume live heart rate.")
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val svc = g.getService(UUID.fromString(
                UniversalWatchLogic.HR_SERVICE_UUID))
            val chr = svc?.getCharacteristic(UUID.fromString(
                UniversalWatchLogic.HR_MEASUREMENT_UUID))
            main.post {
                if (chr == null) {
                    onStatus("This watch does not expose standard Bluetooth " +
                        "heart rate (closed device). Use Health Connect " +
                        "fallback + notification test below — that is the " +
                        "honest route for this model.")
                    return@post
                }
                val ok = runCatching { g.setCharacteristicNotification(chr, true) }
                    .getOrDefault(false)
                val cccd = chr.getDescriptor(UUID.fromString(
                    UniversalWatchLogic.CCCD_UUID))
                if (cccd != null) runCatching {
                    if (Build.VERSION.SDK_INT >= 33) {
                        g.writeDescriptor(cccd,
                            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    } else {
                        @Suppress("DEPRECATION")
                        cccd.value =
                            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        @Suppress("DEPRECATION") g.writeDescriptor(cccd)
                    }
                }
                onStatus(if (ok) "Live heart rate subscribed ✓ Keep the " +
                    "watch worn; BPM updates below and feeds Iris Monitor."
                    else "Heart-rate subscribe failed — reconnect and retry.")
            }
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt, characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) { handleValue(characteristic, value) }

        @Deprecated("pre-API33 callback")
        override fun onCharacteristicChanged(
            g: BluetoothGatt, characteristic: BluetoothGattCharacteristic
        ) {
            @Suppress("DEPRECATION")
            handleValue(characteristic, characteristic.value ?: return)
        }

        private fun handleValue(chr: BluetoothGattCharacteristic,
                                value: ByteArray) {
            if (chr.uuid.toString() != UniversalWatchLogic.HR_MEASUREMENT_UUID)
                return
            val bpm = UniversalWatchLogic.parseHeartRateMeasurement(value)
                ?: return
            main.post { onBpm(bpm) }
        }
    }
}
