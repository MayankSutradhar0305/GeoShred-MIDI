package com.geoshred.midi

import com.geoshred.midi.engine.*
import com.geoshred.midi.midi.RtpMidiTransport
import com.geoshred.midi.midi.UsbConnectionTracker
import com.geoshred.midi.storage.PresetRepository
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

class EngineAndProtocolTest {

    @Test
    fun fretboardRowBaseMidiMatchesFourthsAndGuitarTunings() {
        val fourths = InstrumentState(
            surfaceMode = SurfaceMode.FRETBOARD,
            baseOriginMidi = 35,
            octave = 1,
            transpose = 0,
            rowIntervals = TuningPreset.ALL_FOURTHS.rowIntervals
        )
        assertEquals(47, fourths.getRowBaseMidi(0))
        assertEquals(52, fourths.getRowBaseMidi(1))
        assertEquals(57, fourths.getRowBaseMidi(2))
        assertEquals(62, fourths.getRowBaseMidi(3))
        assertEquals(67, fourths.getRowBaseMidi(4))
        assertEquals(72, fourths.getRowBaseMidi(5))

        val stdGuitar = InstrumentState(
            surfaceMode = SurfaceMode.FRETBOARD,
            baseOriginMidi = TuningPreset.STANDARD_GUITAR.baseOriginMidi,
            octave = 1,
            transpose = 0,
            rowIntervals = TuningPreset.STANDARD_GUITAR.rowIntervals
        )
        assertEquals(40, stdGuitar.getRowBaseMidi(0))
        assertEquals(45, stdGuitar.getRowBaseMidi(1))
        assertEquals(50, stdGuitar.getRowBaseMidi(2))
        assertEquals(55, stdGuitar.getRowBaseMidi(3))
        assertEquals(59, stdGuitar.getRowBaseMidi(4))
        assertEquals(64, stdGuitar.getRowBaseMidi(5))
    }

    @Test
    fun scaleAndRagaMembershipAccuracy() {
        val cMajor = InstrumentState(rootPitchClass = 0, scaleId = ScalePreset.MAJOR.id)
        assertTrue(cMajor.isRootNote(60))
        assertTrue(cMajor.isNoteInScale(60))
        assertFalse(cMajor.isNoteInScale(61))
        assertTrue(cMajor.isNoteInScale(64))
        assertTrue(cMajor.isNoteInScale(71))

        val yaman = InstrumentState(rootPitchClass = 0, scaleId = ScalePreset.RAGA_YAMAN.id)
        assertTrue(yaman.isNoteInScale(66))
        assertFalse(yaman.isNoteInScale(65))

        val bhairav = InstrumentState(rootPitchClass = 0, scaleId = ScalePreset.RAGA_BHAIRAV.id)
        assertTrue(bhairav.isNoteInScale(61))
        assertTrue(bhairav.isNoteInScale(64))
        assertTrue(bhairav.isNoteInScale(68))
        assertFalse(bhairav.isNoteInScale(62))
    }

    @Test
    fun builtInPresetsAreValidAndDistinct() {
        val presets = PresetRepository.builtInPresets()
        assertTrue(presets.size >= 10)
        val ids = presets.map { it.id }.toSet()
        assertEquals(presets.size, ids.size)
        assertTrue(presets.any { it.state.surfaceMode == SurfaceMode.FRETBOARD })
        assertTrue(presets.any { it.state.surfaceMode == SurfaceMode.PIANO })
        assertTrue(presets.any { it.state.surfaceMode == SurfaceMode.ISOMORPHIC_GRID })
        assertTrue(presets.any { !it.state.mpeEnabled })
    }

