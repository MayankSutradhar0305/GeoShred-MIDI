package com.geoshred.midi

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.geoshred.midi.engine.*
import com.geoshred.midi.midi.MidiTransportManager
import com.geoshred.midi.storage.PresetRepository
import com.geoshred.midi.ui.*

class MainActivity : AppCompatActivity() {

    private lateinit var nativeEngine: NativeEngine
    private lateinit var transportManager: MidiTransportManager
    private lateinit var presetRepo: PresetRepository

    private lateinit var topBar: TopControlBar
    private lateinit var surfaceView: PlayingSurfaceView
    private lateinit var rightStrip: RightUtilityStrip

    private var presets: List<InstrumentPreset> = emptyList()
    private var currentPresetIndex = 0
    private var currentState = InstrumentState()
    private var sustainActive = false

    @Volatile private var hudSustain = false
    @Volatile private var hudVib = 0f
    @Volatile private var hudBend = 0f
    @Volatile private var hudCc74 = 0.5f
    private var lastBackPressMs = 0L
    private var watchdogTicks = 0
    private val watchdogHandler = Handler(Looper.getMainLooper())
    private val usbWatchdogRunnable = object : Runnable {
        override fun run() {
            if (nativeEngine.consumeUsbWriteError()) {
                transportManager.recoverUsbFromWriteError()
            } else if (!transportManager.usbConnected && (watchdogTicks % 3 == 0)) {
                transportManager.rescanUsb(force = false)
            }
            watchdogTicks++
            watchdogHandler.postDelayed(this, 600L)
        }
    }
    private val hudUpdateRunnable = Runnable {
        sustainActive = hudSustain
        topBar.updateTelemetry(hudBend, hudCc74, hudVib, hudSustain)
    }

    private val blePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results.values.all { it }
        Toast.makeText(
            this,
            if (granted) "Bluetooth MIDI permission granted — tap Scan BLE MIDI again."
            else "Bluetooth permission denied.",
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        selectHighestRefreshRate()

        nativeEngine = NativeEngine()
        presetRepo = PresetRepository(this)
        presets = presetRepo.getAllPresets()
        val (savedState, savedIdx) = presetRepo.loadLastState()
        currentState = savedState
        currentPresetIndex = savedIdx.coerceIn(0, (presets.size - 1).coerceAtLeast(0))

        transportManager = MidiTransportManager(this, nativeEngine)

        buildLayout()
        wireActions()

        nativeEngine.start()
        applyNewState(currentState, save = false)
        transportManager.start()
        watchdogHandler.postDelayed(usbWatchdogRunnable, 600L)
        registerLiveConcertBackGuard()
        enableImmersiveFullscreen()
    }

