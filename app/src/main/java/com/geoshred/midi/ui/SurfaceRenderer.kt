package com.geoshred.midi.ui

import android.graphics.*
import com.geoshred.midi.engine.InstrumentState
import com.geoshred.midi.engine.SurfaceMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class SurfaceRenderer {

    private class ReleaseTrail {
        var active = false
        var pointerId = -1
        var touchX = 0f
        var touchY = 0f
        var pitchX = 0f
        var rowY = 0f
        var alpha = 0f
        var expand = 0f
        var hasRect = false
        val rect = RectF()
        var cornerR = 12f
    }

    // AMOLED pure-deep-black background & vibrant Super AMOLED accents for Tab S4
    private val bgPaint = Paint().apply { color = Color.parseColor("#040608") }
    private val fretLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#181E26")
        strokeWidth = 2f
    }

    private val padFillDim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0C1015") }
    private val padFillScale = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111820") }
    private val padFillRoot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1A1511") }
    private val padFillActive = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#66207A8C") }
    private val padActiveGlowBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.parseColor("#47F024")
    }
    private val trailPadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.parseColor("#00E5FF")
    }
    private val trailRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.6f
        color = Color.parseColor("#45FF1A")
    }

    private val borderRootPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
        color = Color.parseColor("#FF8C1A")
    }
    private val borderScalePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.6f
        color = Color.parseColor("#00D4FF")
    }
    private val borderDimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f
        color = Color.parseColor("#222933")
    }

    private val ringRootPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = Color.parseColor("#5CFF8C1A")
    }
    private val ringScalePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = Color.parseColor("#4A00D4FF")
    }
    private val ringDimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
        color = Color.parseColor("#223B4553")
    }

    private val stringBasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.8f
        color = Color.parseColor("#7D8896")
    }
    private val stringHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7f
        color = Color.parseColor("#5500E5FF")
    }
    private val stringGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.8f
        color = Color.parseColor("#B5F8FF")
    }
    private val glideStreakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 6f
        color = Color.parseColor("#AA39FF14")
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val dimTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5A6575")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }

    private val activeGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#4E39E61C")
    }
    private val cursorDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#45FF1A")
    }
    private val cursorRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.parseColor("#FFFFFFFF")
    }
    private val cursorCenterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#042206")
    }
    private val hoverReticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f
        color = Color.parseColor("#AA00E5FF")
    }

    // Piano paints
    private val whiteKeyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#DCE3EC") }
    private val whiteKeyScalePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E9F8FD") }
    private val whiteKeyRootPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFE8D1") }
    private val whiteKeyBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.parseColor("#28303B")
    }
    private val blackKeyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#14181E") }
    private val blackKeyBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f
        color = Color.parseColor("#3A4452")
    }

    private val padRect = RectF()
    private val stringPath = Path()
    private var animPhase = 0f

    // Pre-allocated zero-GC animation pools
    private val prevPointers = Array(16) { ReleaseTrail() }
    private val releaseTrails = Array(16) { ReleaseTrail() }

    // Cached static geometry layers (massive GPU/CPU reduction on Adreno 540 / Snapdragon 835)
    private var staticPadsBitmap: Bitmap? = null
    private var staticLabelsBitmap: Bitmap? = null
    private var cachedW = 0
    private var cachedH = 0
    private var cachedKey = 0L

    fun hasActiveAnimations(): Boolean {
        for (t in releaseTrails) {
            if (t.active && t.alpha > 0.02f) return true
        }
        return false
    }

    fun release() {
        staticPadsBitmap?.recycle()
        staticPadsBitmap = null
        staticLabelsBitmap?.recycle()
        staticLabelsBitmap = null
        cachedW = 0
        cachedH = 0
        cachedKey = 0L
        for (p in prevPointers) p.active = false
        for (t in releaseTrails) t.active = false
    }

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        state: InstrumentState,
        snapInts: IntArray,
        snapFloats: FloatArray,
        dtSec: Float,
        hoverActive: Boolean,
        hoverX: Float,
        hoverY: Float
    ) {
        if (width <= 4f || height <= 4f) return
        animPhase += dtSec * 52f
        val iw = width.toInt().coerceAtLeast(1)
        val ih = height.toInt().coerceAtLeast(1)
        ensureStaticCache(iw, ih, state)

        when (state.surfaceMode) {
            SurfaceMode.FRETBOARD -> drawFretboardFast(canvas, width, height, state, snapInts, snapFloats, dtSec, drawStrings = true)
            SurfaceMode.ISOMORPHIC_GRID -> drawFretboardFast(canvas, width, height, state, snapInts, snapFloats, dtSec, drawStrings = false)
            SurfaceMode.PIANO -> drawPianoFast(canvas, width, height, state, snapInts, snapFloats, dtSec)
        }

        // Galaxy Tab S4 S Pen hover preview reticle (zero audio/MIDI impact until tip touches)
        if (hoverActive) {
            val rad = min(width, height) * 0.030f
            canvas.drawCircle(hoverX, hoverY, rad, hoverReticlePaint)
            canvas.drawLine(hoverX - rad * 1.4f, hoverY, hoverX + rad * 1.4f, hoverY, hoverReticlePaint)
            canvas.drawLine(hoverX, hoverY - rad * 1.4f, hoverX, hoverY + rad * 1.4f, hoverReticlePaint)
        }
    }

    private fun computeStateKey(state: InstrumentState): Long {
        var h = 17L
        h = h * 31L + state.surfaceMode.id
        h = h * 31L + state.numRows
        h = h * 31L + state.numCols
        h = h * 31L + state.baseOriginMidi
        h = h * 31L + state.octave
        h = h * 31L + state.transpose
        h = h * 31L + state.rowIntervals.contentHashCode()
        h = h * 31L + state.gridHorizStep
        h = h * 31L + state.gridVertStep
        h = h * 31L + (if (state.invertX) 1 else 0)
        h = h * 31L + (if (state.invertY) 1 else 0)
        h = h * 31L + (if (state.hideOutOfScaleLabels) 1 else 0)
        h = h * 31L + state.rootPitchClass
        h = h * 31L + state.scaleId
        h = h * 31L + state.customScaleMask
        return h
    }

    private fun ensureStaticCache(iw: Int, ih: Int, state: InstrumentState) {
        val key = computeStateKey(state)
        if (staticPadsBitmap != null && cachedW == iw && cachedH == ih && cachedKey == key) {
            return
        }
        cachedW = iw
        cachedH = ih
        cachedKey = key

        if (staticPadsBitmap == null || staticPadsBitmap?.width != iw || staticPadsBitmap?.height != ih) {
            staticPadsBitmap?.recycle()
            staticPadsBitmap = Bitmap.createBitmap(iw, ih, Bitmap.Config.RGB_565)
        }
        if (state.surfaceMode != SurfaceMode.PIANO) {
            if (staticLabelsBitmap == null || staticLabelsBitmap?.width != iw || staticLabelsBitmap?.height != ih) {
                staticLabelsBitmap?.recycle()
                staticLabelsBitmap = Bitmap.createBitmap(iw, ih, Bitmap.Config.ARGB_8888)
            }
        } else {
            staticLabelsBitmap?.recycle()
            staticLabelsBitmap = null
        }

        val padCanvas = Canvas(staticPadsBitmap!!)
        val w = iw.toFloat()
        val h = ih.toFloat()
        padCanvas.drawRect(0f, 0f, w, h, bgPaint)

        if (state.surfaceMode == SurfaceMode.PIANO) {
            renderStaticPiano(padCanvas, w, h, state)
        } else {
            val labelCanvas = Canvas(staticLabelsBitmap!!)
            labelCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            renderStaticFretboard(padCanvas, labelCanvas, w, h, state)
        }
    }

    private fun renderStaticFretboard(padCanvas: Canvas, labelCanvas: Canvas, width: Float, height: Float, state: InstrumentState) {
        val rows = state.numRows.coerceIn(2, 10)
        val cols = state.numCols.coerceIn(6, 25)
        val rowH = height / rows
        val colW = width / cols

        val padMarginX = max(3f, colW * 0.045f)
        val padMarginY = max(3f, rowH * 0.06f)
        val cornerR = min(colW, rowH) * 0.11f
        val step = if (state.surfaceMode == SurfaceMode.ISOMORPHIC_GRID) state.gridHorizStep else 1

        textPaint.textSize = min(colW, rowH) * 0.30f
        dimTextPaint.textSize = min(colW, rowH) * 0.23f
        val hubRadius = min(colW, rowH) * 0.225f

        for (c in 1 until cols) {
            val fx = c * colW
            padCanvas.drawLine(fx, 0f, fx, height, fretLinePaint)
        }

        for (r in 0 until rows) {
            val visualRow = if (state.invertY) r else (rows - 1 - r)
            val top = visualRow * rowH
            val cy = top + rowH * 0.5f
            val baseMidi = state.getRowBaseMidi(r)

            for (c in 0 until cols) {
                val visualCol = if (state.invertX) (cols - 1 - c) else c
                val left = visualCol * colW
                val cx = left + colW * 0.5f
                val midiNote = baseMidi + c * step
                val isRoot = state.isRootNote(midiNote)
                val inScale = state.isNoteInScale(midiNote)

                padRect.set(
                    left + padMarginX,
                    top + padMarginY,
                    left + colW - padMarginX,
                    top + rowH - padMarginY
                )

                val fill = when {
                    isRoot -> padFillRoot
                    inScale -> padFillScale
                    else -> padFillDim
                }
                val border = when {
                    isRoot -> borderRootPaint
                    inScale -> borderScalePaint
                    else -> borderDimPaint
                }
                val ring = when {
                    isRoot -> ringRootPaint
                    inScale -> ringScalePaint
                    else -> ringDimPaint
                }

                padCanvas.drawRoundRect(padRect, cornerR, cornerR, fill)
                val maxR = min(padRect.width(), padRect.height()) * 0.38f
                padCanvas.drawCircle(cx, cy, maxR, ring)
                padCanvas.drawCircle(cx, cy, maxR * 0.65f, ring)
                padCanvas.drawRoundRect(padRect, cornerR, cornerR, border)

                if (inScale || isRoot) {
                    val inset = min(padRect.width(), padRect.height()) * 0.09f
                    val rivetR = min(padRect.width(), padRect.height()) * 0.022f
                    padCanvas.drawCircle(padRect.left + inset, padRect.top + inset, rivetR, ring)
                    padCanvas.drawCircle(padRect.right - inset, padRect.top + inset, rivetR, ring)
                    padCanvas.drawCircle(padRect.left + inset, padRect.bottom - inset, rivetR, ring)
                    padCanvas.drawCircle(padRect.right - inset, padRect.bottom - inset, rivetR, ring)
                }

                if (isRoot || inScale || !state.hideOutOfScaleLabels) {
                    val label = state.getNoteLabel(midiNote)
                    val textY = cy - (textPaint.descent() + textPaint.ascent()) * 0.5f
                    if (isRoot || inScale) {
                        labelCanvas.drawCircle(cx, cy, hubRadius, if (isRoot) padFillRoot else padFillScale)
                        labelCanvas.drawText(label, cx, textY, textPaint)
                    } else {
                        labelCanvas.drawCircle(cx, cy, hubRadius * 0.85f, padFillDim)
                        labelCanvas.drawText(label, cx, textY, dimTextPaint)
                    }
                }
            }
        }
    }

    private fun renderStaticPiano(canvas: Canvas, width: Float, height: Float, state: InstrumentState) {
        val numWhite = state.numCols.coerceIn(10, 22)
        val whiteW = width / numWhite
        val baseC = 36 + state.octave * 12 + state.transpose
        val whiteOffsets = intArrayOf(0, 2, 4, 5, 7, 9, 11)
        val hasBlackAfter = booleanArrayOf(true, true, false, true, true, true, false)

        for (w in 0 until numWhite) {
            val midi = baseC + (w / 7) * 12 + whiteOffsets[w % 7]
            val isRoot = state.isRootNote(midi)
            val inScale = state.isNoteInScale(midi)
            val left = w * whiteW
            padRect.set(left + 1.5f, 2f, left + whiteW - 1.5f, height - 2f)

            val fill = when {
                isRoot -> whiteKeyRootPaint
                inScale -> whiteKeyScalePaint
                else -> whiteKeyPaint
            }
            canvas.drawRoundRect(padRect, 8f, 8f, fill)
            canvas.drawRoundRect(padRect, 8f, 8f, whiteKeyBorder)

            if (isRoot) {
                canvas.drawCircle(left + whiteW * 0.5f, height - 48f, 8f, borderRootPaint)
            } else if (inScale) {
                canvas.drawCircle(left + whiteW * 0.5f, height - 48f, 6f, borderScalePaint)
            }
            dimTextPaint.textSize = min(whiteW * 0.28f, 24f)
            dimTextPaint.color = Color.parseColor("#1E293B")
            canvas.drawText(state.getNoteLabel(midi), left + whiteW * 0.5f, height - 16f, dimTextPaint)
        }

        val blackH = height * 0.62f
        val blackHalfW = whiteW * 0.30f
        for (b in 0 until numWhite - 1) {
            val deg = b % 7
            if (!hasBlackAfter[deg]) continue
            val midi = baseC + (b / 7) * 12 + whiteOffsets[deg] + 1
            val isRoot = state.isRootNote(midi)
            val inScale = state.isNoteInScale(midi)
            val cx = (b + 1) * whiteW
            padRect.set(cx - blackHalfW, 2f, cx + blackHalfW, blackH)

            canvas.drawRoundRect(padRect, 7f, 7f, blackKeyPaint)
            val bBorder = when {
                isRoot -> borderRootPaint
                inScale -> borderScalePaint
                else -> blackKeyBorder
            }
            canvas.drawRoundRect(padRect, 7f, 7f, bBorder)
            if (isRoot || inScale) {
                textPaint.textSize = min(blackHalfW * 0.72f, 20f)
                canvas.drawText(state.getNoteLabel(midi), cx, blackH - 22f, textPaint)
            }
        }
        dimTextPaint.color = Color.parseColor("#5A6575")
    }

    private fun updateAndDrawReleaseTrails(
        canvas: Canvas,
        snapInts: IntArray,
        activeCount: Int,
        baseRadius: Float,
        dtSec: Float
    ) {
        // Detect released pointers since previous frame -> spawn silky ease-out trails
        for (p in prevPointers) {
            if (!p.active) continue
            var stillActive = false
            for (i in 0 until activeCount) {
                if (snapInts[3 + i * 4] == p.pointerId) {
                    stillActive = true
                    break
                }
            }
            if (!stillActive) {
                spawnTrailFrom(p)
                p.active = false
            }
        }

        val decay = exp(-dtSec * 15f)
        for (t in releaseTrails) {
            if (!t.active) continue
            t.alpha *= decay
            t.expand += dtSec * 4.2f
            if (t.alpha < 0.02f) {
                t.active = false
                continue
            }
            val aInt = (t.alpha * 220f).toInt().coerceIn(0, 255)
            if (t.hasRect) {
                trailPadPaint.alpha = aInt
                canvas.drawRoundRect(t.rect, t.cornerR, t.cornerR, trailPadPaint)
            }
            trailRingPaint.alpha = aInt
            canvas.drawCircle(t.pitchX, t.rowY, baseRadius * (0.28f + t.expand * 0.14f), trailRingPaint)
        }
    }

    private fun spawnTrailFrom(src: ReleaseTrail) {
        var targetSlot: ReleaseTrail? = null
        var minAlpha = 2f
        for (t in releaseTrails) {
            if (!t.active) {
                targetSlot = t
                break
            }
            if (t.alpha < minAlpha) {
                minAlpha = t.alpha
                targetSlot = t
            }
        }
        targetSlot?.let { dst ->
            dst.active = true
            dst.pointerId = src.pointerId
            dst.touchX = src.touchX
            dst.touchY = src.touchY
            dst.pitchX = src.pitchX
            dst.rowY = src.rowY
            dst.alpha = 1.0f
            dst.expand = 0f
            dst.hasRect = src.hasRect
            dst.rect.set(src.rect)
            dst.cornerR = src.cornerR
        }
    }

    private fun recordPrevPointer(
        slotIdx: Int,
        pointerId: Int,
        touchX: Float,
        touchY: Float,
        pitchX: Float,
        rowY: Float,
        hasRect: Boolean,
        rect: RectF,
        cornerR: Float
    ) {
        if (slotIdx !in 0 until 16) return
        val p = prevPointers[slotIdx]
        p.active = true
        p.pointerId = pointerId
        p.touchX = touchX
        p.touchY = touchY
        p.pitchX = pitchX
        p.rowY = rowY
        p.hasRect = hasRect
        if (hasRect) p.rect.set(rect)
        p.cornerR = cornerR
    }

    private fun drawFretboardFast(
        canvas: Canvas,
        width: Float,
        height: Float,
        state: InstrumentState,
        snapInts: IntArray,
        snapFloats: FloatArray,
        dtSec: Float,
        drawStrings: Boolean
    ) {
        staticPadsBitmap?.let { canvas.drawBitmap(it, 0f, 0f, null) }

        val rows = state.numRows.coerceIn(2, 10)
        val cols = state.numCols.coerceIn(6, 25)
        val rowH = height / rows
        val colW = width / cols
        val cellMin = min(colW, rowH)
        val padMarginX = max(3f, colW * 0.045f)
        val padMarginY = max(3f, rowH * 0.06f)
        val cornerR = cellMin * 0.11f
        val step = if (state.surfaceMode == SurfaceMode.ISOMORPHIC_GRID) state.gridHorizStep else 1
        val activeCount = snapInts[0].coerceIn(0, 16)

        updateAndDrawReleaseTrails(canvas, snapInts, activeCount, cellMin, dtSec)

        // Highlight actively touched cells (snappy 0ms attack)
        for (i in 0 until activeCount) {
            val baseI = 3 + i * 4
            val r = snapInts[baseI + 1].coerceIn(0, rows - 1)
            val targetMidi = snapInts[baseI + 2]
            val baseMidi = state.getRowBaseMidi(r)
            val diff = targetMidi - baseMidi
            if (step > 0 && diff % step == 0) {
                val c = diff / step
                if (c in 0 until cols) {
                    val visualRow = if (state.invertY) r else (rows - 1 - r)
                    val visualCol = if (state.invertX) (cols - 1 - c) else c
                    val left = visualCol * colW
                    val top = visualRow * rowH
                    padRect.set(
                        left + padMarginX,
                        top + padMarginY,
                        left + colW - padMarginX,
                        top + rowH - padMarginY
                    )
                    canvas.drawRoundRect(padRect, cornerR, cornerR, padFillActive)
                    canvas.drawRoundRect(padRect, cornerR, cornerR, padActiveGlowBorder)
                }
            }
        }

        // Draw dual-pass harmonic horizontal strings across rows
        if (drawStrings) {
            stringBasePaint.strokeWidth = max(2f, rowH * 0.020f)
            stringHaloPaint.strokeWidth = max(5f, rowH * 0.055f)
            stringGlowPaint.strokeWidth = max(2.2f, rowH * 0.020f)
            for (r in 0 until rows) {
                val visualRow = if (state.invertY) r else (rows - 1 - r)
                val cy = visualRow * rowH + rowH * 0.5f
                val energy = snapFloats[r.coerceAtMost(7)]
                if (energy > 0.015f) {
                    val amp = energy * min(rowH * 0.075f, 9f)
                    stringPath.reset()
                    stringPath.moveTo(0f, cy)
                    val segments = 28
                    for (s in 1..segments) {
                        val t = s.toFloat() / segments
                        val sx = t * width
                        val env = sin(t * PI).toFloat()
                        val wave = sin(animPhase + r * 1.4f + t * 14f) +
                            0.35f * sin(animPhase * 1.9f + r * 0.7f + t * 28f)
                        val sy = cy + wave * amp * env * 0.78f
                        stringPath.lineTo(sx, sy)
                    }
                    val alpha = (95 + (energy * 160).toInt()).coerceIn(0, 255)
                    stringHaloPaint.alpha = (alpha * 0.42f).toInt()
                    stringGlowPaint.alpha = alpha
                    canvas.drawPath(stringPath, stringHaloPaint)
                    canvas.drawPath(stringPath, stringGlowPaint)
                } else {
                    canvas.drawLine(0f, cy, width, cy, stringBasePaint)
                }
            }
        }

        // Blit crisp labels & hubs cleanly above resting strings
        staticLabelsBitmap?.let { canvas.drawBitmap(it, 0f, 0f, null) }

        // Draw live touch cursors, horizontal pitch-glide streaks, and edge-clamped badges
        val cursorR = cellMin * 0.115f
        val badgeTextSize = (cellMin * 0.19f).coerceIn(14f, 24f)
        for (i in 0 until activeCount) {
            val baseI = 3 + i * 4
            val baseF = 13 + i * 5
            val pointerId = snapInts[baseI + 0]
            val row = snapInts[baseI + 1].coerceIn(0, rows - 1)
            val targetMidi = snapInts[baseI + 2]
            val packed = snapInts[baseI + 3]
            val ch = (packed and 0xFF) + 1
            val cc74 = (packed ushr 8) and 0xFF
            val contCol = snapFloats[baseF + 0]
            val touchX = snapFloats[baseF + 2]
            val touchY = snapFloats[baseF + 3]

            val visualRow = if (state.invertY) row else (rows - 1 - row)
            val rowCenterY = visualRow * rowH + rowH * 0.5f
            val pitchX = if (state.invertX) (width - contCol * colW) else (contCol * colW)
            val clampedPitchX = pitchX.coerceIn(cursorR + 2f, width - cursorR - 2f)

            // Horizontal glide streak from target fret center to live pitch cursor
            val baseMidi = state.getRowBaseMidi(row)
            val diff = targetMidi - baseMidi
            var hasTargetRect = false
            if (step > 0 && diff % step == 0) {
                val c = diff / step
                if (c in 0 until cols) {
                    val visualCol = if (state.invertX) (cols - 1 - c) else c
                    val left = visualCol * colW
                    val top = visualRow * rowH
                    padRect.set(left + padMarginX, top + padMarginY, left + colW - padMarginX, top + rowH - padMarginY)
                    hasTargetRect = true
                    val anchorCenterX = left + colW * 0.5f
                    if (abs(clampedPitchX - anchorCenterX) > 6f) {
                        canvas.drawLine(anchorCenterX, rowCenterY, clampedPitchX, rowCenterY, glideStreakPaint)
                    }
                }
            }

            recordPrevPointer(i, pointerId, touchX, touchY, clampedPitchX, rowCenterY, hasTargetRect, padRect, cornerR)

            canvas.drawCircle(touchX, touchY, cellMin * 0.40f, activeGlowPaint)
            canvas.drawCircle(clampedPitchX, rowCenterY, cursorR, cursorDotPaint)
            canvas.drawCircle(clampedPitchX, rowCenterY, cursorR * 1.25f, cursorRingPaint)
            canvas.drawCircle(clampedPitchX, rowCenterY, cursorR * 0.35f, cursorCenterPaint)

            dimTextPaint.textSize = badgeTextSize
            dimTextPaint.color = Color.parseColor("#A7F3D0")
            val badgeText = "Ch$ch · T$cc74"
            val halfBadgeW = dimTextPaint.measureText(badgeText) * 0.5f + 6f
            val badgeX = clampedPitchX.coerceIn(halfBadgeW, (width - halfBadgeW).coerceAtLeast(halfBadgeW))
            val badgeY = (touchY - cursorR * 2.4f).coerceIn(badgeTextSize + 4f, height - 6f)
            canvas.drawText(badgeText, badgeX, badgeY, dimTextPaint)
            dimTextPaint.color = Color.parseColor("#5A6575")
        }
        for (k in activeCount until 16) prevPointers[k].active = false
    }

    private fun drawPianoFast(
        canvas: Canvas,
        width: Float,
        height: Float,
        state: InstrumentState,
        snapInts: IntArray,
        snapFloats: FloatArray,
        dtSec: Float
    ) {
        staticPadsBitmap?.let { canvas.drawBitmap(it, 0f, 0f, null) }

        val numWhite = state.numCols.coerceIn(10, 22)
        val whiteW = width / numWhite
        val baseC = 36 + state.octave * 12 + state.transpose
        val whiteOffsets = intArrayOf(0, 2, 4, 5, 7, 9, 11)
        val hasBlackAfter = booleanArrayOf(true, true, false, true, true, true, false)
        val blackH = height * 0.62f
        val blackHalfW = whiteW * 0.30f
        val activeCount = snapInts[0].coerceIn(0, 16)
        val pianoR = (whiteW * 0.14f).coerceIn(8f, 16f)

        updateAndDrawReleaseTrails(canvas, snapInts, activeCount, whiteW, dtSec)

        for (i in 0 until activeCount) {
            val baseI = 3 + i * 4
            val baseF = 13 + i * 5
            val pointerId = snapInts[baseI + 0]
            val targetMidi = snapInts[baseI + 2]
            val touchX = snapFloats[baseF + 2].coerceIn(pianoR, width - pianoR)
            val touchY = snapFloats[baseF + 3].coerceIn(pianoR, height - pianoR)

            var matchedRect = false
            var cornerRadius = 8f
            for (b in 0 until numWhite - 1) {
                val deg = b % 7
                if (!hasBlackAfter[deg]) continue
                val bMidi = baseC + (b / 7) * 12 + whiteOffsets[deg] + 1
                if (bMidi == targetMidi) {
                    val bCx = (b + 1) * whiteW
                    padRect.set(bCx - blackHalfW, 2f, bCx + blackHalfW, blackH)
                    cornerRadius = 7f
                    matchedRect = true
                    break
                }
            }
            if (!matchedRect) {
                for (w in 0 until numWhite) {
                    val wMidi = baseC + (w / 7) * 12 + whiteOffsets[w % 7]
                    if (wMidi == targetMidi) {
                        padRect.set(w * whiteW + 2f, 2f, (w + 1) * whiteW - 2f, height - 2f)
                        matchedRect = true
                        break
                    }
                }
            }
            if (!matchedRect) {
                val wIdx = floor(touchX / whiteW).toInt().coerceIn(0, numWhite - 1)
                padRect.set(wIdx * whiteW + 2f, 2f, (wIdx + 1) * whiteW - 2f, height - 2f)
            }

            recordPrevPointer(i, pointerId, touchX, touchY, touchX, touchY, true, padRect, cornerRadius)

            canvas.drawRoundRect(padRect, cornerRadius, cornerRadius, padActiveGlowBorder)
            canvas.drawCircle(touchX, touchY, whiteW * 0.36f, activeGlowPaint)
            canvas.drawCircle(touchX, touchY, pianoR, cursorDotPaint)
            canvas.drawCircle(touchX, touchY, pianoR * 1.25f, cursorRingPaint)
            canvas.drawCircle(touchX, touchY, pianoR * 0.35f, cursorCenterPaint)
        }
        for (k in activeCount until 16) prevPointers[k].active = false
    }
}