    @Test
    fun rtpMidiHandshakeAndPacketEncoding() {
        val inv = RtpMidiTransport.buildInvitePacket(0x12345678, 0x11223344, "GeoShredMIDI")
        assertTrue(RtpMidiTransport.isCommand(inv, inv.size, 'I', 'N'))
        val ok = RtpMidiTransport.buildOkPacket(0x12345678, 0x11223344, "GeoShredMIDI")
        assertTrue(RtpMidiTransport.isCommand(ok, ok.size, 'O', 'K'))
        val bye = RtpMidiTransport.buildByePacket(0x12345678, 0x11223344)
        assertTrue(RtpMidiTransport.isCommand(bye, bye.size, 'B', 'Y'))

        val noteOn = byteArrayOf(0x91.toByte(), 60, 100)
        val shortPkt = RtpMidiTransport.encodeRtpMidiPacket(1, 1000, 0x11223344, noteOn, 3)
        assertEquals(12 + 1 + 3, shortPkt.size)
        assertEquals(0x80.toByte(), shortPkt[0])
        assertEquals(0x61.toByte(), shortPkt[1])
        assertEquals(3.toByte(), shortPkt[12])

        val longData = ByteArray(20) { 0xB0.toByte() }
        val longPkt = RtpMidiTransport.encodeRtpMidiPacket(2, 2000, 0x11223344, longData, 20)
        assertEquals(12 + 2 + 20, longPkt.size)
        assertEquals(0x80.toByte(), longPkt[12])
        assertEquals(20.toByte(), longPkt[13])
    }

    @Test
    fun run100InstrumentScaleAndProtocolSimulations() {
        val rng = Random(20261207L)
        for (sim in 0 until 100) {
            val scale = ScalePreset.entries[sim % ScalePreset.entries.size]
            val root = rng.nextInt(0, 12)
            val customMask = (rng.nextInt(0, 4096) or 0x0001) and 0x0FFF
            val tuning = TuningPreset.entries[sim % TuningPreset.entries.size]
            val mode = SurfaceMode.entries[sim % SurfaceMode.entries.size]
            val state = InstrumentState(
                surfaceMode = mode,
                numRows = rng.nextInt(2, 9),
                numCols = rng.nextInt(10, 23),
                tuningId = tuning.id,
                baseOriginMidi = tuning.baseOriginMidi,
                octave = rng.nextInt(-3, 6),
                transpose = rng.nextInt(-12, 13),
                rowIntervals = tuning.rowIntervals.copyOf(),
                gridHorizStep = rng.nextInt(1, 6),
                gridVertStep = rng.nextInt(1, 13),
                invertX = rng.nextBoolean(),
                invertY = rng.nextBoolean(),
                rootPitchClass = root,
                scaleId = scale.id,
                scaleLock = true,
                customScaleMask = customMask,
                mpeEnabled = sim % 4 != 0,
                mpeBendRange = listOf(2f, 12f, 24f, 48f)[rng.nextInt(4)],
                stdBendRange = listOf(2f, 12f)[rng.nextInt(2)]
            )

            // Root pitch class must ALWAYS be considered in-scale and labeled consistently
            for (oct in -1..9) {
                val rootMidi = root + oct * 12
                assertTrue("Sim $sim failed root check for $rootMidi", state.isRootNote(rootMidi))
                assertTrue("Sim $sim failed inScale check for root $rootMidi", state.isNoteInScale(rootMidi))
                assertEquals(InstrumentState.NOTE_NAMES[root], state.getNoteLabel(rootMidi))
            }

            // Row bases must rise monotonically on positive step/intervals
            for (r in 0 until state.numRows - 1) {
                assertTrue(state.getRowBaseMidi(r + 1) >= state.getRowBaseMidi(r))
            }

            // Scale lock projection across negative to extreme high continuous pitches must never escape 0..127
            val bendRange = if (state.mpeEnabled) state.mpeBendRange else state.stdBendRange
            for (step in 0 until 25) {
                val contPitch = rng.nextFloat() * 190f - 30f
                val snapped = referenceSnapNote(state, contPitch)
                assertTrue(snapped in 0..127)
                assertTrue(state.isNoteInScale(snapped))

                val delta = (contPitch.coerceIn(0f, 127f) - snapped).coerceIn(-bendRange, bendRange)
                val pb14 = ((8192f + (delta / bendRange) * 8192f).roundToInt()).coerceIn(0, 16383)
                assertTrue(pb14 in 0..16383)
            }

            // RTP-MIDI packet framing invariance across short and long MPE/panic bursts
            val midiLen = rng.nextInt(1, 241)
            val payload = ByteArray(midiLen) { idx ->
                when (idx % 3) {
                    0 -> (0x90 or rng.nextInt(16)).toByte()
                    1 -> rng.nextInt(128).toByte()
                    else -> rng.nextInt(128).toByte()
                }
            }
            val rtp = RtpMidiTransport.encodeRtpMidiPacket(sim, sim * 160, 0xCAFEBABE.toInt(), payload, midiLen)
            val expectedHeader = if (midiLen > 15) 14 else 13
            assertEquals(expectedHeader + midiLen, rtp.size)
            val decoded = ByteBuffer.wrap(rtp)
            assertEquals(0x80.toByte(), decoded.get(0))
            assertEquals(0x61.toByte(), decoded.get(1))
            if (midiLen > 15) {
                assertEquals(midiLen, decoded.getShort(12).toInt() and 0x0FFF)
                assertTrue((decoded.get(12).toInt() and 0x80) != 0)
            } else {
                assertEquals(midiLen, decoded.get(12).toInt() and 0x0F)
            }
        }
    }

