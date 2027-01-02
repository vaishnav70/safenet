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
import com.vaishnav.safenet.domain.WatchCenterLogic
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
    private val onBpm: (Int) -> Unit,
    private val onBp: (WatchCenterLogic.BloodPressure) -> Unit = {},
    private val onSpo2: (WatchCenterLogic.PulseOx) -> Unit = {},
    private val onLiveServices: (Set<String>) -> Unit = {},
    // 3.3.0 Safety Status: explicit link state + watch battery.
    private val onConnectionChanged: (connected: Boolean,
        userInitiated: Boolean) -> Unit = { _, _ -> },
    private val onWatchBattery: (Int) -> Unit = {}
) {
    companion object {
        const val BATTERY_SERVICE_UUID =
            "0000180f-0000-1000-8000-00805f9b34fb"
        const val BATTERY_LEVEL_UUID =
            "00002a19-0000-1000-8000-00805f9b34fb"
    }
    @Volatile private var userInitiatedDisconnect = false
    @Volatile private var linkUp = false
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
        userInitiatedDisconnect = false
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
        userInitiatedDisconnect = true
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
                        linkUp = true
                        onConnectionChanged(true, false)
                        onStatus("Connected ✓ Discovering heart-rate service…")
                        runCatching { g.discoverServices() }
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        val wasUp = linkUp
                        linkUp = false
                        if (wasUp) onConnectionChanged(false,
                            userInitiatedDisconnect)
                        onStatus("Watch disconnected. BPM graph keeps last " +
                            "readings; reconnect to resume live heart rate.")
                    }
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            // 3.2.0 Watch Center: subscribe to EVERY standard vital
            // the watch exposes — HR, BP, SpO2 — and report the set
            // so the UI can show the honest capability tier.
            val targets = listOf(
                Triple(UniversalWatchLogic.HR_SERVICE_UUID,
                    UniversalWatchLogic.HR_MEASUREMENT_UUID, "heart rate"),
                Triple(WatchCenterLogic.BP_SERVICE_UUID,
                    WatchCenterLogic.BP_MEASUREMENT_UUID, "blood pressure"),
                Triple(WatchCenterLogic.PLX_SERVICE_UUID,
                    WatchCenterLogic.PLX_CONTINUOUS_UUID, "SpO2"),
                Triple(WatchCenterLogic.PLX_SERVICE_UUID,
                    WatchCenterLogic.PLX_SPOT_UUID, "SpO2")
            )
            val live = linkedSetOf<String>()
            var subscribed = 0
            for ((svcUuid, chrUuid, label) in targets) {
                val chr = g.getService(UUID.fromString(svcUuid))
                    ?.getCharacteristic(UUID.fromString(chrUuid)) ?: continue
                live += label
                val ok = runCatching {
                    g.setCharacteristicNotification(chr, true) }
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
                if (ok) subscribed++
            }
            // 3.3.0: Battery Service (0x180F/0x2A19) if exposed —
            // read once + subscribe; closed watches simply lack it.
            val battChr = g.getService(UUID.fromString(BATTERY_SERVICE_UUID))
                ?.getCharacteristic(UUID.fromString(BATTERY_LEVEL_UUID))
            if (battChr != null) {
                runCatching { g.setCharacteristicNotification(battChr, true) }
                val cccd = battChr.getDescriptor(UUID.fromString(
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
                runCatching { g.readCharacteristic(battChr) }
            }
            main.post {
                onLiveServices(live)
                onStatus(when {
                    live.isEmpty() ->
                        "Connected, but this watch does not expose " +
                        "standard Bluetooth vitals (closed device). " +
                        "Tier 3 notification mirroring + Tier 2 Health " +
                        "Connect are the honest routes for this model — " +
                        "enable SafeNet in your watch app notifications."
                    subscribed > 0 ->
                        "Live vitals subscribed ✓ ${live.joinToString(", ")}" +
                        " — keep the watch worn; readings feed Iris Monitor."
                    else -> "Vitals found (${live.joinToString(", ")}) but " +
                        "subscribe failed — reconnect and retry."
                })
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

        override fun onCharacteristicRead(
            g: BluetoothGatt, characteristic: BluetoothGattCharacteristic,
            value: ByteArray, status: Int
        ) { if (status == BluetoothGatt.GATT_SUCCESS)
            handleValue(characteristic, value) }

        @Deprecated("pre-API33 callback")
        override fun onCharacteristicRead(
            g: BluetoothGatt, characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            @Suppress("DEPRECATION")
            if (status == BluetoothGatt.GATT_SUCCESS)
                handleValue(characteristic, characteristic.value ?: return)
        }

        private fun handleValue(chr: BluetoothGattCharacteristic,
                                value: ByteArray) {
            when (chr.uuid.toString()) {
                UniversalWatchLogic.HR_MEASUREMENT_UUID -> {
                    val bpm = UniversalWatchLogic
                        .parseHeartRateMeasurement(value) ?: return
                    main.post { onBpm(bpm) }
                }
                WatchCenterLogic.BP_MEASUREMENT_UUID -> {
                    val bp = WatchCenterLogic.parseBloodPressure(value)
                        ?: return
                    main.post { onBp(bp) }
                }
                WatchCenterLogic.PLX_CONTINUOUS_UUID -> {
                    val ox = WatchCenterLogic.parsePulseOx(value, false)
                        ?: return
                    main.post { onSpo2(ox) }
                }
                WatchCenterLogic.PLX_SPOT_UUID -> {
                    val ox = WatchCenterLogic.parsePulseOx(value, true)
                        ?: return
                    main.post { onSpo2(ox) }
                }
                BATTERY_LEVEL_UUID -> {
                    val pct = value.firstOrNull()?.toInt()?.and(0xFF)
                        ?.takeIf { it in 0..100 } ?: return
                    main.post { onWatchBattery(pct) }
                }
            }
        }
    }
}
