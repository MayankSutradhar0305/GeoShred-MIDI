package com.geoshred.midi.ui

import android.content.Context
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.geoshred.midi.engine.InstrumentState
import com.geoshred.midi.engine.NativeEngine
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class PlayingSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : SurfaceView(context, attrs), SurfaceHolder.Callback {

    var nativeEngine: NativeEngine? = null
    var onVisualTick: ((ints: IntArray, floats: FloatArray) -> Unit)? = null

    @Volatile
    private var currentState: InstrumentState = InstrumentState()

    private val renderer = SurfaceRenderer()

    // Pre-allocated zero-GC arrays for MotionEvent marshaling
    private val pointerIds = IntArray(16)
    private val xs = FloatArray(16)
    private val ys = FloatArray(16)
    private val pressures = FloatArray(16)
    private val sizes = FloatArray(16)
    private val toolTypes = IntArray(16)

    // Pre-allocated zero-GC snapshot arrays for RenderThread
    private val snapInts = IntArray(3 + 16 * 4)
    private val snapFloats = FloatArray(13 + 16 * 5)

    // S Pen hover preview state
    @Volatile private var hoverActive = false
    @Volatile private var hoverX = 0f
    @Volatile private var hoverY = 0f

    private val renderLock = ReentrantLock()
    private val renderCond = renderLock.newCondition()
    @Volatile private var surfaceReady = false
    @Volatile private var renderRunning = false
    @Volatile private var needsFrame = true
    @Volatile private var vsyncScheduled = false
    private var renderThread: Thread? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val vsyncCallback = Choreographer.FrameCallback {
        renderLock.withLock {
            vsyncScheduled = false
            if (renderRunning && surfaceReady) {
                needsFrame = true
                renderCond.signalAll()
            }
        }
    }
    private val scheduleVsyncRunnable = Runnable {
        if (renderRunning && surfaceReady) {
            Choreographer.getInstance().postFrameCallback(vsyncCallback)
        }
    }

    init {
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
        isSoundEffectsEnabled = false
    }

    fun updateInstrumentState(state: InstrumentState) {
        currentState = state
        requestRenderFrame()
    }

    fun requestRenderFrame() {
        renderLock.withLock {
            needsFrame = true
            renderCond.signalAll()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            nativeEngine?.setSurfaceBounds(w.toFloat(), h.toFloat())
            requestRenderFrame()
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                hoverActive = true
                hoverX = event.x
                hoverY = event.y
                requestRenderFrame()
                return true
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                hoverActive = false
                requestRenderFrame()
                return true
            }
        }
        return super.onHoverEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val masked = event.actionMasked
        if (masked == MotionEvent.ACTION_DOWN) {
            // Eliminate up to 16.6ms VSYNC touch input batching latency
            requestUnbufferedDispatch(event)
            hoverActive = false
        } else if (masked == MotionEvent.ACTION_UP) {
            performClick()
        }

        val engine = nativeEngine ?: return true
        val count = event.pointerCount.coerceAtMost(16)
        val actionIdx = event.actionIndex
        val actionPointerId = if (actionIdx in 0 until count) event.getPointerId(actionIdx) else -1

        val nativeAction = when (masked) {
            MotionEvent.ACTION_DOWN -> NativeEngine.ACTION_DOWN
            MotionEvent.ACTION_POINTER_DOWN -> NativeEngine.ACTION_POINTER_DOWN
            MotionEvent.ACTION_MOVE -> NativeEngine.ACTION_MOVE
            MotionEvent.ACTION_POINTER_UP -> NativeEngine.ACTION_POINTER_UP
            MotionEvent.ACTION_UP -> NativeEngine.ACTION_UP
            MotionEvent.ACTION_CANCEL -> NativeEngine.ACTION_CANCEL
            else -> return true
        }

        for (i in 0 until count) {
            pointerIds[i] = event.getPointerId(i)
            xs[i] = event.getX(i)
            ys[i] = event.getY(i)
            pressures[i] = event.getPressure(i)
            sizes[i] = event.getSize(i)
            toolTypes[i] = event.getToolType(i)
        }

        val eventTimeNs = SystemClock.elapsedRealtimeNanos()

        // Execute native C++ touch->MPE->MIDI BEFORE waking render thread
        engine.processTouchFrame(
            nativeAction,
            actionPointerId,
            count,
            pointerIds,
            xs,
            ys,
            pressures,
            sizes,
            toolTypes,
            eventTimeNs
        )

        requestRenderFrame()
        return true
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = true
        if (width > 0 && height > 0) {
            nativeEngine?.setSurfaceBounds(width.toFloat(), height.toFloat())
        }
        startRenderLoop()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (width > 0 && height > 0) {
            nativeEngine?.setSurfaceBounds(width.toFloat(), height.toFloat())
        }
        requestRenderFrame()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        stopRenderLoop()
        renderer.release()
    }

    private fun startRenderLoop() {
        if (renderRunning) return
        renderRunning = true
        renderThread = Thread({
            var lastNs = System.nanoTime()
            var lastHudMs = 0L

            while (renderRunning) {
                if (!surfaceReady) {
                    renderLock.withLock {
                        if (renderRunning && !surfaceReady) {
                            renderCond.await(50, TimeUnit.MILLISECONDS)
                        }
                    }
                    continue
                }

                val nowNs = System.nanoTime()
                val dtSec = ((nowNs - lastNs) * 1e-9f).coerceIn(0.001f, 0.05f)
                lastNs = nowNs

                nativeEngine?.pollVisualSnapshot(dtSec, snapInts, snapFloats)

                var canvas: Canvas? = null
                try {
                    canvas = holder.lockHardwareCanvas()
                    if (canvas != null) {
                        renderer.draw(
                            canvas,
                            canvas.width.toFloat(),
                            canvas.height.toFloat(),
                            currentState,
                            snapInts,
                            snapFloats,
                            dtSec,
                            hoverActive,
                            hoverX,
                            hoverY
                        )
                    }
                } catch (_: Throwable) {
                } finally {
                    if (canvas != null) {
                        try {
                            holder.unlockCanvasAndPost(canvas)
                        } catch (_: Throwable) {}
                    }
                }

                val nowMs = SystemClock.uptimeMillis()
                if (nowMs - lastHudMs >= 33L) {
                    lastHudMs = nowMs
                    onVisualTick?.invoke(snapInts, snapFloats)
                }

                val activeCount = snapInts[0]
                var anyEnergy = false
                for (r in 0 until 8) {
                    if (snapFloats[r] > 0.015f) {
                        anyEnergy = true
                        break
                    }
                }

                val keepAnimating = (activeCount > 0 || anyEnergy || renderer.hasActiveAnimations())
                renderLock.withLock {
                    needsFrame = false
                    if (renderRunning && keepAnimating && !vsyncScheduled) {
                        vsyncScheduled = true
                        mainHandler.post(scheduleVsyncRunnable)
                    }
                    while (renderRunning && !needsFrame) {
                        renderCond.await()
                    }
                }
                if (!keepAnimating) {
                    lastNs = System.nanoTime()
                }
            }
        }, "SurfaceRenderThread").apply { start() }
    }

    private fun stopRenderLoop() {
        renderLock.withLock {
            renderRunning = false
            vsyncScheduled = false
            renderCond.signalAll()
        }
        mainHandler.removeCallbacks(scheduleVsyncRunnable)
        try {
            renderThread?.join(300)
        } catch (_: Throwable) {}
        renderThread = null
    }
}
