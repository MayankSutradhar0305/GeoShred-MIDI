package com.geoshred.midi.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import com.geoshred.midi.engine.SurfaceMode

class RightUtilityStrip(context: Context) : LinearLayout(context) {

    interface Actions {
        fun onSwitchSurfaceMode()
        fun onOpenConnections()
        fun onOpenSettings()
        fun onQuickPanic()
    }

    var actions: Actions? = null
    private val modeBtn: TextView

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(Color.parseColor("#1D2127"))
        setPadding(dp(3), dp(4), dp(3), dp(4))

        modeBtn = stripButton("FRET\nBOARD", "#182430", "#00C8F0") {
            actions?.onSwitchSurfaceMode()
        }
        val connBtn = stripButton("USB\nMIDI", "#15261A", "#47E619") {
            actions?.onOpenConnections()
        }
        val settBtn = stripButton("TUNE\nEXPR", "#2C323B", "#64748B") {
            actions?.onOpenSettings()
        }
        val panicBtn = stripButton("ALL\nOFF", "#3B1618", "#EF4444") {
            actions?.onQuickPanic()
        }.apply {
            setTextColor(Color.parseColor("#FCA5A5"))
        }

        addView(modeBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(4) })
        addView(connBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(4) })
        addView(settBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(4) })
        addView(panicBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun updateSurfaceMode(mode: SurfaceMode) {
        modeBtn.text = when (mode) {
            SurfaceMode.FRETBOARD -> "FRET\nBOARD"
            SurfaceMode.PIANO -> "PIANO\nMPE"
            SurfaceMode.ISOMORPHIC_GRID -> "ISO\nGRID"
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun stripButton(label: String, fill: String, stroke: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            isSoundEffectsEnabled = false
            text = label
            maxLines = 2
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(dp(2), dp(2), dp(2), dp(2))
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                this,
                7,
                10,
                1,
                TypedValue.COMPLEX_UNIT_SP
            )
            background = GradientDrawable().apply {
                setColor(Color.parseColor(fill))
                setStroke(dp(1), Color.parseColor(stroke))
                cornerRadius = dp(5).toFloat()
            }
            setOnTouchListener { view, ev ->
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
            setOnClickListener { onClick() }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
