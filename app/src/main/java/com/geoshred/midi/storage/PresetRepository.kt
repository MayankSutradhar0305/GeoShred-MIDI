package com.geoshred.midi.storage

import android.content.Context
import com.geoshred.midi.engine.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class PresetRepository(private val context: Context) {

    private val customFile: File get() = File(context.filesDir, "user_presets.json")
    private val lastStateFile: File get() = File(context.filesDir, "last_state.json")

    fun getAllPresets(): List<InstrumentPreset> {
        return builtInPresets() + loadUserPresets()
    }

    fun saveUserPreset(name: String, state: InstrumentState): InstrumentPreset {
        val current = loadUserPresets().toMutableList()
        val suffix = UUID.randomUUID().toString().take(6)
        val id = "user_${System.currentTimeMillis()}_$suffix"
        val preset = InstrumentPreset(id = id, name = name.trim().ifEmpty { "Custom MIDI Preset" }, state = sanitizeState(state), isBuiltIn = false)
        current.add(preset)
        writePresetsFile(current)
        return preset
    }

    fun deleteUserPreset(id: String) {
        val current = loadUserPresets().filterNot { it.id == id }
        writePresetsFile(current)
    }

    fun saveLastState(state: InstrumentState, presetIndex: Int) {
        try {
            val obj = stateToJson(state).apply { put("presetIndex", presetIndex) }
            lastStateFile.writeText(obj.toString())
        } catch (_: Throwable) {}
    }

    fun loadLastState(): Pair<InstrumentState, Int> {
        return try {
            if (!lastStateFile.exists()) return builtInPresets().first().state to 0
            val obj = JSONObject(lastStateFile.readText())
            val state = jsonToState(obj)
            val idx = obj.optInt("presetIndex", 0)
            state to idx
        } catch (_: Throwable) {
            builtInPresets().first().state to 0
        }
    }

    private fun loadUserPresets(): List<InstrumentPreset> {
        return try {
            if (!customFile.exists()) return emptyList()
            val arr = JSONArray(customFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        InstrumentPreset(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            state = jsonToState(o.getJSONObject("state")),
                            isBuiltIn = false
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun writePresetsFile(list: List<InstrumentPreset>) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("state", stateToJson(p.state))
            })
        }
        customFile.writeText(arr.toString())
    }

    private fun stateToJson(s: InstrumentState): JSONObject = JSONObject().apply {
        put("surfaceMode", s.surfaceMode.id)
        put("numRows", s.numRows)
        put("numCols", s.numCols)
        put("tuningId", s.tuningId)
        put("baseOriginMidi", s.baseOriginMidi)
        put("octave", s.octave)
        put("autoOctave", s.autoOctave)
        put("transpose", s.transpose)
        put("rowIntervals", JSONArray(s.rowIntervals.toList()))
        put("gridHorizStep", s.gridHorizStep)
        put("gridVertStep", s.gridVertStep)
        put("invertX", s.invertX)
        put("invertY", s.invertY)
        put("crossStringLegato", s.crossStringLegato)
        put("hideOutOfScaleLabels", s.hideOutOfScaleLabels)
        put("rootPitchClass", s.rootPitchClass)
        put("scaleId", s.scaleId)
        put("scaleLock", s.scaleLock)
        put("customScaleMask", s.customScaleMask)
        put("microtonalId", s.microtonalId)
        put("articulation", s.articulation.id)
        put("vibratoEnabled", s.vibratoEnabled)
        put("vibratoDepth", s.vibratoDepth.toDouble())
        put("snapThreshold", s.snapThreshold.toDouble())
        put("snapStrength", s.snapStrength.toDouble())
        put("hysteresisSemis", s.hysteresisSemis.toDouble())
        put("glideTimeMs", s.glideTimeMs.toDouble())
        put("roundRateHz", s.roundRateHz.toDouble())
        put("velocityMode", s.velocityMode.id)
        put("fixedVelocity", s.fixedVelocity)
        put("cc74Mode", s.cc74Mode.id)
        put("fingerAftertouch", s.fingerAftertouch)
        put("sPenAftertouch", s.sPenAftertouch)
        put("mpeEnabled", s.mpeEnabled)
        put("stdChannel", s.stdChannel)
        put("maxVoices", s.maxVoices)
        put("mpeBendRange", s.mpeBendRange.toDouble())
        put("stdBendRange", s.stdBendRange.toDouble())
        put("masterWhammyRange", s.masterWhammyRange.toDouble())
        put("addWhammyToMembers", s.addWhammyToMembers)
    }

    private fun jsonToState(o: JSONObject): InstrumentState {
        val ivArr = o.optJSONArray("rowIntervals")
        val intervals = IntArray(8) { 5 }
        if (ivArr != null) {
            for (i in 0 until minOf(8, ivArr.length())) intervals[i] = ivArr.optInt(i, 5)
        }
        return sanitizeState(
            InstrumentState(
                surfaceMode = SurfaceMode.fromId(o.optInt("surfaceMode", 0)),
                numRows = o.optInt("numRows", 6),
                numCols = o.optInt("numCols", 13),
                tuningId = o.optString("tuningId", TuningPreset.ALL_FOURTHS.id),
                baseOriginMidi = o.optInt("baseOriginMidi", 35),
                octave = o.optInt("octave", 1),
                autoOctave = o.optBoolean("autoOctave", true),
                transpose = o.optInt("transpose", 0),
                rowIntervals = intervals,
                gridHorizStep = o.optInt("gridHorizStep", 1),
                gridVertStep = o.optInt("gridVertStep", 5),
                invertX = o.optBoolean("invertX", false),
                invertY = o.optBoolean("invertY", false),
                crossStringLegato = o.optBoolean("crossStringLegato", false),
                hideOutOfScaleLabels = o.optBoolean("hideOutOfScaleLabels", true),
                rootPitchClass = o.optInt("rootPitchClass", 0),
                scaleId = o.optInt("scaleId", ScalePreset.MAJOR.id),
                scaleLock = o.optBoolean("scaleLock", true),
                customScaleMask = o.optInt("customScaleMask", 0x0FFF),
                microtonalId = o.optString("microtonalId", MicrotonalPreset.EQUAL_12TET.id),
                articulation = ArticulationMode.fromId(o.optInt("articulation", ArticulationMode.SLIDE.id)),
                vibratoEnabled = o.optBoolean("vibratoEnabled", true),
                vibratoDepth = o.optDouble("vibratoDepth", 1.0).toFloat(),
                snapThreshold = o.optDouble("snapThreshold", 0.38).toFloat(),
                snapStrength = o.optDouble("snapStrength", 0.88).toFloat(),
                hysteresisSemis = o.optDouble("hysteresisSemis", 0.14).toFloat(),
                glideTimeMs = o.optDouble("glideTimeMs", 24.0).toFloat(),
                roundRateHz = o.optDouble("roundRateHz", 7.0).toFloat(),
                velocityMode = VelocityMode.fromId(o.optInt("velocityMode", 0)),
                fixedVelocity = o.optInt("fixedVelocity", 105),
                cc74Mode = Cc74Mode.fromId(o.optInt("cc74Mode", 0)),
                fingerAftertouch = o.optBoolean("fingerAftertouch", false),
                sPenAftertouch = o.optBoolean("sPenAftertouch", true),
                mpeEnabled = o.optBoolean("mpeEnabled", true),
                stdChannel = o.optInt("stdChannel", 0),
                maxVoices = o.optInt("maxVoices", 15),
                mpeBendRange = o.optDouble("mpeBendRange", 48.0).toFloat(),
                stdBendRange = o.optDouble("stdBendRange", 2.0).toFloat(),
                masterWhammyRange = o.optDouble("masterWhammyRange", 12.0).toFloat(),
                addWhammyToMembers = o.optBoolean("addWhammyToMembers", false)
            )
        )
    }

    companion object {
        fun sanitizeState(s: InstrumentState): InstrumentState {
            fun cleanFloat(v: Float, lo: Float, hi: Float, def: Float): Float {
                return if (v.isFinite()) v.coerceIn(lo, hi) else def
            }
            val iv = IntArray(8) { idx -> (s.rowIntervals.getOrElse(idx) { 5 }).coerceIn(1, 12) }
            return s.copy(
                numRows = s.numRows.coerceIn(2, 10),
                numCols = s.numCols.coerceIn(6, 25),
                baseOriginMidi = s.baseOriginMidi.coerceIn(12, 72),
                octave = s.octave.coerceIn(-3, 5),
                transpose = s.transpose.coerceIn(-12, 12),
                rowIntervals = iv,
                gridHorizStep = s.gridHorizStep.coerceIn(1, 5),
                gridVertStep = s.gridVertStep.coerceIn(1, 12),
                rootPitchClass = ((s.rootPitchClass % 12) + 12) % 12,
                scaleId = ScalePreset.fromId(s.scaleId).id,
                customScaleMask = (s.customScaleMask and 0x0FFF) or 0x0001,
                microtonalId = MicrotonalPreset.fromId(s.microtonalId).id,
                vibratoDepth = cleanFloat(s.vibratoDepth, 0.1f, 2.5f, 1.0f),
                snapThreshold = cleanFloat(s.snapThreshold, 0.05f, 0.50f, 0.38f),
                snapStrength = cleanFloat(s.snapStrength, 0.0f, 1.0f, 0.88f),
                hysteresisSemis = cleanFloat(s.hysteresisSemis, 0.01f, 0.40f, 0.14f),
                glideTimeMs = cleanFloat(s.glideTimeMs, 0.0f, 70.0f, 24.0f),
                roundRateHz = cleanFloat(s.roundRateHz, 2.0f, 20.0f, 7.0f),
                fixedVelocity = s.fixedVelocity.coerceIn(1, 127),
                stdChannel = s.stdChannel.coerceIn(0, 15),
                maxVoices = s.maxVoices.coerceIn(1, 15),
                mpeBendRange = cleanFloat(s.mpeBendRange, 1.0f, 96.0f, 48.0f),
                stdBendRange = cleanFloat(s.stdBendRange, 1.0f, 96.0f, 2.0f),
                masterWhammyRange = cleanFloat(s.masterWhammyRange, 1.0f, 96.0f, 12.0f)
            )
        }

        fun builtInPresets(): List<InstrumentPreset> = listOf(
            InstrumentPreset(
                "fourths_mpe",
                "4ths Fretboard MPE",
                InstrumentState(
                    surfaceMode = SurfaceMode.FRETBOARD,
                    tuningId = TuningPreset.ALL_FOURTHS.id,
                    baseOriginMidi = 35,
                    rowIntervals = TuningPreset.ALL_FOURTHS.rowIntervals.copyOf(),
                    octave = 1,
                    rootPitchClass = 0,
                    scaleId = ScalePreset.MAJOR.id,
                    articulation = ArticulationMode.SLIDE,
                    mpeEnabled = true,
                    mpeBendRange = 48f
                )
            ),
            InstrumentPreset(
                "std_guitar_mpe",
                "Standard Guitar MPE",
                InstrumentState(
                    surfaceMode = SurfaceMode.FRETBOARD,
                    tuningId = TuningPreset.STANDARD_GUITAR.id,
                    baseOriginMidi = 28,
                    rowIntervals = TuningPreset.STANDARD_GUITAR.rowIntervals.copyOf(),
                    octave = 1,
                    rootPitchClass = 4, // E
                    scaleId = ScalePreset.NATURAL_MINOR.id,
                    articulation = ArticulationMode.ROUND,
                    mpeEnabled = true,
                    mpeBendRange = 48f
                )
            ),
            InstrumentPreset(
                "fretless_pent",
                "Fretless Pentatonic Lead",
                InstrumentState(
                    surfaceMode = SurfaceMode.FRETBOARD,
                    tuningId = TuningPreset.ALL_FOURTHS.id,
                    baseOriginMidi = 35,
                    rowIntervals = TuningPreset.ALL_FOURTHS.rowIntervals.copyOf(),
                    octave = 1,
                    rootPitchClass = 0,
                    scaleId = ScalePreset.PENTATONIC_MINOR.id,
                    articulation = ArticulationMode.SLIDE,
                    mpeEnabled = true,
                    mpeBendRange = 48f
                )
            ),
            InstrumentPreset(
                "raga_yaman",
                "Raga Yaman (Shruti Slide)",
                InstrumentState(
                    surfaceMode = SurfaceMode.FRETBOARD,
                    tuningId = TuningPreset.ALL_FOURTHS.id,
                    baseOriginMidi = 35,
                    rowIntervals = TuningPreset.ALL_FOURTHS.rowIntervals.copyOf(),
                    octave = 1,
                    rootPitchClass = 0,
                    scaleId = ScalePreset.RAGA_YAMAN.id,
                    microtonalId = MicrotonalPreset.INDIAN_SHRUTI.id,
                    articulation = ArticulationMode.SLIDE,
                    mpeEnabled = true,
                    mpeBendRange = 48f
                )
            ),
            InstrumentPreset(
                "raga_bhairav",
                "Raga Bhairav (Shruti)",
                InstrumentState(
                    surfaceMode = SurfaceMode.FRETBOARD,
                    tuningId = TuningPreset.ALL_FOURTHS.id,
                    baseOriginMidi = 35,
                    rowIntervals = TuningPreset.ALL_FOURTHS.rowIntervals.copyOf(),
                    octave = 1,
                    rootPitchClass = 0,
                    scaleId = ScalePreset.RAGA_BHAIRAV.id,
                    microtonalId = MicrotonalPreset.INDIAN_SHRUTI.id,
                    articulation = ArticulationMode.SLIDE,
                    mpeEnabled = true
                )
            ),
            InstrumentPreset(
                "raga_bhairavi",
                "Raga Bhairavi (Fretless)",
                InstrumentState(
                    surfaceMode = SurfaceMode.FRETBOARD,
                    tuningId = TuningPreset.ALL_FOURTHS.id,
                    baseOriginMidi = 35,
                    rowIntervals = TuningPreset.ALL_FOURTHS.rowIntervals.copyOf(),
                    octave = 1,
                    rootPitchClass = 0,
                    scaleId = ScalePreset.RAGA_BHAIRAVI.id,
                    microtonalId = MicrotonalPreset.INDIAN_SHRUTI.id,
                    articulation = ArticulationMode.SLIDE,
                    mpeEnabled = true
                )
            ),
            InstrumentPreset(
                "raga_todi",
                "Raga Todi (Fretless)",
                InstrumentState(
                    surfaceMode = SurfaceMode.FRETBOARD,
                    tuningId = TuningPreset.ALL_FOURTHS.id,
                    baseOriginMidi = 35,
                    rowIntervals = TuningPreset.ALL_FOURTHS.rowIntervals.copyOf(),
                    octave = 1,
                    rootPitchClass = 0,
                    scaleId = ScalePreset.RAGA_TODI.id,
                    microtonalId = MicrotonalPreset.INDIAN_SHRUTI.id,
                    articulation = ArticulationMode.SLIDE,
                    mpeEnabled = true
                )
            ),
            InstrumentPreset(
                "drop_d_shred",
                "Drop D Shred MPE",
                InstrumentState(
                    surfaceMode = SurfaceMode.FRETBOARD,
                    tuningId = TuningPreset.DROP_D.id,
                    baseOriginMidi = 26,
                    rowIntervals = TuningPreset.DROP_D.rowIntervals.copyOf(),
                    octave = 1,
                    rootPitchClass = 2, // D
                    scaleId = ScalePreset.DORIAN.id,
                    articulation = ArticulationMode.ROUND,
                    mpeEnabled = true
                )
            ),
            InstrumentPreset(
                "fifths_cello",
                "5ths Bowed Strings MPE",
                InstrumentState(
                    surfaceMode = SurfaceMode.FRETBOARD,
                    tuningId = TuningPreset.ALL_FIFTHS.id,
                    baseOriginMidi = 24,
                    rowIntervals = TuningPreset.ALL_FIFTHS.rowIntervals.copyOf(),
                    numRows = 4,
                    octave = 1,
                    rootPitchClass = 0,
                    scaleId = ScalePreset.MAJOR.id,
                    articulation = ArticulationMode.SLIDE,
                    mpeEnabled = true
                )
            ),
            InstrumentPreset(
                "piano_mpe",
                "Expressive Piano MPE",
                InstrumentState(
                    surfaceMode = SurfaceMode.PIANO,
                    numCols = 14,
                    octave = 1,
                    rootPitchClass = 0,
                    scaleId = ScalePreset.MAJOR.id,
                    scaleLock = false,
                    articulation = ArticulationMode.ROUND,
                    mpeEnabled = true
                )
            ),
            InstrumentPreset(
                "linn_grid",
                "Isomorphic Grid (8x16)",
                InstrumentState(
                    surfaceMode = SurfaceMode.ISOMORPHIC_GRID,
                    numRows = 8,
                    numCols = 16,
                    gridHorizStep = 1,
                    gridVertStep = 5,
                    octave = 0,
                    rootPitchClass = 0,
                    scaleId = ScalePreset.MAJOR.id,
                    articulation = ArticulationMode.ROUND,
                    mpeEnabled = true
                )
            ),
            InstrumentPreset(
                "std_midi_synth",
                "Standard MIDI (No MPE)",
                InstrumentState(
                    surfaceMode = SurfaceMode.FRETBOARD,
                    tuningId = TuningPreset.ALL_FOURTHS.id,
                    baseOriginMidi = 35,
                    rowIntervals = TuningPreset.ALL_FOURTHS.rowIntervals.copyOf(),
                    octave = 1,
                    rootPitchClass = 0,
                    scaleId = ScalePreset.MAJOR.id,
                    articulation = ArticulationMode.SNAP,
                    mpeEnabled = false,
                    stdBendRange = 2f
                )
            )
        )
    }
}
