package com.geoshred.midi.midi

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.geoshred.midi.engine.NativeEngine

/**
 * Pure Kotlin state machine for USB-C MIDI connection tracking, stale async open
 * token rejection, AMidi -> Java JNI fallback on write errors, and status deduplication.
 */
class UsbConnectionTracker {
    var isAttached: Boolean = false; private set
    var activeDeviceId: Int? = null; private set
    var usingAmidi: Boolean = false; private set
    var pendingDeviceId: Int? = null; private set
    var openToken: Int = 0; private set
    var forceJavaCompat: Boolean = false; private set
    var sessionJavaFallback: Boolean = false; private set

    private var lastEmittedConnected: Boolean? = null
    private var lastEmittedLabel: String? = null
    private var lastEmittedAmidi: Boolean? = null

    fun setForceJavaCompat(enabled: Boolean): Boolean {
        if (forceJavaCompat == enabled) return false
        forceJavaCompat = enabled
        return true
    }

    fun shouldSkipOpen(deviceId: Int, forceReopen: Boolean): Boolean {
        if (forceReopen) return false
        return pendingDeviceId == deviceId || (isAttached && activeDeviceId == deviceId)
    }

    fun beginOpen(deviceId: Int): Int {
        openToken++
        pendingDeviceId = deviceId
        return openToken
    }

    fun acceptOpenCallback(deviceId: Int, token: Int): Boolean {
        if (token != openToken) return false
        if (pendingDeviceId == deviceId) pendingDeviceId = null
        return true
    }

    fun shouldTryAmidi(amidiAvailable: Boolean): Boolean {
        return amidiAvailable && !forceJavaCompat && !sessionJavaFallback
    }

    fun onAttached(deviceId: Int, usedAmidi: Boolean) {
        isAttached = true
        activeDeviceId = deviceId
        usingAmidi = usedAmidi
    }

    fun onDetached() {
        isAttached = false
        activeDeviceId = null
        usingAmidi = false
    }

    fun onDeviceRemoved(deviceId: Int): Boolean {
        if (pendingDeviceId == deviceId) pendingDeviceId = null
        if (activeDeviceId == deviceId) {
            sessionJavaFallback = false
            onDetached()
            return true
        }
        return false
    }

    fun markWriteError(): Boolean {
        if (!isAttached) return false
        if (usingAmidi) {
            sessionJavaFallback = true
        }
        return true
    }

    fun clearSessionWhenNoDevice(): Boolean {
        sessionJavaFallback = false
        pendingDeviceId = null
        return isAttached || activeDeviceId != null
    }

    fun shouldEmitStatus(connected: Boolean, label: String, amidiActive: Boolean): Boolean {
        if (lastEmittedConnected == connected && lastEmittedLabel == label && lastEmittedAmidi == amidiActive) {
            return false
        }
        lastEmittedConnected = connected
        lastEmittedLabel = label
        lastEmittedAmidi = amidiActive
        return true
    }
}

