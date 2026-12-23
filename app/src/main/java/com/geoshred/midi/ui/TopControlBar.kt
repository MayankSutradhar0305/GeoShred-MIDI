package com.geoshred.midi.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import com.geoshred.midi.engine.ArticulationMode
import com.geoshred.midi.engine.InstrumentState
import com.geoshred.midi.engine.ScalePreset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

class GreenTriangleButton @JvmOverloads constructor(
    context: Context,
    private val pointRight: Boolean = true,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var pressed = false
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
        color = Color.parseColor("#8BFF6A")
    }
    private val path = Path()
    var onTap: (() -> Unit)? = null

    init {
        isSoundEffectsEnabled = false
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = true
                animate().cancel()
                animate().scaleX(0.90f).scaleY(0.90f).setDuration(40L).start()
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                val inside = event.x in 0f..width.toFloat() && event.y in 0f..height.toFloat()
                pressed = false
                animate().cancel()
                animate().scaleX(1f).scaleY(1f).setDuration(90L)
                    .setInterpolator(DecelerateInterpolator(2f)).start()
                invalidate()
                if (inside) {
                    performClick()
                    onTap?.invoke()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed = false
                animate().cancel()
                animate().scaleX(1f).scaleY(1f).setDuration(90L).start()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 2f || h <= 2f) return
        val size = min(w * 0.72f, h * 0.72f)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val halfW = size * 0.44f
        val halfH = size * 0.46f

        path.reset()
        if (pointRight) {
            path.moveTo(cx - halfW, cy - halfH)
            path.lineTo(cx + halfW, cy)
            path.lineTo(cx - halfW, cy + halfH)
        } else {
            path.moveTo(cx + halfW, cy - halfH)
            path.lineTo(cx - halfW, cy)
            path.lineTo(cx + halfW, cy + halfH)
        }
        path.close()

        fillPaint.color = if (pressed) Color.parseColor("#8BFF6A") else Color.parseColor("#47E619")
        canvas.drawPath(path, fillPaint)
        canvas.drawPath(path, strokePaint)
    }
}

class ExpressionRadarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onXyChanged: ((xNorm: Float, yNorm: Float) -> Unit)? = null

    private var dotX = 0.5f
    private var dotY = 0.5f
    private var activity = 0f
    private var touching = false

    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111519") }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = Color.parseColor("#47515C")
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
        color = Color.parseColor("#2B7A29")
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#5CFF2E")
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val subLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textAlign = Paint.Align.CENTER
    }
    private val frameRect = RectF()
    private var radarCenterX = 0f
    private var radarCenterY = 0f
    private var radarRadius = 0f
    private var topTextBaseline = 0f
    private var bottomTextBaseline = 0f
    private var leftLabelCenterX = 0f

    init {
        isSoundEffectsEnabled = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val wf = w.toFloat()
        val hf = h.toFloat()
        val inset = 1.5f * density
        frameRect.set(inset, inset, wf - inset, hf - inset)

        labelPaint.textSize = (hf * 0.115f).coerceIn(8f * density, 12.5f * density)
        subLabelPaint.textSize = (hf * 0.092f).coerceIn(7f * density, 10f * density)

        val topPad = labelPaint.textSize + 5f * density
        val botPad = subLabelPaint.textSize + 5f * density
        val leftPad = subLabelPaint.textSize + 7f * density
        val rightPad = 5f * density

        topTextBaseline = 3f * density + labelPaint.textSize * 0.88f
        bottomTextBaseline = hf - 3.5f * density
        leftLabelCenterX = 3.5f * density + subLabelPaint.textSize * 0.72f

        val availW = (wf - leftPad - rightPad).coerceAtLeast(16f)
        val availH = (hf - topPad - botPad).coerceAtLeast(16f)
        radarCenterX = leftPad + availW * 0.5f
        radarCenterY = topPad + availH * 0.5f
        radarRadius = (min(availW, availH) * 0.43f).coerceAtLeast(8f)

        glowPaint.shader = RadialGradient(
            radarCenterX,
            radarCenterY,
            (radarRadius * 1.12f).coerceAtLeast(1f),
            Color.rgb(62, 230, 25),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
    }

    fun updateTelemetry(bendNorm: Float, cc74Norm: Float, vibActivity: Float) {
        val targetX = if (!touching) ((bendNorm + 1f) * 0.5f).coerceIn(0.05f, 0.95f) else dotX
        val targetY = if (!touching) (1f - cc74Norm).coerceIn(0.05f, 0.95f) else dotY
        val targetAct = vibActivity.coerceIn(0f, 1f)
        val nextX = dotX + (targetX - dotX) * 0.38f
        val nextY = dotY + (targetY - dotY) * 0.38f
        val nextAct = activity + (targetAct - activity) * 0.42f
        if (abs(nextX - dotX) > 0.002f ||
            abs(nextY - dotY) > 0.002f ||
            abs(nextAct - activity) > 0.005f
        ) {
            dotX = nextX
            dotY = nextY
            activity = nextAct
            invalidate()
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val rad = radarRadius.coerceAtLeast(12f)
        val nx = ((event.x - (radarCenterX - rad)) / (rad * 2f)).coerceIn(0f, 1f)
        val ny = (1f - ((event.y - (radarCenterY - rad)) / (rad * 2f))).coerceIn(0f, 1f)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                touching = true
                dotX = nx
                dotY = 1f - ny
                activity = 0.85f
                onXyChanged?.invoke(nx, ny)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                touching = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val cornerR = 6f * density
        canvas.drawRoundRect(frameRect, cornerR, cornerR, bgPaint)
        canvas.drawRoundRect(frameRect, cornerR, cornerR, framePaint)

        canvas.drawText("Expression", radarCenterX, topTextBaseline, labelPaint)
        canvas.drawText("Timbre / XY", radarCenterX, bottomTextBaseline, subLabelPaint)

        canvas.save()
        canvas.rotate(-90f, leftLabelCenterX, radarCenterY)
        canvas.drawText("Vibrato", leftLabelCenterX, radarCenterY, subLabelPaint)
        canvas.restore()

        val cx = radarCenterX
        val cy = radarCenterY
        val rad = radarRadius

        glowPaint.alpha = (75 + (activity * 120).toInt()).coerceIn(60, 210)
        canvas.drawCircle(cx, cy, rad * 1.12f, glowPaint)

        canvas.drawCircle(cx, cy, rad, gridPaint)
        canvas.drawCircle(cx, cy, rad * 0.66f, gridPaint)
        canvas.drawCircle(cx, cy, rad * 0.33f, gridPaint)
        canvas.drawLine(cx - rad, cy, cx + rad, cy, gridPaint)
        canvas.drawLine(cx, cy - rad, cx, cy + rad, gridPaint)

        val px = cx + (dotX - 0.5f) * rad * 1.8f
        val py = cy + (dotY - 0.5f) * rad * 1.8f
        canvas.drawCircle(px, py, 3.2f * density, dotPaint)
    }
}

class VerticalRibbonSlider @JvmOverloads constructor(
    context: Context,
    private val title: String = "Whammy",
    private val springToCenter: Boolean = true,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onValueChanged: ((Float) -> Unit)? = null
    private var value = if (springToCenter) 0.5f else 0f
    private var springAnimator: ValueAnimator? = null

    init {
        isSoundEffectsEnabled = false
    }

    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111519") }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = Color.parseColor("#47515C")
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3EE61A") }
    private val centerLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        strokeWidth = 1.0f * density
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F1F5F9")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val outerRect = RectF()
    private val innerRect = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val outPad = 1.5f * density
        val inPad = 3.5f * density
        outerRect.set(outPad, outPad, w - outPad, h - outPad)
        innerRect.set(inPad, inPad, w - inPad, h - inPad)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val norm = (1f - (event.y / height.coerceAtLeast(1))).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestUnbufferedDispatch(event)
                springAnimator?.cancel()
                value = norm
                emit(norm)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                value = norm
                emit(norm)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                if (springToCenter) {
                    // Instant 0ms MIDI reset, smooth 95ms visual spring-back
                    emit(0.5f)
                    val startVal = value
                    springAnimator?.cancel()
                    springAnimator = ValueAnimator.ofFloat(startVal, 0.5f).apply {
                        duration = 95L
                        interpolator = DecelerateInterpolator(2f)
                        addUpdateListener { anim ->
                            value = anim.animatedValue as Float
                            invalidate()
                        }
                        start()
                    }
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    value = norm
                    emit(norm)
                    invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun emit(rawVal: Float) {
        val out = if (springToCenter) (rawVal * 2f - 1f) else rawVal
        onValueChanged?.invoke(out)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        springAnimator?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cornerR = 5f * density
        canvas.drawRoundRect(outerRect, cornerR, cornerR, bgPaint)

        if (springToCenter) {
            val midY = innerRect.centerY()
            val targetY = innerRect.bottom - value * innerRect.height()
            val topY = minOf(midY, targetY)
            val botY = maxOf(midY, targetY)
            fillPaint.alpha = 185
            canvas.drawRect(innerRect.left, topY, innerRect.right, botY, fillPaint)
            canvas.drawLine(innerRect.left, midY, innerRect.right, midY, centerLinePaint)
        } else {
            val topY = innerRect.bottom - value * innerRect.height()
            fillPaint.alpha = 190
            canvas.drawRect(innerRect.left, topY, innerRect.right, innerRect.bottom, fillPaint)
        }

        canvas.drawRoundRect(outerRect, cornerR, cornerR, framePaint)

        labelPaint.textSize = (w * 0.25f).coerceIn(8.5f * density, 12f * density)
        canvas.save()
        canvas.rotate(-90f, w * 0.5f, h * 0.5f)
        canvas.drawText(title, w * 0.5f, h * 0.5f + labelPaint.textSize * 0.35f, labelPaint)
        canvas.restore()
    }
}

class TopControlBar(context: Context) : LinearLayout(context) {

    interface Actions {
        fun onOctaveDelta(delta: Int)
        fun onToggleAutoOctave()
        fun onTransposeDelta(delta: Int)
        fun onTransposeReset()
        fun onWhammy(normMinus1To1: Float)
        fun onModCC1(norm0To1: Float)
        fun onExpressionXY(x: Float, y: Float)
        fun onPickRoot()
        fun onPickScale()
        fun onArticulationSelected(mode: ArticulationMode)
        fun onToggleMpe()
        fun onToggleScaleLock()
        fun onToggleVibrato()
        fun onToggleSustain()
        fun onCycleBendRange()
        fun onPanic()
        fun onPresetDelta(delta: Int)
        fun onOpenPresetPicker()
    }

    var actions: Actions? = null

    private val octaveValView: TextView
    private val autoOctBtn: TextView
    private val expressionRadar: ExpressionRadarView
    private val whammySlider: VerticalRibbonSlider
    private val modSlider: VerticalRibbonSlider

    private val rootBtn: TextView
    private val scaleBtn: TextView

    private val snapBtn: TextView
    private val roundBtn: TextView
    private val slideBtn: TextView

    private val transposeValView: TextView
    private val resetTransBtn: TextView
    private val mpeBtn: TextView
    private val lockBtn: TextView
    private val vibBtn: TextView
    private val sustBtn: TextView
    private val bendBtn: TextView
    private val panicBtn: TextView

    private val usbBadgeView: TextView
    private val presetIdxView: TextView
    private val presetNameView: TextView
    private var lastHudSustain: Boolean? = null
    private var lastBadgeMode: Int = -1

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.parseColor("#24282E"))
        setPadding(dp(4), dp(3), dp(4), dp(3))

        // 1. Octave Module
        val octCol = columnBox(weight = 1.05f)
        octCol.addView(headerText("Octave"), LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.24f))
        val octRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val octMinus = GreenTriangleButton(context, pointRight = false).apply { onTap = { actions?.onOctaveDelta(-1) } }
        octaveValView = digitalBox("1")
        val octPlus = GreenTriangleButton(context, pointRight = true).apply { onTap = { actions?.onOctaveDelta(+1) } }
        octRow.addView(octMinus, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.95f))
        octRow.addView(octaveValView, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.95f).apply {
            marginStart = dp(2)
            marginEnd = dp(2)
        })
        octRow.addView(octPlus, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.95f))
        octCol.addView(octRow, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.48f))
        autoOctBtn = metallicToggle("Auto").apply { setOnClickListener { actions?.onToggleAutoOctave() } }
        octCol.addView(autoOctBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.28f).apply { topMargin = dp(2) })
        addView(octCol)

        // 2. Expression Radar Module
        expressionRadar = ExpressionRadarView(context).apply {
            onXyChanged = { x, y -> actions?.onExpressionXY(x, y) }
        }
        addView(expressionRadar, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.18f).apply {
            marginEnd = dp(3)
        })

        // 3. Whammy & Mod Sliders
        val ribbons = columnBox(weight = 0.85f).apply {
            orientation = HORIZONTAL
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        whammySlider = VerticalRibbonSlider(context, "Whammy", springToCenter = true).apply {
            onValueChanged = { v -> actions?.onWhammy(v) }
        }
        modSlider = VerticalRibbonSlider(context, "Mod CC1", springToCenter = false).apply {
            onValueChanged = { v -> actions?.onModCC1(v) }
        }
        ribbons.addView(whammySlider, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(2) })
        ribbons.addView(modSlider, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(ribbons)

        // 4. Root & Scale Column
        val keyCol = columnBox(weight = 0.95f)
        rootBtn = metallicAction("root: C").apply { setOnClickListener { actions?.onPickRoot() } }
        scaleBtn = metallicAction("Major").apply { setOnClickListener { actions?.onPickScale() } }
        keyCol.addView(rootBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(2) })
        keyCol.addView(scaleBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(keyCol)

        // 5. 3-Way Articulation Stack (Snap / Round / Slide)
        val artCol = columnBox(weight = 0.78f)
        snapBtn = metallicToggle("Snap").apply { setOnClickListener { actions?.onArticulationSelected(ArticulationMode.SNAP) } }
        roundBtn = metallicToggle("Round").apply { setOnClickListener { actions?.onArticulationSelected(ArticulationMode.ROUND) } }
        slideBtn = metallicToggle("Slide").apply { setOnClickListener { actions?.onArticulationSelected(ArticulationMode.SLIDE) } }
        artCol.addView(snapBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(2) })
        artCol.addView(roundBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(2) })
        artCol.addView(slideBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(artCol)

        // 6. Transpose Stepper (replacing Amp/Volume sound control)
        val trCol = columnBox(weight = 1.05f)
        trCol.addView(headerText("Transpose"), LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.24f))
        val trRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val trMinus = GreenTriangleButton(context, pointRight = false).apply { onTap = { actions?.onTransposeDelta(-1) } }
        transposeValView = digitalBox("0").apply { setOnClickListener { actions?.onTransposeReset() } }
        val trPlus = GreenTriangleButton(context, pointRight = true).apply { onTap = { actions?.onTransposeDelta(+1) } }
        trRow.addView(trMinus, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.95f))
        trRow.addView(transposeValView, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.95f).apply {
            marginStart = dp(2)
            marginEnd = dp(2)
        })
        trRow.addView(trPlus, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.95f))
        trCol.addView(trRow, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.48f))
        resetTransBtn = metallicAction("Reset 0").apply {
            setOnClickListener { actions?.onTransposeReset() }
        }
        trCol.addView(resetTransBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.28f).apply { topMargin = dp(2) })
        addView(trCol)

        // 7. Essential MIDI Buttons 3x2 Matrix (replacing Hrmnic/Rels sound buttons)
        val midiGrid = columnBox(weight = 2.15f)
        val rowTop = LinearLayout(context).apply { orientation = HORIZONTAL }
        val rowBot = LinearLayout(context).apply { orientation = HORIZONTAL }

        mpeBtn = metallicToggle("MPE").apply { setOnClickListener { actions?.onToggleMpe() } }
        lockBtn = metallicToggle("Scale Lock").apply { setOnClickListener { actions?.onToggleScaleLock() } }
        vibBtn = metallicToggle("Vibrato").apply { setOnClickListener { actions?.onToggleVibrato() } }
        sustBtn = metallicToggle("Sustain").apply { setOnClickListener { actions?.onToggleSustain() } }
        bendBtn = metallicToggle("Bend ±48").apply { setOnClickListener { actions?.onCycleBendRange() } }
        panicBtn = metallicAction("PANIC").apply {
            setTextColor(Color.parseColor("#FCA5A5"))
            background = pillDrawable("#3B1618", "#EF4444")
            setOnClickListener { actions?.onPanic() }
        }

        rowTop.addView(mpeBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(2) })
        rowTop.addView(lockBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.15f).apply { marginEnd = dp(2) })
        rowTop.addView(vibBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        rowBot.addView(sustBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(2) })
        rowBot.addView(bendBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.15f).apply { marginEnd = dp(2) })
        rowBot.addView(panicBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        midiGrid.addView(rowTop, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(2) })
        midiGrid.addView(rowBot, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(midiGrid)

        // 8. All Presets + USB Status Badge
        val presetCol = columnBox(weight = 1.65f, last = true)
        val pHeaderRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pTitle = headerText("All Presets").apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
        usbBadgeView = TextView(context).apply {
            text = "USB WAIT"
            maxLines = 1
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(4), dp(1), dp(4), dp(1))
            setTextColor(Color.parseColor("#FDE68A"))
            background = pillDrawable("#3B2B0E", "#F59E0B")
            configureAutoSize(this, 7, 10)
        }
        pHeaderRow.addView(pTitle, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        pHeaderRow.addView(usbBadgeView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        presetCol.addView(pHeaderRow, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.24f))

        val pNav = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pPrev = GreenTriangleButton(context, pointRight = false).apply { onTap = { actions?.onPresetDelta(-1) } }
        presetIdxView = digitalBox("1/12").apply { setOnClickListener { actions?.onOpenPresetPicker() } }
        val pNext = GreenTriangleButton(context, pointRight = true).apply { onTap = { actions?.onPresetDelta(+1) } }
        pNav.addView(pPrev, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.85f))
        pNav.addView(presetIdxView, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.25f).apply {
            marginStart = dp(2)
            marginEnd = dp(2)
        })
        pNav.addView(pNext, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.85f))
        presetCol.addView(pNav, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.48f))

        presetNameView = TextView(context).apply {
            text = "* 4ths Fretboard MPE"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#FB923C"))
            background = pillDrawable("#111418", "#3B424C")
            setPadding(dp(4), dp(1), dp(4), dp(1))
            configureAutoSize(this, 8, 11)
            setOnClickListener { actions?.onOpenPresetPicker() }
        }
        presetCol.addView(presetNameView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.28f).apply { topMargin = dp(2) })
        addView(presetCol)
    }

    fun bindState(
        state: InstrumentState,
        presetIndex: Int,
        presetCount: Int,
        presetName: String,
        sustainActive: Boolean
    ) {
        octaveValView.text = String.format(Locale.US, "%d", state.octave)
        styleToggle(autoOctBtn, state.autoOctave, "#3EE61A")
        transposeValView.text = if (state.transpose > 0) String.format(Locale.US, "+%d", state.transpose) else String.format(Locale.US, "%d", state.transpose)

        val rootName = InstrumentState.NOTE_NAMES[((state.rootPitchClass % 12) + 12) % 12]
        rootBtn.text = "root: $rootName"
        scaleBtn.text = ScalePreset.fromId(state.scaleId).displayName

        styleToggle(snapBtn, state.articulation == ArticulationMode.SNAP, "#47E619")
        styleToggle(roundBtn, state.articulation == ArticulationMode.ROUND, "#47E619")
        styleToggle(slideBtn, state.articulation == ArticulationMode.SLIDE, "#47E619")

        mpeBtn.text = if (state.mpeEnabled) "MPE" else String.format(Locale.US, "STD Ch%d", state.stdChannel + 1)
        styleToggle(mpeBtn, state.mpeEnabled, "#47E619", inactiveBg = "#3D2B10", inactiveBorder = "#F59E0B")
        styleToggle(lockBtn, state.scaleLock, "#00D4FF")
        styleToggle(vibBtn, state.vibratoEnabled, "#47E619")
        lastHudSustain = sustainActive
        styleToggle(sustBtn, sustainActive, "#F59E0B")

        val activeBend = if (state.mpeEnabled) state.mpeBendRange.toInt() else state.stdBendRange.toInt()
        bendBtn.text = String.format(Locale.US, "Bend ±%d", activeBend)

        presetIdxView.text = String.format(Locale.US, "%d/%d", presetIndex + 1, presetCount)
        presetNameView.text = "* $presetName"
    }

    fun updateTelemetry(bendNorm: Float, cc74Norm: Float, vibActivity: Float, sustainActive: Boolean) {
        expressionRadar.updateTelemetry(bendNorm, cc74Norm, vibActivity)
        if (lastHudSustain != sustainActive) {
            lastHudSustain = sustainActive
            styleToggle(sustBtn, sustainActive, "#F59E0B")
        }
    }

    fun updateConnectionBadge(usbConnected: Boolean, rtpConnected: Boolean, bleConnected: Boolean) {
        val mode = when {
            usbConnected -> 1
            rtpConnected -> 2
            bleConnected -> 3
            else -> 0
        }
        if (mode == lastBadgeMode) return
        lastBadgeMode = mode
        when (mode) {
            1 -> {
                usbBadgeView.text = "USB OK"
                usbBadgeView.setTextColor(Color.parseColor("#0B1A0D"))
                usbBadgeView.background = pillDrawable("#47E619", "#8BFF6A")
            }
            2 -> {
                usbBadgeView.text = "RTP OK"
                usbBadgeView.setTextColor(Color.parseColor("#081C24"))
                usbBadgeView.background = pillDrawable("#22D3EE", "#67E8F9")
            }
            3 -> {
                usbBadgeView.text = "BLE OK"
                usbBadgeView.setTextColor(Color.parseColor("#081C24"))
                usbBadgeView.background = pillDrawable("#38BDF8", "#7DD3FC")
            }
            else -> {
                usbBadgeView.text = "USB WAIT"
                usbBadgeView.setTextColor(Color.parseColor("#FDE68A"))
                usbBadgeView.background = pillDrawable("#3B2B0E", "#F59E0B")
            }
        }
    }

    private fun styleToggle(
        tv: TextView,
        active: Boolean,
        activeHex: String,
        inactiveBg: String = "#333942",
        inactiveBorder: String = "#525B68"
    ) {
        if (active) {
            tv.setTextColor(Color.parseColor("#09110A"))
            tv.background = pillDrawable(activeHex, "#B8FF9E")
        } else {
            tv.setTextColor(Color.parseColor("#E2E8F0"))
            tv.background = pillDrawable(inactiveBg, inactiveBorder)
        }
    }

    private fun columnBox(weight: Float, last: Boolean = false): LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = pillDrawable("#1A1E24", "#3F4752")
        setPadding(dp(3), dp(3), dp(3), dp(3))
        layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
            if (!last) marginEnd = dp(3)
        }
    }

    private fun headerText(label: String): TextView = TextView(context).apply {
        text = label
        maxLines = 1
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#E2E8F0"))
        configureAutoSize(this, 8, 11)
    }

    private fun digitalBox(initial: String): TextView = TextView(context).apply {
        text = initial
        maxLines = 1
        gravity = Gravity.CENTER
        setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
        setTextColor(Color.parseColor("#F8FAFC"))
        background = pillDrawable("#0E1115", "#434B56")
        setPadding(dp(2), 0, dp(2), 0)
        configureAutoSize(this, 9, 15)
    }

    private fun metallicAction(label: String): TextView = TextView(context).apply {
        isSoundEffectsEnabled = false
        text = label
        gravity = Gravity.CENTER
        maxLines = 1
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#F1F5F9"))
        background = pillDrawable("#3A404A", "#5B6472")
        setPadding(dp(3), dp(1), dp(3), dp(1))
        configureAutoSize(this, 8, 11)
        attachTactilePress(this)
    }

    private fun metallicToggle(label: String): TextView = TextView(context).apply {
        isSoundEffectsEnabled = false
        text = label
        gravity = Gravity.CENTER
        maxLines = 1
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#E2E8F0"))
        background = pillDrawable("#333942", "#525B68")
        setPadding(dp(3), dp(1), dp(3), dp(1))
        configureAutoSize(this, 7, 11)
        attachTactilePress(this)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTactilePress(v: View) {
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.animate().cancel()
                    view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(40L).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().cancel()
                    view.animate().scaleX(1f).scaleY(1f).setDuration(90L)
                        .setInterpolator(DecelerateInterpolator(2f)).start()
                }
            }
            false
        }
    }

    private fun configureAutoSize(tv: TextView, minSp: Int, maxSp: Int) {
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            tv,
            minSp,
            maxSp,
            1,
            TypedValue.COMPLEX_UNIT_SP
        )
    }

    private fun pillDrawable(fillHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
            cornerRadius = dp(4).toFloat()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
