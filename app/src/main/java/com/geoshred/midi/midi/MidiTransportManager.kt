package com.geoshred.midi.midi

import android.bluetooth.BluetoothDevice
import android.content.Context
import com.geoshred.midi.engine.NativeEngine

class MidiTransportManager(
    context: Context,
    private val nativeEngine: NativeEngine
) {
    interface Listener {
        fun onTransportStateChanged(
            usbConnected: Boolean,
            usbLabel: String,
            amidiActive: Boolean,
            rtpConnected: Boolean,
            rtpLabel: String,
            bleConnected: Boolean,
            bleLabel: String
        )
    }

    var listener: Listener? = null

    @Volatile var usbConnected = false; private set
    @Volatile var usbLabel = "USB Waiting"; private set
    @Volatile var amidiActive = false; private set
    @Volatile var rtpConnected = false; private set
    @Volatile var rtpLabel = "RTP Idle"; private set
    @Volatile var bleConnected = false; private set
    @Volatile var bleLabel = "BLE Idle"; private set

    private val usbTransport = UsbMidiTransport(context, nativeEngine) { connected, label, amidi ->
        usbConnected = connected
        usbLabel = label
        amidiActive = amidi
        notifyListener()
    }

    private val rtpTransport = RtpMidiTransport { connected, label ->
        rtpConnected = connected
        rtpLabel = label
        updateSecondaryFlag()
        if (connected) nativeEngine.sendMpeInit()
        notifyListener()
    }

    private val bleTransport = BleMidiTransport(context) { connected, label ->
        bleConnected = connected
        bleLabel = label
        updateSecondaryFlag()
        if (connected) nativeEngine.sendMpeInit()
        notifyListener()
    }

    @Volatile
    var lastConfigState: com.geoshred.midi.engine.InstrumentState? = null

    private val connPrefs = context.getSharedPreferences("midi_conn", Context.MODE_PRIVATE)

    init {
        usbTransport.setForceJavaCompatibility(connPrefs.getBoolean("usb_compat_jni", false), rescanNow = false)
        nativeEngine.secondaryPacketListener = object : NativeEngine.PacketListener {
            override fun onSecondaryMidiPacket(data: ByteArray, length: Int) {
                if (rtpTransport.isConnected) rtpTransport.sendMidi(data, length)
                if (bleTransport.isConnected) bleTransport.sendMidi(data, length)
            }
        }
    }

    fun start() {
        usbTransport.start()
    }

    fun rescanUsb(force: Boolean = false) {
        usbTransport.scanAndConnect(force)
    }

    fun recoverUsbFromWriteError() {
        usbTransport.recoverAfterWriteError()
    }

    fun isUsbJavaCompatibilityEnabled(): Boolean = usbTransport.isForceJavaCompatibility()

    fun setUsbJavaCompatibilityEnabled(enabled: Boolean) {
        connPrefs.edit().putBoolean("usb_compat_jni", enabled).apply()
        usbTransport.setForceJavaCompatibility(enabled, rescanNow = true)
    }

    fun connectRtp(hostIp: String, port: Int = 5004) {
        rtpTransport.startClient(hostIp, port)
    }

    fun disconnectRtp() {
        rtpTransport.stop()
    }

    fun hasBlePermissions(): Boolean = bleTransport.hasBlePermissions()

    fun scanBle(onFound: (List<BluetoothDevice>) -> Unit) {
        bleTransport.scanAndConnectFirst(onFound)
    }

    fun connectBle(device: BluetoothDevice) {
        bleTransport.connectDevice(device)
    }

    fun disconnectBle() {
        bleTransport.disconnect()
    }

    fun stopAll() {
        usbTransport.stop()
        rtpTransport.stop()
        bleTransport.disconnect()
    }

    private fun updateSecondaryFlag() {
        nativeEngine.setSecondaryTransportActive(rtpTransport.isConnected || bleTransport.isConnected)
    }

    private fun notifyListener() {
        listener?.onTransportStateChanged(
            usbConnected, usbLabel, amidiActive,
            rtpConnected, rtpLabel,
            bleConnected, bleLabel
        )
    }
}