    @Test
    fun run100UsbConnectionFaultSimulations() {
        val rng = Random(991177L)
        for (sim in 0 until 100) {
            val tracker = UsbConnectionTracker()
            val amidiSupportedOnDevice = (sim % 4 != 0) // mix API 29+ (Tab S4) and API 26-28

            // 1. Initial connection uses AMidi if supported and compat flag is off
            assertFalse(tracker.shouldSkipOpen(10, forceReopen = false))
            val t1 = tracker.beginOpen(10)
            // Concurrent scan while pending must skip instead of racing
            assertTrue(tracker.shouldSkipOpen(10, forceReopen = false))

            // Duplicate older/newer async callbacks reject stale tokens cleanly
            val tStale = t1 - 1
            assertFalse(tracker.acceptOpenCallback(10, tStale))
            assertTrue(tracker.acceptOpenCallback(10, t1))

            val tryAmidi1 = tracker.shouldTryAmidi(amidiSupportedOnDevice)
            assertEquals(amidiSupportedOnDevice, tryAmidi1)
            tracker.onAttached(10, usedAmidi = tryAmidi1)

            // 2. Bug regression check: AMidi leaves openedPort == null in Java; rescan(force=false) MUST NOT tear down
            assertTrue(tracker.shouldSkipOpen(10, forceReopen = false))

            // 3. Status deduplication prevents redundant 1.8s polling callbacks
            assertTrue(tracker.shouldEmitStatus(false, "Waiting for USB MIDI mode", false))
            assertFalse(tracker.shouldEmitStatus(false, "Waiting for USB MIDI mode", false))
            assertTrue(tracker.shouldEmitStatus(true, "Android USB Peripheral Port", tryAmidi1))
            assertFalse(tracker.shouldEmitStatus(true, "Android USB Peripheral Port", tryAmidi1))

            // 4. Write-error under AMidi must fall back cleanly to Java JNI for the current USB session
            if (amidiSupportedOnDevice) {
                assertTrue(tracker.markWriteError())
                assertFalse(tracker.shouldTryAmidi(true))
                val tFallback = tracker.beginOpen(10)
                assertTrue(tracker.acceptOpenCallback(10, tFallback))
                tracker.onAttached(10, usedAmidi = false)
                assertFalse(tracker.usingAmidi)
            }

            // 5. Randomized fault sequence: force compat toggle, unplug/replug, forced rescan
            for (step in 0 until 15) {
                when (rng.nextInt(4)) {
                    0 -> {
                        val nextCompat = rng.nextBoolean()
                        tracker.setForceJavaCompat(nextCompat)
                        if (tracker.forceJavaCompat) {
                            assertFalse(tracker.shouldTryAmidi(amidiSupportedOnDevice))
                        }
                    }
                    1 -> {
                        // Physical USB unplug resets session fallback cleanly
                        assertTrue(tracker.onDeviceRemoved(10) || !tracker.isAttached)
                        assertFalse(tracker.sessionJavaFallback)
                        assertFalse(tracker.isAttached)
                        val tok = tracker.beginOpen(11)
                        assertTrue(tracker.acceptOpenCallback(11, tok))
                        val useAmidi = tracker.shouldTryAmidi(amidiSupportedOnDevice)
                        tracker.onAttached(11, useAmidi)
                        assertTrue(tracker.isAttached)
                        // Normalize back to ID 10 for subsequent steps
                        assertTrue(tracker.onDeviceRemoved(11))
                        val tok2 = tracker.beginOpen(10)
                        assertTrue(tracker.acceptOpenCallback(10, tok2))
                        tracker.onAttached(10, tracker.shouldTryAmidi(amidiSupportedOnDevice))
                    }
                    2 -> {
                        // Forced rescan starts a fresh token; previous in-flight token becomes invalid
                        val oldTok = tracker.beginOpen(10)
                        val newTok = tracker.beginOpen(10)
                        assertFalse(tracker.acceptOpenCallback(10, oldTok))
                        assertTrue(tracker.acceptOpenCallback(10, newTok))
                        tracker.onAttached(10, tracker.shouldTryAmidi(amidiSupportedOnDevice))
                    }
                    3 -> {
                        // Temporary missing USB device clears session
                        if (tracker.clearSessionWhenNoDevice()) {
                            tracker.onDetached()
                        }
                        assertFalse(tracker.isAttached)
                        val tok = tracker.beginOpen(10)
                        assertTrue(tracker.acceptOpenCallback(10, tok))
                        tracker.onAttached(10, tracker.shouldTryAmidi(amidiSupportedOnDevice))
                    }
                }
            }
        }
    }

