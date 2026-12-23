package com.geoshred.midi.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import androidx.core.content.ContextCompat
import com.geoshred.midi.engine.*
import com.geoshred.midi.midi.MidiTransportManager
import java.util.Locale
import kotlin.math.roundToInt

object PickersAndDrawers {

    fun showRootPicker(context: Context, currentRoot: Int, onSelected: (Int) -> Unit) {
        val names = InstrumentState.NOTE_NAMES
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Select Root Note")
            .setSingleChoiceItems(names, currentRoot.coerceIn(0, 11)) { dlg, which ->
                onSelected(which)
                dlg.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun showScalePicker(
        context: Context,
        currentScaleId: Int,
        currentCustomMask: Int,
        onSelected: (scaleId: Int, customMask: Int) -> Unit
    ) {
        val scales = ScalePreset.entries
        val labels = scales.map { "[${it.category}] ${it.displayName}" }.toTypedArray()
        val curIdx = scales.indexOfFirst { it.id == currentScaleId }.coerceAtLeast(0)

        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Select Scale / Indian Raga")
            .setSingleChoiceItems(labels, curIdx) { dlg, which ->
                val chosen = scales[which]
                dlg.dismiss()
                if (chosen == ScalePreset.CUSTOM) {
                    showCustomScaleBuilder(context, currentCustomMask) { mask ->
                        onSelected(ScalePreset.CUSTOM.id, mask)
                    }
                } else {
                    onSelected(chosen.id, currentCustomMask)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showCustomScaleBuilder(context: Context, initialMask: Int, onApply: (Int) -> Unit) {
        val intervals = arrayOf(
            "1 (Root)", "b2 (min 2nd)", "2 (Maj 2nd)", "b3 (min 3rd)",
            "3 (Maj 3rd)", "4 (Perf 4th)", "#4/b5 (Tritone)", "5 (Perf 5th)",
            "b6 (min 6th)", "6 (Maj 6th)", "b7 (min 7th)", "7 (Maj 7th)"
        )
        val checked = BooleanArray(12) { i -> i == 0 || ((initialMask and (1 shl i)) != 0) }
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Custom Scale Degrees")
            .setMultiChoiceItems(intervals, checked) { _, which, isChecked ->
                checked[which] = if (which == 0) true else isChecked
            }
            .setPositiveButton("Apply") { _, _ ->
                var mask = 1
                for (i in 1 until 12) if (checked[i]) mask = mask or (1 shl i)
                onApply(mask)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun showSurfaceModePicker(context: Context, current: SurfaceMode, onSelected: (SurfaceMode) -> Unit) {
        val modes = SurfaceMode.entries
        val labels = modes.map { it.label }.toTypedArray()
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Playing Surface Layout")
            .setSingleChoiceItems(labels, modes.indexOf(current).coerceAtLeast(0)) { dlg, which ->
                onSelected(modes[which])
                dlg.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun showPresetPicker(
        context: Context,
        presets: List<InstrumentPreset>,
        currentIndex: Int,
        onSelect: (Int) -> Unit,
        onSaveNew: (String) -> Unit,
        onDelete: (String) -> Unit
    ) {
        val labels = presets.mapIndexed { idx, p ->
            val tag = if (p.isBuiltIn) "" else " [User]"
            "${idx + 1}. ${p.name}$tag"
        }.toTypedArray()

        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("MIDI Instrument Presets")
            .setSingleChoiceItems(labels, currentIndex.coerceIn(0, (presets.size - 1).coerceAtLeast(0))) { dlg, which ->
                onSelect(which)
                dlg.dismiss()
            }
            .setPositiveButton("Save Current...") { _, _ ->
                val input = EditText(context).apply { hint = "Preset name (e.g. Live Lead MPE)" }
                AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Save Surface Preset")
                    .setView(input)
                    .setPositiveButton("Save") { _, _ ->
                        onSaveNew(input.text.toString())
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .setNeutralButton("Delete User Preset") { _, _ ->
                val cur = presets.getOrNull(currentIndex)
                if (cur != null && !cur.isBuiltIn) onDelete(cur.id)
                else Toast.makeText(context, "Built-in presets cannot be deleted.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun showConnectionsAndMonitorDialog(
        context: Context,
        nativeEngine: NativeEngine,
        transportManager: MidiTransportManager,
        onRequestBlePermissions: () -> Unit
    ) {
        val dp = { v: Int -> (v * context.resources.displayMetrics.density).toInt() }
        val root = ScrollView(context)
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.parseColor("#11161C"))
        }
        root.addView(container)

        val usbTitle = sectionTitle(context, "1. USB-C Direct MIDI (Primary — Lowest Latency)")
        val usbInfo = TextView(context).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
        }
        val usbHint = TextView(context).apply {
            text = "Tip: Connect your Android device to your computer via USB-C, swipe down the notification shade -> tap USB -> choose 'MIDI'."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11f
            setPadding(0, dp(4), 0, dp(8))
        }
        val usbBtnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val rescanBtn = Button(context).apply {
            text = "Rescan USB"
            setOnClickListener { transportManager.rescanUsb(force = true) }
        }
        val usbSettingsBtn = Button(context).apply {
            text = "USB / Dev Settings"
            setOnClickListener {
                try {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                } catch (_: Throwable) {
                    try { context.startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (_: Throwable) {}
                }
            }
        }
        val testNoteBtn = Button(context).apply {
            text = "Hold Test C4"
            setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { nativeEngine.sendTestNote(true, 60); true }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { nativeEngine.sendTestNote(false, 60); true }
                    else -> false
                }
            }
        }
        usbBtnRow.addView(rescanBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        usbBtnRow.addView(usbSettingsBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        usbBtnRow.addView(testNoteBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val compatUsbCheck = CheckBox(context).apply {
            text = "Compatibility USB Mode (Java JNI instead of native AMidi)"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 11.5f
            isChecked = transportManager.isUsbJavaCompatibilityEnabled()
            setOnCheckedChangeListener { _, checked ->
                transportManager.setUsbJavaCompatibilityEnabled(checked)
            }
        }

        container.addView(usbTitle)
        container.addView(usbInfo)
        container.addView(usbHint)
        container.addView(usbBtnRow)
        container.addView(compatUsbCheck)

        // 2. Wi-Fi RTP-MIDI
        container.addView(sectionTitle(context, "2. Wi-Fi RTP-MIDI (Windows rtpMIDI / AppleMIDI)"))
        val rtpStatus = TextView(context).apply {
            setTextColor(Color.parseColor("#67E8F9"))
            textSize = 12f
        }
        val rtpRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val prefs = context.getSharedPreferences("midi_conn", Context.MODE_PRIVATE)
        val ipInput = EditText(context).apply {
            hint = "Laptop IP (e.g. 192.168.1.50)"
            setText(prefs.getString("rtp_ip", ""))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        val portInput = EditText(context).apply {
            hint = "5004"
            setText(String.format(Locale.US, "%d", prefs.getInt("rtp_port", 5004)))
            setTextColor(Color.WHITE)
        }
        val rtpConnBtn = Button(context).apply {
            text = if (transportManager.rtpConnected) "Disconnect" else "Connect RTP"
            setOnClickListener {
                if (transportManager.rtpConnected) {
                    transportManager.disconnectRtp()
                } else {
                    val ip = ipInput.text.toString().trim()
                    val port = portInput.text.toString().toIntOrNull() ?: 5004
                    if (ip.isNotEmpty()) {
                        prefs.edit().putString("rtp_ip", ip).putInt("rtp_port", port).apply()
                        transportManager.connectRtp(ip, port)
                    }
                }
            }
        }
        rtpRow.addView(ipInput, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f))
        rtpRow.addView(portInput, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f))
        rtpRow.addView(rtpConnBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f))
        container.addView(rtpStatus)
        container.addView(rtpRow)

        // 3. BLE MIDI
        container.addView(sectionTitle(context, "3. Bluetooth LE MIDI"))
        val bleStatus = TextView(context).apply {
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 12f
        }
        val bleRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val bleScanBtn = Button(context).apply {
            text = "Scan BLE MIDI"
            setOnClickListener {
                if (!transportManager.hasBlePermissions()) {
                    onRequestBlePermissions()
                    return@setOnClickListener
                }
                transportManager.scanBle { list ->
                    if (list.isNotEmpty()) {
                        val canReadName = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                        val names = list.map { dev ->
                            val devName = if (canReadName) dev.name else null
                            "${devName ?: "BLE MIDI"} (${dev.address})"
                        }.toTypedArray()
                        AlertDialog.Builder(context)
                            .setTitle("Select BLE MIDI Device")
                            .setItems(names) { _, idx -> transportManager.connectBle(list[idx]) }
                            .show()
                    }
                }
            }
        }
        val bleDiscBtn = Button(context).apply {
            text = "Disconnect BLE"
            setOnClickListener { transportManager.disconnectBle() }
        }
        bleRow.addView(bleScanBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bleRow.addView(bleDiscBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        container.addView(bleStatus)
        container.addView(bleRow)

        // 4. Live MPE 16-Channel Monitor & Packet Hex Stream
        container.addView(sectionTitle(context, "4. Live MPE Channel Activity & MIDI Monitor"))
        val chMeter = TextView(context).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextColor(Color.parseColor("#4ADE80"))
        }
        val logBox = TextView(context).apply {
            typeface = Typeface.MONOSPACE
            textSize = 10.5f
            setTextColor(Color.parseColor("#E2E8F0"))
            setBackgroundColor(Color.parseColor("#080A0D"))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            minLines = 7
        }
        container.addView(chMeter)
        container.addView(logBox)

        val handler = Handler(Looper.getMainLooper())
        val packedLogs = ByteArray(32 * 4)
        val snapInts = IntArray(3 + 16 * 4)
        val snapFloats = FloatArray(13 + 16 * 5)
        var dialogActive = true

        val refresh = object : Runnable {
            override fun run() {
                if (!dialogActive) return
                val modePath = if (transportManager.amidiActive) "Native C++ AMidi" else "URGENT_AUDIO JNI"
                usbInfo.text = if (transportManager.usbConnected) {
                    "CONNECTED: ${transportManager.usbLabel} ($modePath)"
                } else {
                    "WAITING: ${transportManager.usbLabel}"
                }
                rtpStatus.text = "Status: ${transportManager.rtpLabel}"
                rtpConnBtn.text = if (transportManager.rtpConnected) "Disconnect" else "Connect RTP"
                bleStatus.text = "Status: ${transportManager.bleLabel}"

                nativeEngine.pollVisualSnapshot(0.016f, snapInts, snapFloats)
                val mask = snapInts[1]
                val sbCh = StringBuilder("Channels: ")
                for (c in 0 until 16) {
                    val on = (mask and (1 shl c)) != 0
                    sbCh.append(if (on) "[${c + 1}]" else " · ")
                }
                chMeter.text = sbCh.toString()

                val count = nativeEngine.pollMidiLogs(packedLogs)
                val sbLog = StringBuilder()
                val startIdx = maxOf(0, count - 10)
                for (i in count - 1 downTo startIdx) {
                    val len = packedLogs[i * 4 + 0].toInt() and 0xFF
                    val b0 = packedLogs[i * 4 + 1].toInt() and 0xFF
                    val b1 = packedLogs[i * 4 + 2].toInt() and 0xFF
                    val b2 = packedLogs[i * 4 + 3].toInt() and 0xFF
                    sbLog.append(decodeMidiMessage(len, b0, b1, b2)).append('\n')
                }
                logBox.text = if (sbLog.isEmpty()) "Touch the playing surface to inspect outgoing MIDI..." else sbLog.toString()
                handler.postDelayed(this, 80)
            }
        }
        handler.post(refresh)

        val dlg = AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("MIDI Connections & Live Monitor")
            .setView(root)
            .setOnDismissListener {
                dialogActive = false
                handler.removeCallbacks(refresh)
            }
            .setPositiveButton("Done", null)
            .show()
        dlg.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.72).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    fun showInstrumentSettingsDialog(
        context: Context,
        initialState: InstrumentState,
        onApply: (InstrumentState) -> Unit
    ) {
        var working = initialState
        val dp = { v: Int -> (v * context.resources.displayMetrics.density).toInt() }
        val scroll = ScrollView(context)
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.parseColor("#11161C"))
        }
        scroll.addView(col)

        // Surface & Tuning
        col.addView(sectionTitle(context, "Playing Surface & Tuning"))
        col.addView(spinnerRow(context, "Surface Layout", SurfaceMode.entries.map { it.label }, working.surfaceMode.ordinal) { idx ->
            working = working.copy(surfaceMode = SurfaceMode.entries[idx])
        })
        val tunings = TuningPreset.entries
        val curTun = tunings.indexOfFirst { it.id == working.tuningId }.coerceAtLeast(0)
        val intervalsEt = EditText(context).apply {
            setText(working.rowIntervals.take(7).joinToString(","))
            setTextColor(Color.parseColor("#4ADE80"))
            textSize = 12.5f
        }
        col.addView(spinnerRow(context, "String Tuning", tunings.map { it.displayName }, curTun) { idx ->
            val t = tunings[idx]
            working = working.copy(tuningId = t.id, baseOriginMidi = t.baseOriginMidi, rowIntervals = t.rowIntervals.copyOf())
            intervalsEt.setText(t.rowIntervals.take(7).joinToString(","))
        })
        val ivRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        ivRow.addView(TextView(context).apply {
            text = "Custom Row Intervals"
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12f
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.1f))
        ivRow.addView(intervalsEt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        col.addView(ivRow)

        col.addView(intStepperRow(context, "Rows / Strings (2-8)", working.numRows, 2, 8) { v ->
            working = working.copy(numRows = v)
        })
        col.addView(intStepperRow(context, "Visible Columns / Keys (8-24)", working.numCols, 8, 24) { v ->
            working = working.copy(numCols = v)
        })
        col.addView(intStepperRow(context, "Iso Grid Horiz Step (1-5)", working.gridHorizStep, 1, 5) { v ->
            working = working.copy(gridHorizStep = v)
        })
        col.addView(intStepperRow(context, "Iso Grid Vert Step (1-12)", working.gridVertStep, 1, 12) { v ->
            working = working.copy(gridVertStep = v)
        })
        col.addView(switchRow(context, "Flip Pitch Left/Right (Invert X)", working.invertX) { v ->
            working = working.copy(invertX = v)
        })
        col.addView(switchRow(context, "Flip Strings Top/Bottom (Invert Y)", working.invertY) { v ->
            working = working.copy(invertY = v)
        })
        col.addView(switchRow(context, "Cross-String Legato Slide", working.crossStringLegato) { v ->
            working = working.copy(crossStringLegato = v)
        })
        col.addView(switchRow(context, "Hide Out-of-Scale Labels", working.hideOutOfScaleLabels) { v ->
            working = working.copy(hideOutOfScaleLabels = v)
        })

        // Microtonal & Rounding & Vibrato
        col.addView(sectionTitle(context, "Musical Intelligence & Expression"))
        val micros = MicrotonalPreset.entries
        val curMicro = micros.indexOfFirst { it.id == working.microtonalId }.coerceAtLeast(0)
        col.addView(spinnerRow(context, "Microtonal Intonation", micros.map { it.displayName }, curMicro) { idx ->
            working = working.copy(microtonalId = micros[idx].id)
        })
        col.addView(floatSliderRow(context, "Slide Softness / Glide (ms)", working.glideTimeMs, 0.0f, 70.0f) { v ->
            working = working.copy(glideTimeMs = v)
        })
        col.addView(floatSliderRow(context, "Rounding Settle Speed (Round)", working.roundRateHz, 2.0f, 20.0f) { v ->
            working = working.copy(roundRateHz = v)
        })
        col.addView(floatSliderRow(context, "Vibrato Depth", working.vibratoDepth, 0.2f, 2.0f) { v ->
            working = working.copy(vibratoDepth = v)
        })
        col.addView(floatSliderRow(context, "Rounding Threshold (semis)", working.snapThreshold, 0.12f, 0.50f) { v ->
            working = working.copy(snapThreshold = v)
        })
        col.addView(floatSliderRow(context, "Rounding Pull Strength", working.snapStrength, 0.0f, 1.0f) { v ->
            working = working.copy(snapStrength = v)
        })
        col.addView(floatSliderRow(context, "Hysteresis (semis)", working.hysteresisSemis, 0.04f, 0.30f) { v ->
            working = working.copy(hysteresisSemis = v)
        })

        // Touch, Velocity & Pressure
        col.addView(sectionTitle(context, "Touch, Velocity & CC74"))
        col.addView(spinnerRow(context, "Velocity Mode", VelocityMode.entries.map { it.label }, working.velocityMode.ordinal) { idx ->
            working = working.copy(velocityMode = VelocityMode.entries[idx])
        })
        col.addView(intStepperRow(context, "Fixed Velocity (1-127)", working.fixedVelocity, 20, 127, step = 5) { v ->
            working = working.copy(fixedVelocity = v)
        })
        col.addView(spinnerRow(context, "CC74 Vertical Mode", Cc74Mode.entries.map { it.label }, working.cc74Mode.ordinal) { idx ->
            working = working.copy(cc74Mode = Cc74Mode.entries[idx])
        })
        col.addView(switchRow(context, "S Pen Channel Pressure (4096-lvl)", working.sPenAftertouch) { v ->
            working = working.copy(sPenAftertouch = v)
        })
        col.addView(switchRow(context, "Finger Capacitive Aftertouch", working.fingerAftertouch) { v ->
            working = working.copy(fingerAftertouch = v)
        })

        // MPE & MIDI Configuration
        col.addView(sectionTitle(context, "MPE & MIDI Routing"))
        col.addView(intStepperRow(context, "Max Simultaneous Voices (1=Mono)", working.maxVoices, 1, 15) { v ->
            working = working.copy(maxVoices = v)
        })
        col.addView(intStepperRow(context, "Standard Mode Channel (1-16)", working.stdChannel + 1, 1, 16) { v ->
            working = working.copy(stdChannel = v - 1)
        })
        col.addView(intStepperRow(context, "Master Whammy Range (semis)", working.masterWhammyRange.toInt(), 2, 48, step = 2) { v ->
            working = working.copy(masterWhammyRange = v.toFloat())
        })
        col.addView(switchRow(context, "Add Whammy Directly to Members (Non-MPE VST)", working.addWhammyToMembers) { v ->
            working = working.copy(addWhammyToMembers = v)
        })

        val dlg = AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Instrument, Tuning & MPE Settings")
            .setView(scroll)
            .setPositiveButton("Apply") { _, _ ->
                val parsed = intervalsEt.text.toString()
                    .split(",")
                    .mapNotNull { it.trim().toIntOrNull()?.coerceIn(1, 12) }
                if (parsed.isNotEmpty()) {
                    val customArr = working.rowIntervals.copyOf()
                    for (i in 0 until minOf(8, parsed.size)) customArr[i] = parsed[i]
                    working = working.copy(rowIntervals = customArr)
                }
                onApply(working)
            }
            .setNegativeButton("Cancel", null)
            .show()
        dlg.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.74).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun decodeMidiMessage(len: Int, b0: Int, b1: Int, b2: Int): String {
        val ch = (b0 and 0x0F) + 1
        val hi = b0 and 0xF0
        val hex = if (len == 2) String.format(Locale.US, "%02X %02X", b0, b1) else String.format(Locale.US, "%02X %02X %02X", b0, b1, b2)
        val desc = when (hi) {
            0x90 -> if (b2 > 0) "Ch$ch NoteOn  note=$b1 vel=$b2" else "Ch$ch NoteOff note=$b1"
            0x80 -> "Ch$ch NoteOff note=$b1"
            0xE0 -> {
                val pb = b1 or (b2 shl 7)
                "Ch$ch PitchBend val=$pb"
            }
            0xB0 -> "Ch$ch CC#$b1 val=$b2"
            0xD0 -> "Ch$ch ChPressure val=$b1"
            else -> "Msg"
        }
        return "$hex  |  $desc"
    }

    private fun sectionTitle(context: Context, title: String): TextView = TextView(context).apply {
        text = title
        textSize = 13f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#38BDF8"))
        setPadding(0, 18, 0, 8)
    }

    private fun spinnerRow(
        context: Context,
        label: String,
        items: List<String>,
        selectedIndex: Int,
        onChanged: (Int) -> Unit
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 6, 0, 6)
        }
        val tv = TextView(context).apply {
            text = label
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12.5f
        }
        val spinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, items)
            setSelection(selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
            var firstFire = true
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    if (firstFire) {
                        firstFire = false
                        return
                    }
                    onChanged(pos)
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        row.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.1f))
        row.addView(spinner, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun switchRow(context: Context, label: String, initial: Boolean, onChanged: (Boolean) -> Unit): Switch {
        return Switch(context).apply {
            text = label
            isChecked = initial
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12.5f
            setPadding(0, 8, 0, 8)
            setOnCheckedChangeListener { _, checked -> onChanged(checked) }
        }
    }

    private fun intStepperRow(
        context: Context,
        label: String,
        initial: Int,
        min: Int,
        max: Int,
        step: Int = 1,
        onChanged: (Int) -> Unit
    ): LinearLayout {
        var cur = initial
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 4, 0, 4)
        }
        val tv = TextView(context).apply {
            text = label
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12.5f
        }
        val valTv = TextView(context).apply {
            text = String.format(Locale.US, "%d", cur)
            setTextColor(Color.parseColor("#4ADE80"))
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            textSize = 13f
        }
        val minus = Button(context).apply {
            text = "-"
            setOnClickListener {
                cur = (cur - step).coerceIn(min, max)
                valTv.text = String.format(Locale.US, "%d", cur)
                onChanged(cur)
            }
        }
        val plus = Button(context).apply {
            text = "+"
            setOnClickListener {
                cur = (cur + step).coerceIn(min, max)
                valTv.text = String.format(Locale.US, "%d", cur)
                onChanged(cur)
            }
        }
        row.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f))
        row.addView(minus, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.6f))
        row.addView(valTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f))
        row.addView(plus, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.6f))
        return row
    }

    private fun floatSliderRow(
        context: Context,
        label: String,
        initial: Float,
        min: Float,
        max: Float,
        onChanged: (Float) -> Unit
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 6, 0, 6)
        }
        val tv = TextView(context).apply {
            text = String.format(Locale.US, "%s: %.2f", label, initial)
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12f
        }
        val bar = SeekBar(context).apply {
            this.max = 100
            progress = (((initial - min) / (max - min)) * 100f).roundToInt().coerceIn(0, 100)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val v = min + (p / 100f) * (max - min)
                    tv.text = String.format(Locale.US, "%s: %.2f", label, v)
                    onChanged(v)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        row.addView(tv)
        row.addView(bar)
        return row
    }
}
