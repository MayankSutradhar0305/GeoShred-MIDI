package com.geoshred.midi.engine

enum class SurfaceMode(val id: Int, val label: String) {
    FRETBOARD(0, "Fretboard"),
    PIANO(1, "Piano"),
    ISOMORPHIC_GRID(2, "Isomorphic Grid");

    companion object {
        fun fromId(id: Int): SurfaceMode = entries.firstOrNull { it.id == id } ?: FRETBOARD
    }
}

enum class ArticulationMode(val id: Int, val label: String, val subtitle: String) {
    SNAP(0, "Snap", "Discrete Keys"),
    ROUND(1, "Round", "Pitch Rounding"),
    SLIDE(2, "Slide", "Fretless Slide");

    companion object {
        fun fromId(id: Int): ArticulationMode = entries.firstOrNull { it.id == id } ?: SLIDE
    }
}

enum class VelocityMode(val id: Int, val label: String) {
    HYBRID(0, "Touch Hybrid"),
    VERTICAL_Y(1, "Pad Vertical Y"),
    FIXED(2, "Fixed Velocity");

    companion object {
        fun fromId(id: Int): VelocityMode = entries.firstOrNull { it.id == id } ?: HYBRID
    }
}

enum class Cc74Mode(val id: Int, val label: String) {
    ROW_POSITION(0, "Row Position (0-127)"),
    RELATIVE(1, "Relative Y Slide");

    companion object {
        fun fromId(id: Int): Cc74Mode = entries.firstOrNull { it.id == id } ?: ROW_POSITION
    }
}

enum class ScalePreset(val id: Int, val displayName: String, val category: String, val mask: Int) {
    MAJOR(0, "Major", "Western", 0b101010110101),
    NATURAL_MINOR(1, "Natural Minor", "Western", 0b010110101101),
    HARMONIC_MINOR(2, "Harmonic Minor", "Western", 0b100110101101),
    MELODIC_MINOR(3, "Melodic Minor", "Western", 0b101010101101),
    DORIAN(4, "Dorian", "Western", 0b011010101101),
    PHRYGIAN(5, "Phrygian", "Western", 0b010110101011),
    LYDIAN(6, "Lydian", "Western", 0b101011010101),
    MIXOLYDIAN(7, "Mixolydian", "Western", 0b011010110101),
    LOCRIAN(8, "Locrian", "Western", 0b010101101011),
    PENTATONIC_MAJOR(9, "Major Pent", "Pentatonic", 0b001010010101),
    PENTATONIC_MINOR(10, "Minor Pent", "Pentatonic", 0b010010101001),
    BLUES(11, "Blues", "Pentatonic", 0b010011101001),
    WHOLE_TONE(12, "Whole Tone", "Symmetric", 0b010101010101),
    DIMINISHED_HW(13, "Diminished", "Symmetric", 0b011011011011),
    CHROMATIC(14, "Chromatic", "All Notes", 0b111111111111),
    RAGA_BILAWAL(15, "Raga Bilawal", "Indian Raga", 0b101010110101),
    RAGA_KHAMAJ(16, "Raga Khamaj", "Indian Raga", 0b111010110101),
    RAGA_KAFI(17, "Raga Kafi", "Indian Raga", 0b011010101101),
    RAGA_ASAVARI(18, "Raga Asavari", "Indian Raga", 0b010110101101),
    RAGA_BHAIRAVI(19, "Raga Bhairavi", "Indian Raga", 0b010110101011),
    RAGA_BHAIRAV(20, "Raga Bhairav", "Indian Raga", 0b100110110011),
    RAGA_YAMAN(21, "Raga Yaman", "Indian Raga", 0b101011010101),
    RAGA_TODI(22, "Raga Todi", "Indian Raga", 0b100111001011),
    RAGA_MARWA(23, "Raga Marwa", "Indian Raga", 0b101011010011),
    CUSTOM(24, "Custom Scale", "Custom", 0b111111111111);

    companion object {
        fun fromId(id: Int): ScalePreset = entries.firstOrNull { it.id == id } ?: MAJOR
    }
}

enum class TuningPreset(
    val id: String,
    val displayName: String,
    val baseOriginMidi: Int,
    val rowIntervals: IntArray
) {
    ALL_FOURTHS("fourths", "All Fourths (GeoShred)", 35, intArrayOf(5, 5, 5, 5, 5, 5, 5, 5)),
    STANDARD_GUITAR("std_guitar", "Standard Guitar (E-A-D-G-B-E)", 28, intArrayOf(5, 5, 5, 4, 5, 5, 5, 5)),
    DROP_D("drop_d", "Drop D Guitar (D-A-D-G-B-E)", 26, intArrayOf(7, 5, 5, 4, 5, 5, 5, 5)),
    OPEN_G("open_g", "Open G (D-G-D-G-B-D)", 26, intArrayOf(5, 7, 5, 4, 3, 5, 5, 5)),
    ALL_FIFTHS("fifths", "All Fifths (Cello / Mandolin)", 24, intArrayOf(7, 7, 7, 7, 7, 7, 7, 7)),
    MAJOR_THIRDS("thirds", "Major Thirds", 36, intArrayOf(4, 4, 4, 4, 4, 4, 4, 4));

    companion object {
        fun fromId(id: String): TuningPreset = entries.firstOrNull { it.id == id } ?: ALL_FOURTHS
    }
}