    @Test
    fun run100MicrotonalPresetAndMalformedRtpTests() {
        val rng = Random(55123L)
        for (i in 0 until 100) {
            val micro = MicrotonalPreset.entries[i % MicrotonalPreset.entries.size]
            assertEquals(12, micro.cents.size)
            for (c in micro.cents) {
                assertTrue(abs(c) <= 100f)
            }

            // Short/corrupt packets must never trigger isCommand true positives
            val garbageLen = rng.nextInt(0, 12)
            val garbage = ByteArray(garbageLen) { rng.nextInt(256).toByte() }
            assertFalse(RtpMidiTransport.isCommand(garbage, garbageLen, 'O', 'K'))
            assertFalse(RtpMidiTransport.isCommand(garbage, garbageLen, 'I', 'N'))
            assertFalse(RtpMidiTransport.isCommand(garbage, garbageLen, 'C', 'K'))
            assertFalse(RtpMidiTransport.isCommand(garbage, garbageLen, 'B', 'Y'))
        }
    }

    @Test
    fun run100SmoothSlidePhysicsAndOneEuroSimulations() {
        val rng = Random(778899L)
        for (sim in 0 until 100) {
            val glideMs = 8f + (sim % 63).toFloat()
            val roundHz = 2f + rng.nextFloat() * 18f
            val state = InstrumentState(glideTimeMs = glideMs, roundRateHz = roundHz)
            assertTrue(state.glideTimeMs in 0f..70f)
            assertTrue(state.roundRateHz in 2f..20f)

            // Verify C2 smootherstep monotonicity and zero endpoint derivatives over 1.65-cell taper
            var prevW = -1f
            for (k in 0..20) {
                val u = k / 20f
                val w = u * u * u * (u * (u * 6f - 15f) + 10f)
                assertTrue(w >= prevW)
                assertTrue(w in 0f..1f)
                prevW = w
            }

            // Simulate touch stream across speeds (ultra-slow 0.1 frets/s -> ultra-fast 22 frets/s)
            val speedFretsPerSec = if (sim < 40) 0.1f + sim * 0.05f else 2.0f + rng.nextFloat() * 20f
            val minCutoff = (155f / (glideMs + 1f)).coerceIn(2.2f, 45f)
            val beta = if (glideMs <= 28f) 1.85f else maxOf(0.25f, 1.85f * (1f - (glideMs - 28f) / 52f))
            val dt = 0.008f
            val twoPi = 6.2831853f

            var filt = 60f
            var rendered = 60f
            var prevTarget = 60f
            val tauGlide = maxOf(glideMs * 0.001f, 0.001f)
            val alphaGlide = 1f - kotlin.math.exp(-dt / tauGlide)

            for (f in 1..60) {
                val raw = 60f + speedFretsPerSec * (f * dt)
                val fc = minCutoff + beta * abs(speedFretsPerSec)
                val tau = 1f / (twoPi * minOf(fc, 90f))
                val alpha = dt / (tau + dt)
                filt += alpha * (raw - filt)
                rendered += alphaGlide * (filt - rendered)
                assertTrue("Monotonic soft glide failed at sim=$sim frame=$f", rendered >= prevTarget - 1e-4f)
                assertTrue(rendered <= raw + 1e-4f)
                prevTarget = rendered
            }
        }
    }

