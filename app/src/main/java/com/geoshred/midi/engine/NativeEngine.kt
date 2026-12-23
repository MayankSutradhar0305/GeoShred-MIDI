package com.geoshred.midi.engine

import android.media.midi.MidiDevice
import android.media.midi.MidiInputPort

class NativeEngine {

    interface PacketListener {
        fun onSecondaryMidiPacket(data: ByteArray, length: Int)
    }

    @Volatile
    var secondaryPacketListener: PacketListener? = null

    init {
        System.loadLibrary("geoshred_engine")
    }

    fun start() = nativeStart()

    fun stop() = nativeStop()

    fun isAmidiAvailable(): Boolean = nativeIsAmidiAvailable()

    fun consumeUsbWriteError(): Boolean = nativeConsumeUsbWriteError()

    fun sendMpeInit() = nativeSendMpeInit()

    fun attachUsbDevice(device: MidiDevice, portNumber: Int, inputPort: MidiInputPort?): Boolean {
        return nativeAttachUsbDevice(device, portNumber, inputPort)
    }

    fun detachUsbDevice() = nativeDetachUsbDevice()

    fun setSecondaryTransportActive(active: Boolean) = nativeSetSecondaryTransportActive(active)

    fun setSurfaceBounds(width: Float, height: Float) = nativeSetSurfaceBounds(width, height)

    fun applyConfig(state: InstrumentState) {
        nativeConfigure(
            state.surfaceMode.id,
            state.numRows,
            state.numCols,
            state.baseOriginMidi,
            state.octave,
            state.transpose,
            state.rowIntervals,
            state.gridHorizStep,
            state.gridVertStep,
            state.invertX,
            state.invertY,
            state.crossStringLegato,
            state.rootPitchClass,
            state.scaleId,
            state.scaleLock,
            state.customScaleMask,
            state.articulation.id,
            state.vibratoEnabled,
            state.vibratoDepth,
            state.snapThreshold,
            state.snapStrength,
            state.hysteresisSemis,
            state.glideTimeMs,
            state.roundRateHz,
            state.velocityMode.id,
            state.fixedVelocity,
            state.cc74Mode.id,
            state.fingerAftertouch,
            state.sPenAftertouch,
            state.mpeEnabled,
            state.stdChannel,
            state.maxVoices,
            state.mpeBendRange,
            state.stdBendRange,
            state.masterWhammyRange,
            state.addWhammyToMembers
        )
        val micro = MicrotonalPreset.fromId(state.microtonalId)
        nativeSetMicrotonalCents(micro.cents)
    }

    fun processTouchFrame(
        actionType: Int,
        actionPointerId: Int,
        pointerCount: Int,
        pointerIds: IntArray,
        xs: FloatArray,
        ys: FloatArray,
        pressures: FloatArray,
        sizes: FloatArray,
        toolTypes: IntArray,
        eventTimeNs: Long
    ) {
        nativeProcessTouchFrame(
            actionType, actionPointerId, pointerCount,
            pointerIds, xs, ys, pressures, sizes, toolTypes, eventTimeNs
        )
    }

    fun setWhammy(normMinus1To1: Float) = nativeSetWhammy(normMinus1To1)
    fun setModCC1(norm0To1: Float) = nativeSetModCC1(norm0To1)
    fun setExpressionXY(normX: Float, normY: Float) = nativeSetExpressionXY(normX, normY)
    fun setSustain(down: Boolean) = nativeSetSustain(down)
    fun sendTestNote(down: Boolean, midiNote: Int = 60) = nativeSendTestNote(down, midiNote)
    fun triggerPanic() = nativeTriggerPanic()

    fun pollVisualSnapshot(dtSec: Float, outInts: IntArray, outFloats: FloatArray) {
        nativePollVisualSnapshot(dtSec, outInts, outFloats)
    }

    fun pollMidiLogs(outPacked: ByteArray): Int = nativePollMidiLogs(outPacked)

    // Called from C++ URGENT_AUDIO sender thread only when RTP-MIDI / BLE-MIDI is active
    @Suppress("unused")
    fun onNativeMidiPacket(data: ByteArray, length: Int) {
        secondaryPacketListener?.onSecondaryMidiPacket(data, length)
    }

    private external fun nativeStart()
    private external fun nativeStop()
    private external fun nativeIsAmidiAvailable(): Boolean
    private external fun nativeConsumeUsbWriteError(): Boolean
    private external fun nativeSendMpeInit()
    private external fun nativeAttachUsbDevice(device: Any, portNumber: Int, inputPort: Any?): Boolean
    private external fun nativeDetachUsbDevice()
    private external fun nativeSetSecondaryTransportActive(active: Boolean)
    private external fun nativeSetSurfaceBounds(width: Float, height: Float)
    private external fun nativeConfigure(
        surfaceMode: Int,
        numRows: Int,
        numCols: Int,
        baseOriginMidi: Int,
        octave: Int,
        transpose: Int,
        rowIntervals: IntArray,
        gridHorizStep: Int,
        gridVertStep: Int,
        invertX: Boolean,
        invertY: Boolean,
        crossStringLegato: Boolean,
        rootPitchClass: Int,
        scaleId: Int,
        scaleLock: Boolean,
        customScaleMask: Int,
        articulation: Int,
        vibratoEnabled: Boolean,
        vibratoDepth: Float,
        snapThreshold: Float,
        snapStrength: Float,
        hysteresisSemis: Float,
        glideTimeMs: Float,
        roundRateHz: Float,
        velocityMode: Int,
        fixedVelocity: Int,
        cc74Mode: Int,
        fingerAftertouch: Boolean,
        sPenAftertouch: Boolean,
        mpeEnabled: Boolean,
        stdChannel: Int,
        maxVoices: Int,
        mpeBendRange: Float,
        stdBendRange: Float,
        masterWhammyRange: Float,
        addWhammyToMembers: Boolean
    )
    private external fun nativeSetMicrotonalCents(cents: FloatArray)
    private external fun nativeProcessTouchFrame(
        actionType: Int,
        actionPointerId: Int,
        pointerCount: Int,
        pointerIds: IntArray,
        xs: FloatArray,
        ys: FloatArray,
        pressures: FloatArray,
        sizes: FloatArray,
        toolTypes: IntArray,
        eventTimeNs: Long
    )
    private external fun nativeSetWhammy(norm: Float)
    private external fun nativeSetModCC1(norm: Float)
    private external fun nativeSetExpressionXY(x: Float, y: Float)
    private external fun nativeSetSustain(down: Boolean)
    private external fun nativeSendTestNote(down: Boolean, midiNote: Int)
    private external fun nativeTriggerPanic()
    private external fun nativePollVisualSnapshot(dtSec: Float, outInts: IntArray, outFloats: FloatArray)
    private external fun nativePollMidiLogs(outPacked: ByteArray): Int

    companion object {
        const val ACTION_DOWN = 0
        const val ACTION_POINTER_DOWN = 1
        const val ACTION_MOVE = 2
        const val ACTION_POINTER_UP = 3
        const val ACTION_UP = 4
        const val ACTION_CANCEL = 5
    }
}