enum class MicrotonalPreset(val id: String, val displayName: String, val cents: FloatArray) {
    EQUAL_12TET("12tet", "12-TET Equal", FloatArray(12) { 0f }),
    JUST_INTONATION(
        "just",
        "Just Intonation (5-Limit)",
        floatArrayOf(0f, 11.7f, 3.9f, 15.6f, -13.7f, -2.0f, -9.8f, 2.0f, 13.7f, -15.6f, 17.6f, -11.7f)
    ),
    INDIAN_SHRUTI(
        "shruti",
        "Indian Shruti Intonation",
        floatArrayOf(0f, -10f, 4f, -6f, -14f, -2f, -12f, 2f, -14f, -16f, 16f, -12f)
    );

    companion object {
        fun fromId(id: String): MicrotonalPreset = entries.firstOrNull { it.id == id } ?: EQUAL_12TET
    }
}

data class InstrumentState(
    val surfaceMode: SurfaceMode = SurfaceMode.FRETBOARD,
    val numRows: Int = 6,
    val numCols: Int = 13,
    val tuningId: String = TuningPreset.ALL_FOURTHS.id,
    val baseOriginMidi: Int = 35,
    val octave: Int = 1,
    val autoOctave: Boolean = true,
    val transpose: Int = 0,
    val rowIntervals: IntArray = intArrayOf(5, 5, 5, 5, 5, 5, 5, 5),
    val gridHorizStep: Int = 1,
    val gridVertStep: Int = 5,
    val invertX: Boolean = false,
    val invertY: Boolean = false,
    val crossStringLegato: Boolean = false,
    val hideOutOfScaleLabels: Boolean = true,

    val rootPitchClass: Int = 0, // 0 = C
    val scaleId: Int = ScalePreset.MAJOR.id,
    val scaleLock: Boolean = true,
    val customScaleMask: Int = 0x0FFF,
    val microtonalId: String = MicrotonalPreset.EQUAL_12TET.id,

    val articulation: ArticulationMode = ArticulationMode.SLIDE,
    val vibratoEnabled: Boolean = true,
    val vibratoDepth: Float = 1.0f,
    val snapThreshold: Float = 0.38f,
    val snapStrength: Float = 0.88f,
    val hysteresisSemis: Float = 0.14f,
    val glideTimeMs: Float = 24.0f,
    val roundRateHz: Float = 7.0f,

    val velocityMode: VelocityMode = VelocityMode.HYBRID,
    val fixedVelocity: Int = 105,
    val cc74Mode: Cc74Mode = Cc74Mode.ROW_POSITION,
    val fingerAftertouch: Boolean = false,
    val sPenAftertouch: Boolean = true,

    val mpeEnabled: Boolean = true,
    val stdChannel: Int = 0,
    val maxVoices: Int = 15,
    val mpeBendRange: Float = 48f,
    val stdBendRange: Float = 2f,
    val masterWhammyRange: Float = 12f,
    val addWhammyToMembers: Boolean = false
) {
    fun getNoteLabel(midiNote: Int): String {
        val names = NOTE_NAMES
        val pc = ((midiNote % 12) + 12) % 12
        return names[pc]
    }

    fun isNoteInScale(midiNote: Int): Boolean {
        val mask = if (scaleId == ScalePreset.CUSTOM.id) customScaleMask else ScalePreset.fromId(scaleId).mask
        val step = (((midiNote - rootPitchClass) % 12) + 12) % 12
        return (mask and (1 shl step)) != 0
    }

    fun isRootNote(midiNote: Int): Boolean {
        val pc = ((midiNote % 12) + 12) % 12
        return pc == ((rootPitchClass % 12) + 12) % 12
    }

    fun getRowBaseMidi(row: Int): Int {
        var base = baseOriginMidi + octave * 12 + transpose
        if (surfaceMode == SurfaceMode.ISOMORPHIC_GRID) {
            return base + row * gridVertStep
        }
        for (r in 0 until row.coerceIn(0, 8)) {
            base += rowIntervals[r.coerceAtMost(7)]
        }
        return base
    }

    companion object {
        val NOTE_NAMES = arrayOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")
    }
}

data class InstrumentPreset(
    val id: String,
    val name: String,
    val state: InstrumentState,
    val isBuiltIn: Boolean = true
)
