package com.geoshred.midi.midi

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import java.util.UUID

class BleMidiTransport(
    private val context: Context,
    private val onStatusChanged: (connected: Boolean, label: String) -> Unit
) {
    private val midiManager: MidiManager? = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    private val bluetoothManager: BluetoothManager? = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter
    private val handler = Handler(Looper.getMainLooper())

    private var openedDevice: MidiDevice? = null
    private var openedPort: MidiInputPort? = null
    private var scanning = false
    private var activeScanCallback: ScanCallback? = null

    fun hasBlePermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    @SuppressLint("MissingPermission")
    fun scanAndConnectFirst(onDevicesFound: (List<BluetoothDevice>) -> Unit) {
        if (!hasBlePermissions()) {
            onStatusChanged(false, "BLE permission required")
            return
        }
        val btAdapter = adapter
        if (btAdapter == null || !btAdapter.isEnabled) {
            onStatusChanged(false, "Bluetooth disabled")
            return
        }
        val scanner = btAdapter.bluetoothLeScanner ?: run {
            onStatusChanged(false, "BLE scanner unavailable")
            return
        }
        if (scanning) return
        scanning = true
        onStatusChanged(false, "Scanning BLE MIDI...")

        val found = LinkedHashMap<String, BluetoothDevice>()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                if (!found.containsKey(dev.address)) {
                    found[dev.address] = dev
                    onDevicesFound(found.values.toList())
                }
            }
        }
        activeScanCallback = cb
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(BLE_MIDI_SERVICE_UUID)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(listOf(filter), settings, cb)

        handler.postDelayed({
            try { scanner.stopScan(cb) } catch (_: Throwable) {}
            if (activeScanCallback === cb) activeScanCallback = null
            scanning = false
            if (found.isEmpty() && openedPort == null) {
                onStatusChanged(false, "No BLE MIDI devices found")
            }
        }, 6000)
    }

    @SuppressLint("MissingPermission")
    fun connectDevice(btDevice: BluetoothDevice) {
        val mgr = midiManager ?: return
        mgr.openBluetoothDevice(btDevice, { midiDev ->
            if (midiDev == null) {
                onStatusChanged(false, "BLE MIDI connect failed")
                return@openBluetoothDevice
            }
            val portInfo = midiDev.info.ports.firstOrNull { it.type == MidiDeviceInfo.PortInfo.TYPE_INPUT }
            if (portInfo == null) {
                try { midiDev.close() } catch (_: Throwable) {}
                onStatusChanged(false, "BLE device has no input port")
                return@openBluetoothDevice
            }
            val port = midiDev.openInputPort(portInfo.portNumber)
            if (port == null) {
                try { midiDev.close() } catch (_: Throwable) {}
                onStatusChanged(false, "BLE port busy")
                return@openBluetoothDevice
            }
            disconnect()
            openedDevice = midiDev
            openedPort = port
            onStatusChanged(true, btDevice.name ?: btDevice.address)
        }, handler)
    }

    fun sendMidi(bytes: ByteArray, len: Int) {
        val port = openedPort ?: return
        try {
            port.send(bytes, 0, len)
        } catch (_: Throwable) {}
    }

    val isConnected: Boolean get() = openedPort != null

    @SuppressLint("MissingPermission")
    fun disconnect() {
        handler.removeCallbacksAndMessages(null)
        activeScanCallback?.let { cb ->
            try { adapter?.bluetoothLeScanner?.stopScan(cb) } catch (_: Throwable) {}
        }
        activeScanCallback = null
        scanning = false
        try { openedPort?.close() } catch (_: Throwable) {}
        try { openedDevice?.close() } catch (_: Throwable) {}
        openedPort = null
        openedDevice = null
        onStatusChanged(false, "BLE MIDI idle")
    }

    companion object {
        val BLE_MIDI_SERVICE_UUID: UUID = UUID.fromString("03B80E5A-EDE8-4B33-A751-6CE34EC4C700")
    }
}