    private fun registerLiveConcertBackGuard() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val now = SystemClock.uptimeMillis()
                if (now - lastBackPressMs < 1500L) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                } else {
                    lastBackPressMs = now
                    Toast.makeText(
                        this@MainActivity,
                        "Live Concert Mode: press Back again to exit",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        })
    }

    private fun buildLayout() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#040608"))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                setOnApplyWindowInsetsListener { v, insets ->
                    val cutout = insets.displayCutout
                    if (cutout != null) {
                        v.setPadding(
                            cutout.safeInsetLeft,
                            cutout.safeInsetTop,
                            cutout.safeInsetRight,
                            cutout.safeInsetBottom
                        )
                    } else {
                        v.setPadding(0, 0, 0, 0)
                    }
                    insets
                }
            }
        }

        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        topBar = TopControlBar(this)
        surfaceView = PlayingSurfaceView(this).apply {
            nativeEngine = this@MainActivity.nativeEngine
        }

        mainCol.addView(topBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.155f))
        mainCol.addView(surfaceView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.845f))

        rightStrip = RightUtilityStrip(this)
        val stripWidthPx = (48 * resources.displayMetrics.density).toInt()
        root.addView(mainCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        root.addView(rightStrip, LinearLayout.LayoutParams(stripWidthPx, LinearLayout.LayoutParams.MATCH_PARENT))

        setContentView(root)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            root.requestApplyInsets()
        }
    }

    private fun selectHighestRefreshRate() {
        val dm = getSystemService(DisplayManager::class.java) ?: return
        @Suppress("DEPRECATION")
        val display = windowManager.defaultDisplay ?: dm.displays.firstOrNull() ?: return
        val activeMode = display.mode
        val bestMode = display.supportedModes
            .filter { it.physicalWidth == activeMode.physicalWidth && it.physicalHeight == activeMode.physicalHeight }
            .maxByOrNull { it.refreshRate }
            ?: return
        if (bestMode.modeId != activeMode.modeId) {
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = bestMode.modeId
            }
        }
    }

    private fun wireActions() {
        surfaceView.onVisualTick = { ints, floats ->
            hudSustain = ints[2] != 0
            hudVib = floats[8]
            hudBend = floats[9]
            hudCc74 = floats[10]
            topBar.post(hudUpdateRunnable)
        }

        transportManager.listener = object : MidiTransportManager.Listener {
            override fun onTransportStateChanged(
                usbConnected: Boolean,
                usbLabel: String,
                amidiActive: Boolean,
                rtpConnected: Boolean,
                rtpLabel: String,
                bleConnected: Boolean,
                bleLabel: String
            ) {
                if (usbConnected && sustainActive) {
                    nativeEngine.setSustain(true)
                }
                runOnUiThread {
                    topBar.updateConnectionBadge(usbConnected, rtpConnected, bleConnected)
                }
            }
        }

        topBar.actions = object : TopControlBar.Actions {
            override fun onOctaveDelta(delta: Int) {
                applyNewState(currentState.copy(octave = (currentState.octave + delta).coerceIn(-3, 5)))
            }

            override fun onToggleAutoOctave() {
                val nextAuto = !currentState.autoOctave
                val nextState = if (nextAuto) {
                    val presetOct = presets.getOrNull(currentPresetIndex)?.state?.octave ?: 1
                    currentState.copy(autoOctave = true, octave = presetOct)
                } else {
                    currentState.copy(autoOctave = false)
                }
                applyNewState(nextState)
            }

            override fun onTransposeDelta(delta: Int) {
                applyNewState(currentState.copy(transpose = (currentState.transpose + delta).coerceIn(-12, 12)))
            }

            override fun onTransposeReset() {
                applyNewState(currentState.copy(transpose = 0))
            }

            override fun onWhammy(normMinus1To1: Float) {
                nativeEngine.setWhammy(normMinus1To1)
            }

            override fun onModCC1(norm0To1: Float) {
                nativeEngine.setModCC1(norm0To1)
            }

            override fun onExpressionXY(x: Float, y: Float) {
                nativeEngine.setExpressionXY(x, y)
            }

            override fun onPickRoot() {
                PickersAndDrawers.showRootPicker(this@MainActivity, currentState.rootPitchClass) { root ->
                    applyNewState(currentState.copy(rootPitchClass = root))
                }
            }

            override fun onPickScale() {
                PickersAndDrawers.showScalePicker(
                    this@MainActivity,
                    currentState.scaleId,
                    currentState.customScaleMask
                ) { scaleId, customMask ->
                    applyNewState(currentState.copy(scaleId = scaleId, customScaleMask = customMask))
                }
            }

            override fun onArticulationSelected(mode: ArticulationMode) {
                applyNewState(currentState.copy(articulation = mode))
            }

            override fun onToggleMpe() {
                val nextMpe = !currentState.mpeEnabled
                applyNewState(currentState.copy(mpeEnabled = nextMpe))
            }

            override fun onToggleScaleLock() {
                applyNewState(currentState.copy(scaleLock = !currentState.scaleLock))
            }

            override fun onToggleVibrato() {
                applyNewState(currentState.copy(vibratoEnabled = !currentState.vibratoEnabled))
            }

            override fun onToggleSustain() {
                sustainActive = !sustainActive
                nativeEngine.setSustain(sustainActive)
                refreshTopBar()
            }

            override fun onCycleBendRange() {
                if (currentState.mpeEnabled) {
                    val options = floatArrayOf(48f, 24f, 12f, 2f)
                    val curIdx = options.indexOfFirst { it == currentState.mpeBendRange }.let { if (it < 0) 0 else it }
                    val next = options[(curIdx + 1) % options.size]
                    applyNewState(currentState.copy(mpeBendRange = next))
                } else {
                    val options = floatArrayOf(2f, 12f, 24f, 48f)
                    val curIdx = options.indexOfFirst { it == currentState.stdBendRange }.let { if (it < 0) 0 else it }
                    val next = options[(curIdx + 1) % options.size]
                    applyNewState(currentState.copy(stdBendRange = next))
                }
            }

            override fun onPanic() {
                sustainActive = false
                nativeEngine.triggerPanic()
                refreshTopBar()
                surfaceView.requestRenderFrame()
                Toast.makeText(this@MainActivity, "MIDI Panic: All Notes Off", Toast.LENGTH_SHORT).show()
            }

            override fun onPresetDelta(delta: Int) {
                if (presets.isEmpty()) return
                val nextIdx = ((currentPresetIndex + delta) % presets.size + presets.size) % presets.size
                loadPresetAt(nextIdx)
            }

            override fun onOpenPresetPicker() {
                PickersAndDrawers.showPresetPicker(
                    this@MainActivity,
                    presets,
                    currentPresetIndex,
                    onSelect = { idx -> loadPresetAt(idx) },
                    onSaveNew = { name ->
                        presetRepo.saveUserPreset(name, currentState)
                        presets = presetRepo.getAllPresets()
                        currentPresetIndex = (presets.size - 1).coerceAtLeast(0)
                        presetRepo.saveLastState(currentState, currentPresetIndex)
                        refreshTopBar()
                    },
                    onDelete = { id ->
                        presetRepo.deleteUserPreset(id)
                        presets = presetRepo.getAllPresets()
                        currentPresetIndex = currentPresetIndex.coerceIn(0, (presets.size - 1).coerceAtLeast(0))
                        presetRepo.saveLastState(currentState, currentPresetIndex)
                        refreshTopBar()
                    }
                )
            }
        }

        rightStrip.actions = object : RightUtilityStrip.Actions {
            override fun onSwitchSurfaceMode() {
                PickersAndDrawers.showSurfaceModePicker(this@MainActivity, currentState.surfaceMode) { mode ->
                    applyNewState(currentState.copy(surfaceMode = mode))
                }
            }

            override fun onOpenConnections() {
                PickersAndDrawers.showConnectionsAndMonitorDialog(
                    this@MainActivity,
                    nativeEngine,
                    transportManager,
                    onRequestBlePermissions = { requestBlePermissionsIfNeeded() }
                )
            }

            override fun onOpenSettings() {
                PickersAndDrawers.showInstrumentSettingsDialog(this@MainActivity, currentState) { updated ->
                    applyNewState(updated)
                }
            }

            override fun onQuickPanic() {
                sustainActive = false
                nativeEngine.triggerPanic()
                refreshTopBar()
                surfaceView.requestRenderFrame()
            }
        }
    }

    private fun loadPresetAt(index: Int) {
        val p = presets.getOrNull(index) ?: return
        currentPresetIndex = index
        val next = if (currentState.autoOctave) {
            p.state.copy(autoOctave = true)
        } else {
            p.state.copy(autoOctave = false, octave = currentState.octave)
        }
        applyNewState(next)
    }

    private fun applyNewState(state: InstrumentState, save: Boolean = true) {
        currentState = state
        transportManager.lastConfigState = state
        nativeEngine.applyConfig(state)
        surfaceView.updateInstrumentState(state)
        rightStrip.updateSurfaceMode(state.surfaceMode)
        refreshTopBar()
        if (save) {
            presetRepo.saveLastState(state, currentPresetIndex)
        }
    }

    private fun refreshTopBar() {
        val name = presets.getOrNull(currentPresetIndex)?.name ?: "Custom"
        topBar.bindState(currentState, currentPresetIndex, presets.size.coerceAtLeast(1), name, sustainActive)
        topBar.updateConnectionBadge(
            transportManager.usbConnected,
            transportManager.rtpConnected,
            transportManager.bleConnected
        )
    }

    private fun requestBlePermissionsIfNeeded() {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val needed = required.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isNotEmpty()) {
            blePermissionLauncher.launch(needed.toTypedArray())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveFullscreen()
            transportManager.rescanUsb(force = false)
        } else {
            // Prevent stuck notes if a system dialog steals window focus mid-performance
            sustainActive = false
            nativeEngine.triggerPanic()
            refreshTopBar()
            surfaceView.requestRenderFrame()
        }
    }

    override fun onResume() {
        super.onResume()
        transportManager.rescanUsb(force = false)
    }

    override fun onPause() {
        super.onPause()
        sustainActive = false
        nativeEngine.triggerPanic()
        refreshTopBar()
        surfaceView.requestRenderFrame()
    }

    override fun onDestroy() {
        super.onDestroy()
        watchdogHandler.removeCallbacks(usbWatchdogRunnable)
        nativeEngine.stop()
        transportManager.stopAll()
    }

    private fun enableImmersiveFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { ctl ->
                ctl.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                ctl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                )
        }
    }
}