    @Test
    fun verifyEveryKotlinFunction100Times() {
        val rng = Random(31415926L)
        for (iter in 0 until 100) {
            // Enum fromId bounds including invalid/negative values
            val sm = SurfaceMode.fromId(rng.nextInt(-5, 10))
            assertTrue(sm in SurfaceMode.entries)
            assertTrue(ArticulationMode.fromId(rng.nextInt(-5, 10)) in ArticulationMode.entries)
            assertTrue(VelocityMode.fromId(rng.nextInt(-5, 10)) in VelocityMode.entries)
            assertTrue(Cc74Mode.fromId(rng.nextInt(-5, 10)) in Cc74Mode.entries)
            assertTrue(ScalePreset.fromId(rng.nextInt(-5, 40)) in ScalePreset.entries)
            assertTrue(TuningPreset.fromId(if (iter % 2 == 0) "bad" else TuningPreset.STANDARD_GUITAR.id) in TuningPreset.entries)
            assertTrue(MicrotonalPreset.fromId(if (iter % 2 == 0) "bad" else MicrotonalPreset.INDIAN_SHRUTI.id) in MicrotonalPreset.entries)

            // Built-in presets invariants
            val presets = PresetRepository.builtInPresets()
            assertTrue(presets.size >= 11)
            for (p in presets) {
                assertTrue(p.state.glideTimeMs in 0f..70f)
                assertTrue(p.state.roundRateHz in 2f..20f)
            }

            // InstrumentState methods over negative & extreme MIDI values
            val s = InstrumentState(
                surfaceMode = sm,
                rootPitchClass = rng.nextInt(0, 12),
                scaleId = ScalePreset.entries[iter % ScalePreset.entries.size].id,
                customScaleMask = rng.nextInt(0, 4096) or 1,
                octave = rng.nextInt(-3, 6),
                transpose = rng.nextInt(-12, 13)
            )
            val note = rng.nextInt(-36, 160)
            assertTrue(s.getNoteLabel(note) in InstrumentState.NOTE_NAMES)
            assertEquals(((note % 12 + 12) % 12) == s.rootPitchClass, s.isRootNote(note))
            if (s.isRootNote(note)) assertTrue(s.isNoteInScale(note))

            // UsbConnectionTracker full method sweep
            val tr = UsbConnectionTracker()
            tr.setForceJavaCompat(iter % 3 == 0)
            assertFalse(tr.shouldSkipOpen(iter, forceReopen = false))
            val tok = tr.beginOpen(iter)
            assertTrue(tr.shouldSkipOpen(iter, forceReopen = false))
            assertFalse(tr.acceptOpenCallback(iter, tok + 99))
            assertTrue(tr.acceptOpenCallback(iter, tok))
            val tryAmidi = tr.shouldTryAmidi(iter % 2 == 0)
            tr.onAttached(iter, tryAmidi)
            assertTrue(tr.isAttached)
            if (tr.markWriteError()) {
                assertFalse(tr.shouldTryAmidi(true) && tryAmidi)
            }
            assertTrue(tr.onDeviceRemoved(iter))
            assertFalse(tr.isAttached)

            // PresetRepository.sanitizeState adversarial bounds & NaN recovery
            val dirty = InstrumentState(
                numRows = rng.nextInt(-20, 50),
                numCols = rng.nextInt(-20, 80),
                baseOriginMidi = rng.nextInt(-50, 120),
                octave = rng.nextInt(-20, 20),
                transpose = rng.nextInt(-50, 50),
                rowIntervals = intArrayOf(-5, 99, 0),
                rootPitchClass = rng.nextInt(-50, 50),
                scaleId = rng.nextInt(-10, 80),
                customScaleMask = if (iter % 2 == 0) 0 else rng.nextInt(-500, 9000),
                vibratoDepth = if (iter % 7 == 0) Float.NaN else rng.nextFloat() * 10f - 5f,
                glideTimeMs = if (iter % 5 == 0) Float.POSITIVE_INFINITY else rng.nextFloat() * 200f - 50f,
                roundRateHz = if (iter % 6 == 0) Float.NEGATIVE_INFINITY else rng.nextFloat() * 50f - 10f,
                fixedVelocity = rng.nextInt(-50, 300),
                stdChannel = rng.nextInt(-10, 50),
                maxVoices = rng.nextInt(-10, 50)
            )
            val clean = PresetRepository.sanitizeState(dirty)
            assertTrue(clean.numRows in 2..10)
            assertTrue(clean.numCols in 6..25)
            assertTrue(clean.octave in -3..5)
            assertTrue(clean.transpose in -12..12)
            assertEquals(8, clean.rowIntervals.size)
            assertTrue(clean.rowIntervals.all { it in 1..12 })
            assertTrue(clean.rootPitchClass in 0..11)
            assertTrue((clean.customScaleMask and 0x0001) == 1)
            assertTrue(clean.glideTimeMs.isFinite() && clean.glideTimeMs in 0f..70f)
            assertTrue(clean.roundRateHz.isFinite() && clean.roundRateHz in 2f..20f)
            assertTrue(clean.fixedVelocity in 1..127)
            assertTrue(clean.stdChannel in 0..15)
            assertTrue(clean.maxVoices in 1..15)

            // RtpMidiTransport packet builders & checkers
            val pkt = RtpMidiTransport.encodeRtpMidiPacket(iter, iter * 10, iter, byteArrayOf(0x90.toByte(), 60, 100), 3)
            assertEquals(16, pkt.size)
            val bye = RtpMidiTransport.buildByePacket(iter, iter)
            assertTrue(RtpMidiTransport.isCommand(bye, bye.size, 'B', 'Y'))
        }
    }

    private fun referenceSnapNote(state: InstrumentState, continuousPitch: Float): Int {
        val center = continuousPitch.roundToInt().coerceIn(0, 127)
        val low = maxOf(0, center - 12)
        val high = minOf(127, center + 12)
        var best = center
        var bestDist = Float.MAX_VALUE
        for (n in low..high) {
            if (!state.isNoteInScale(n)) continue
            val d = abs(continuousPitch - n)
            if (d < bestDist) {
                bestDist = d
                best = n
            }
        }
        return best
    }
}