class UsbMidiTransport(
    private val context: Context,
    private val nativeEngine: NativeEngine,
    private val onStatusChanged: (connected: Boolean, label: String, amidiActive: Boolean) -> Unit
) {
    private val midiManager: MidiManager? = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val tracker = UsbConnectionTracker()
    private var openedDevice: MidiDevice? = null
    private var openedPort: MidiInputPort? = null
    private var isStarted = false

    private fun emitStatus(connected: Boolean, label: String, amidiActive: Boolean) {
        if (tracker.shouldEmitStatus(connected, label, amidiActive)) {
            onStatusChanged(connected, label, amidiActive)
        }
    }

    private val deviceCallback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) {
            if (device.type == MidiDeviceInfo.TYPE_USB && device.inputPortCount > 0 && !tracker.isAttached) {
                tryOpenDevice(device)
            }
        }

        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            if (tracker.onDeviceRemoved(device.id)) {
                closeActive()
                scanAndConnect(force = false)
            }
        }
    }

    fun start() {
        if (isStarted) return
        val mgr = midiManager ?: run {
            emitStatus(false, "Android MIDI service unavailable", false)
            return
        }
        isStarted = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            mgr.registerDeviceCallback(
                MidiManager.TRANSPORT_MIDI_BYTE_STREAM,
                context.mainExecutor,
                deviceCallback
            )
        } else {
            @Suppress("DEPRECATION")
            mgr.registerDeviceCallback(deviceCallback, mainHandler)
        }
        scanAndConnect(force = false)
    }

    fun isForceJavaCompatibility(): Boolean = tracker.forceJavaCompat

    fun setForceJavaCompatibility(enabled: Boolean, rescanNow: Boolean = true) {
        if (tracker.setForceJavaCompat(enabled) && rescanNow && isStarted) {
            scanAndConnect(force = true)
        }
    }

    fun recoverAfterWriteError() {
        if (tracker.markWriteError()) {
            scanAndConnect(force = true)
        }
    }

    fun scanAndConnect(force: Boolean = false) {
        val mgr = midiManager ?: return
        val devices: Collection<MidiDeviceInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            mgr.getDevicesForTransport(MidiManager.TRANSPORT_MIDI_BYTE_STREAM)
        } else {
            @Suppress("DEPRECATION")
            mgr.devices.toList()
        }

        val usbDev = devices.firstOrNull {
            it.type == MidiDeviceInfo.TYPE_USB && it.inputPortCount > 0
        }
        if (usbDev != null) {
            if (force || tracker.activeDeviceId != usbDev.id || !tracker.isAttached) {
                tryOpenDevice(usbDev, forceReopen = force)
            }
        } else {
            if (tracker.clearSessionWhenNoDevice()) {
                closeActive()
            }
            emitStatus(false, "Waiting for USB MIDI mode", false)
        }
    }

    private fun tryOpenDevice(info: MidiDeviceInfo, forceReopen: Boolean = false) {
        val mgr = midiManager ?: return
        val targetPort = info.ports.firstOrNull { it.type == MidiDeviceInfo.PortInfo.TYPE_INPUT }
        if (targetPort == null) {
            emitStatus(false, "USB MIDI port has no input", false)
            return
        }
        if (tracker.shouldSkipOpen(info.id, forceReopen)) {
            return
        }
        if (forceReopen) {
            closeActive()
        }

        val myToken = tracker.beginOpen(info.id)
        val portNum = targetPort.portNumber
        mgr.openDevice(info, { device ->
            if (!tracker.acceptOpenCallback(info.id, myToken)) {
                try { device?.close() } catch (_: Throwable) {}
                return@openDevice
            }
            if (device == null) {
                if (!tracker.isAttached) {
                    emitStatus(false, "USB MIDI open failed", false)
                }
                return@openDevice
            }

            closeActive()
            var amidiOk = false
            var inputPort: MidiInputPort? = null

            if (tracker.shouldTryAmidi(nativeEngine.isAmidiAvailable())) {
                amidiOk = nativeEngine.attachUsbDevice(device, portNum, null)
            }
            if (!amidiOk) {
                inputPort = device.openInputPort(portNum)
                if (inputPort == null) {
                    try { device.close() } catch (_: Throwable) {}
                    emitStatus(false, "USB MIDI port busy", false)
                    return@openDevice
                }
                nativeEngine.attachUsbDevice(device, portNum, inputPort)
            }

            tracker.onAttached(info.id, amidiOk)
            openedDevice = device
            openedPort = inputPort
            val props = info.properties
            val name = props.getString(MidiDeviceInfo.PROPERTY_NAME)
                ?: props.getString(MidiDeviceInfo.PROPERTY_PRODUCT)
                ?: "USB-C MIDI"
            emitStatus(true, name, amidiOk)
        }, mainHandler)
    }

    private fun closeActive() {
        nativeEngine.detachUsbDevice()
        try { openedPort?.close() } catch (_: Throwable) {}
        try { openedDevice?.close() } catch (_: Throwable) {}
        openedPort = null
        openedDevice = null
        tracker.onDetached()
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        try {
            midiManager?.unregisterDeviceCallback(deviceCallback)
        } catch (_: Throwable) {}
        closeActive()
    }
}
