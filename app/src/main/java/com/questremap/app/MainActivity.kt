package com.questremap.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager
import android.os.Bundle
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.questremap.app.engine.RemappingEngine
import com.questremap.app.input.ControllerInputMonitor
import com.questremap.app.input.InputReading
import com.questremap.app.model.Control
import com.questremap.app.model.ControllerProfile
import com.questremap.app.model.Hand
import com.questremap.app.storage.ProfileRepository
import com.questremap.app.ui.ControllerDiagramView
import com.questremap.app.ui.ControllerMonitorView
import com.questremap.app.ui.ControllerVisualState
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

class MainActivity : Activity() {
    private class LiveControllerState(val hand: Hand) {
        var deviceId: Int? = null
        var deviceName: String? = null
        var axes: Set<Int> = emptySet()
        val pressed = linkedSetOf<Control>()
        val observedButtons = linkedSetOf<Control>()
        var stickX: Float? = null
        var stickY: Float? = null
        var trigger: Float? = null
        var grip: Float? = null
        val lastHistoryValues = mutableMapOf<Control, Float>()

        fun clearReadings() {
            pressed.clear()
            observedButtons.clear()
            stickX = null
            stickY = null
            trigger = null
            grip = null
            lastHistoryValues.clear()
        }
    }

    private lateinit var repository: ProfileRepository
    private lateinit var inputMonitor: ControllerInputMonitor
    private lateinit var inputManager: InputManager
    private var profiles = mutableListOf<ControllerProfile>()
    private var activeId = ""
    private var remappingEnabled = true
    private var currentScreen = Screen.DASHBOARD
    private var selectedHand = Hand.RIGHT
    private var selectedControl = Control.A
    private var lastInput = "Press a controller button while this screen is open to test app-focused input."
    private var deviceSummary = ""
    private var loadWarning: String? = null
    private var inputStatusView: TextView? = null
    private val pressedControls = mutableSetOf<Control>()
    private var leftTriggerValue: Float? = null
    private var rightTriggerValue: Float? = null
    private var leftGripValue: Float? = null
    private var rightGripValue: Float? = null
    private var liveMonitorView: TextView? = null
    private var leftTriggerMeter: TextView? = null
    private var leftGripMeter: TextView? = null
    private var rightTriggerMeter: TextView? = null
    private var rightGripMeter: TextView? = null
    private val controllerStates = Hand.entries.associateWith(::LiveControllerState)
    private val eventHistory = ArrayDeque<String>()
    private var physicalEventSummary = "Waiting for a physical controller event delivered to this app."
    private var translatedEventSummary = "No app-local translation has been observed."
    private val monitorViews = mutableMapOf<Hand, ControllerMonitorView>()
    private var physicalEventView: TextView? = null
    private var translatedEventView: TextView? = null
    private var eventHistoryView: TextView? = null
    private var controllerEditorView: ControllerDiagramView? = null

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = updateDevices()
        override fun onInputDeviceRemoved(deviceId: Int) = updateDevices()
        override fun onInputDeviceChanged(deviceId: Int) = updateDevices()
    }

    private enum class Screen(val title: String) {
        DASHBOARD("Dashboard"),
        EDITOR("Controller Editor"),
        PROFILES("Profiles"),
        SETTINGS("Settings"),
        COMPATIBILITY("Compatibility"),
        INPUT_TEST("Input Test"),
        ABOUT("About")
    }

    private val profile: ControllerProfile
        get() = profiles.firstOrNull { it.id == activeId } ?: profiles.first()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(15, 17, 31)
        window.navigationBarColor = Color.rgb(15, 17, 31)
        repository = ProfileRepository(this)
        inputMonitor = ControllerInputMonitor(this)
        inputManager = getSystemService(Context.INPUT_SERVICE) as InputManager
        profiles = repository.loadProfiles()
        loadWarning = repository.loadWarning
        activeId = repository.activeProfileId()?.takeIf { id -> profiles.any { it.id == id } }
            ?: profiles.first().id
        remappingEnabled = repository.isRemappingEnabled()
        repository.setActiveProfile(activeId)
        updateDevices()
        inputManager.registerInputDeviceListener(deviceListener, null)
        render()
    }

    override fun onDestroy() {
        inputManager.unregisterInputDeviceListener(deviceListener)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (::inputMonitor.isInitialized) updateDevices()
    }

    private fun updateDevices() {
        if (::inputMonitor.isInitialized) {
            deviceSummary = inputMonitor.describeDevices()
            refreshControllerConnections()
            if (currentScreen == Screen.DASHBOARD ||
                currentScreen == Screen.SETTINGS ||
                currentScreen == Screen.COMPATIBILITY ||
                currentScreen == Screen.INPUT_TEST
            ) render()
        }
    }

    private fun refreshControllerConnections() {
        val devices = inputMonitor.controllerDevices()
        Hand.entries.forEach { hand ->
            val state = controllerStates.getValue(hand)
            val device = devices.firstOrNull { it.hand == hand }
            if (state.deviceId != device?.id) {
                if (state.deviceId != null) {
                    addHistory("${hand.title} controller disconnected.")
                }
                pressedControls.removeAll(state.pressed)
                state.clearReadings()
                if (device != null) {
                    addHistory("${hand.title} controller detected: ${device.name}.")
                }
                when (hand) {
                    Hand.LEFT -> {
                        leftTriggerValue = null
                        leftGripValue = null
                    }
                    Hand.RIGHT -> {
                        rightTriggerValue = null
                        rightGripValue = null
                    }
                }
            }
            state.deviceId = device?.id
            state.deviceName = device?.name
            state.axes = device?.axes ?: emptySet()
        }
        refreshInputDashboard()
    }

    private fun visualState(state: LiveControllerState) = ControllerVisualState(
        hand = state.hand,
        connected = state.deviceId != null,
        deviceName = state.deviceName,
        pressed = state.pressed.toSet(),
        observedButtons = state.observedButtons.toSet(),
        stickX = state.stickX,
        stickY = state.stickY,
        trigger = state.trigger,
        grip = state.grip,
        stickAvailable = inputMonitor.stickAxes(state.hand, state.axes) != null,
        triggerAvailable = inputMonitor.triggerAxis(state.hand, state.axes) != null,
        gripAvailable = inputMonitor.gripAxis(state.hand, state.axes) != null
    )

    private fun refreshInputDashboard() {
        Hand.entries.forEach { hand ->
            monitorViews[hand]?.state = visualState(controllerStates.getValue(hand))
        }
        physicalEventView?.text = physicalEventSummary
        translatedEventView?.text = translatedEventSummary
        eventHistoryView?.text = historyText()
        updateLiveMonitor()
        controllerEditorView?.apply {
            pressedControls = this@MainActivity.pressedControls.toSet()
            leftTriggerValue = this@MainActivity.leftTriggerValue
            rightTriggerValue = this@MainActivity.rightTriggerValue
            leftGripValue = this@MainActivity.leftGripValue
            rightGripValue = this@MainActivity.rightGripValue
        }
    }

    private fun stickWaiting(state: LiveControllerState): String = when {
        state.deviceId == null -> "not connected"
        !visualState(state).stickAvailable -> "not exposed"
        else -> "waiting"
    }

    private fun physicalButtons(hand: Hand): List<Control> = when (hand) {
        Hand.LEFT -> listOf(
            Control.X, Control.Y, Control.LEFT_TRIGGER, Control.LEFT_GRIP, Control.LEFT_STICK_CLICK
        )
        Hand.RIGHT -> listOf(
            Control.A, Control.B, Control.RIGHT_TRIGGER, Control.RIGHT_GRIP, Control.RIGHT_STICK_CLICK
        )
    }

    private fun formatAxis(value: Float): String = "%.2f".format(Locale.US, value)

    private fun historyText(): String =
        if (eventHistory.isEmpty()) {
            "No controller events observed yet. Events appear here only when Android delivers them to this app."
        } else {
            eventHistory.joinToString(separator = "\n")
        }

    private fun addHistory(message: String) {
        val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date())
        eventHistory.addFirst("$time  $message")
        while (eventHistory.size > MAX_HISTORY_ITEMS) eventHistory.removeLast()
    }

    private fun render() {
        inputStatusView = null
        liveMonitorView = null
        leftTriggerMeter = null
        leftGripMeter = null
        rightTriggerMeter = null
        rightGripMeter = null
        physicalEventView = null
        translatedEventView = null
        eventHistoryView = null
        monitorViews.clear()
        controllerEditorView = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        root.addView(buildHeader(), LinearLayout.LayoutParams(MATCH, WRAP))
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(20), dp(8), dp(20), dp(18))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(20))
        }
        when (currentScreen) {
            Screen.DASHBOARD -> buildDashboard(content)
            Screen.EDITOR -> buildEditor(content)
            Screen.PROFILES -> buildProfiles(content)
            Screen.SETTINGS -> buildSettings(content)
            Screen.COMPATIBILITY -> buildCompatibility(content)
            Screen.INPUT_TEST -> buildInputTest(content)
            Screen.ABOUT -> buildAbout(content)
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(buildNavigation(), LinearLayout.LayoutParams(MATCH, WRAP))
        setContentView(root)
    }

    private fun buildHeader(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(22), dp(17), dp(22), dp(12))
        val brand = column(0)
        brand.addView(label("QUESTREMAP", 20f, WHITE, bold = true))
        brand.addView(label("Your controllers, your controls.", 12f, MUTED))
        addView(brand, LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(pill(if (remappingEnabled) "APP TEST ON" else "APP TEST OFF",
            if (remappingEnabled) PURPLE else MUTED))
    }

    private fun buildNavigation(): View {
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(8), dp(4), dp(10))
            background = rounded(SURFACE, 0)
        }
        Screen.entries.forEach { screen ->
            val selected = screen == currentScreen
            val item = TextView(this).apply {
                text = screen.title
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(if (selected) WHITE else MUTED)
                setPadding(dp(8), dp(9), dp(8), dp(9))
                if (selected) background = rounded(0xff292647.toInt(), 14)
                setOnClickListener {
                    currentScreen = screen
                    render()
                }
            }
            nav.addView(item, LinearLayout.LayoutParams(WRAP, WRAP))
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            setBackgroundColor(SURFACE)
            addView(nav, ViewGroup.LayoutParams(WRAP, WRAP))
        }
    }

    private fun buildDashboard(parent: LinearLayout) {
        parent.addView(sectionHeading("Your remap workspace", "Changes are stored on this device."))
        loadWarning?.let { parent.addView(noteCard(it, WARNING)) }

        val statusCard = card()
        statusCard.addView(label("CURRENT PROFILE", 11f, MUTED, bold = true))
        statusCard.addView(label(profile.name, 24f, WHITE, bold = true).apply {
            setPadding(0, dp(5), 0, dp(4))
        })
        statusCard.addView(label(
            if (remappingEnabled) "Remapping engine enabled for QuestRemap's own input test."
            else "Remapping engine paused; original inputs are shown in this app.",
            13f, if (remappingEnabled) GOOD else MUTED
        ))
        val actions = row()
        actions.addView(actionButton("Edit controllers", true) {
            currentScreen = Screen.EDITOR
            render()
        }, weighted())
        actions.addView(actionButton("Manage profiles") {
            currentScreen = Screen.PROFILES
            render()
        }, weighted(dp(8)))
        statusCard.addView(actions)
        statusCard.addView(actionButton("Open live controller test", true) {
            currentScreen = Screen.INPUT_TEST
            render()
        }.apply { setPadding(dp(8), dp(4), dp(8), dp(4)) })
        parent.addView(statusCard)

        parent.addView(sectionHeading("Controller status", "Android input devices visible to this app"))
        val devices = card()
        devices.addView(label(deviceSummary, 13f, TEXT))
        devices.addView(label(
            "Device discovery does not mean system-wide remapping is available.",
            11f, MUTED
        ).apply { setPadding(0, dp(8), 0, 0) })
        parent.addView(devices)

        parent.addView(sectionHeading("At a glance", "Independent controller layouts"))
        val mappingCard = card()
        listOf(Hand.LEFT, Hand.RIGHT).forEach { hand ->
            val count = RemappingEngine.mappingsFor(profile, hand).count { it.enabled }
            val connected = controllerStates.getValue(hand).deviceId != null
            mappingCard.addView(label(
                "${hand.title} controller  ·  ${if (connected) "connected to Android" else "not detected"}  ·  $count active mapping(s)",
                14f, TEXT
            )
                .apply { setPadding(0, dp(4), 0, dp(4)) })
        }
        mappingCard.addView(label(
            "Profiles remain local. QuestRemap cannot change controls inside other games.",
            12f, WARNING
        ).apply { setPadding(0, dp(9), 0, 0) })
        parent.addView(mappingCard)
    }

    private fun buildEditor(parent: LinearLayout) {
        parent.addView(sectionHeading("Controller editor", "Select a physical control, then choose its output."))
        parent.addView(actionButton("Open live controller test") {
            currentScreen = Screen.INPUT_TEST
            render()
        })
        val hands = row()
        listOf(Hand.LEFT, Hand.RIGHT).forEach { hand ->
            hands.addView(actionButton("${hand.title} controller", selectedHand == hand) {
                selectedHand = hand
                selectedControl = controlsForEditor(hand).first()
                render()
            }, weighted(if (hand == Hand.RIGHT) dp(8) else 0))
        }
        parent.addView(hands)
        val diagramCard = card()
        val diagram = ControllerDiagramView(this).apply {
            hand = selectedHand
            profile = this@MainActivity.profile
            selectedControl = this@MainActivity.selectedControl
            globallyEnabled = remappingEnabled
            pressedControls = this@MainActivity.pressedControls
            leftTriggerValue = this@MainActivity.leftTriggerValue
            rightTriggerValue = this@MainActivity.rightTriggerValue
            leftGripValue = this@MainActivity.leftGripValue
            rightGripValue = this@MainActivity.rightGripValue
            onControlSelected = { control ->
                selectedControl = control
                render()
            }
        }
        controllerEditorView = diagram
        diagramCard.addView(diagram, LinearLayout.LayoutParams(MATCH, dp(235)))
        diagramCard.addView(label("Tap a highlighted control on the controller diagram.", 12f, MUTED)
            .apply { gravity = Gravity.CENTER; setPadding(0, dp(5), 0, dp(3)) })
        parent.addView(diagramCard)

        val controlCard = card()
        val selectedMapping = profile.mappings.firstOrNull { it.source == selectedControl }
        val assigned = if (selectedMapping?.enabled == false || !remappingEnabled) {
            selectedControl
        } else selectedMapping?.target ?: selectedControl
        controlCard.addView(label("PHYSICAL INPUT", 11f, MUTED, bold = true))
        controlCard.addView(label(selectedControl.label, 21f, WHITE, bold = true)
            .apply { setPadding(0, dp(3), 0, dp(12)) })
        controlCard.addView(label("Assigned output", 12f, MUTED))
        val choose = actionButton(assigned.label, true) { showOutputPicker(selectedControl) }
        choose.setCompoundDrawablesWithIntrinsicBounds(0, 0, 0, 0)
        controlCard.addView(choose, LinearLayout.LayoutParams(MATCH, WRAP))
        if (selectedMapping != null) {
            val enabledSwitch = Switch(this).apply {
                text = "Enable this mapping"
                setTextColor(TEXT)
                isChecked = selectedMapping.enabled
                setOnCheckedChangeListener { _, checked ->
                    RemappingEngine.setEnabled(profile, selectedControl, checked)
                    persist()
                    render()
                }
            }
            controlCard.addView(enabledSwitch)
        }
        controlCard.addView(label(
            "Mappings are one-step: outputs are not fed back into the engine, so swaps and cycles stay safe.",
            11f, MUTED
        ).apply { setPadding(0, dp(6), 0, 0) })
        parent.addView(controlCard)

        parent.addView(sectionHeading(
            "All ${selectedHand.title.lowercase()} controls",
            "Includes button, stick-direction, and analog-axis inputs"
        ))
        val controlsCard = card()
        controlsForEditor(selectedHand).forEach { control ->
            val mapping = profile.mappings.firstOrNull { it.source == control }
            val output = if (mapping?.enabled == true && remappingEnabled) mapping.target else control
            val controlRow = row().apply { gravity = Gravity.CENTER_VERTICAL }
            val controlButton = actionButton("${control.label}  →  ${output.label}",
                control == selectedControl || mapping != null) {
                selectedControl = control
                render()
            }
            controlRow.addView(controlButton, LinearLayout.LayoutParams(0, WRAP, 1f))
            if (mapping != null) {
                val toggle = Switch(this).apply {
                    isChecked = mapping.enabled
                    contentDescription = "Enable ${control.label} mapping"
                    setOnCheckedChangeListener { _, checked ->
                        RemappingEngine.setEnabled(profile, control, checked)
                        persist()
                        render()
                    }
                }
                controlRow.addView(toggle)
            }
            controlsCard.addView(controlRow)
        }
        parent.addView(controlsCard)

        val conflictList = RemappingEngine.conflicts(profile)
        if (conflictList.isNotEmpty()) {
            parent.addView(noteCard(
                "Output conflict: ${conflictList.joinToString { conflict ->
                    "${conflict.output.label} is assigned by ${conflict.sources.joinToString { it.label }}"
                }}. Multiple physical inputs may produce the same output in the app test.",
                WARNING
            ))
        }

        parent.addView(sectionHeading("Live input test", "Only events delivered to this focused app are tested"))
        val testCard = card()
        inputStatusView = label(lastInput, 13f, TEXT)
        testCard.addView(inputStatusView)
        liveMonitorView = label(
            liveButtonStatus(),
            13f, GOOD
        ).apply { setPadding(0, dp(10), 0, 0) }
        testCard.addView(liveMonitorView)
        leftTriggerMeter = analogMeter("Left trigger", leftTriggerValue)
        leftGripMeter = analogMeter("Left grip", leftGripValue)
        rightTriggerMeter = analogMeter("Right trigger", rightTriggerValue)
        rightGripMeter = analogMeter("Right grip", rightGripValue)
        testCard.addView(leftTriggerMeter)
        testCard.addView(leftGripMeter)
        testCard.addView(rightTriggerMeter)
        testCard.addView(rightGripMeter)
        testCard.addView(label(
            "Buttons and analog axes vary by firmware and may not be exposed to Android apps. Analog values are observed unchanged; translation is app-local.",
            11f, MUTED
        ).apply { setPadding(0, dp(8), 0, 0) })
        parent.addView(testCard)
    }

    private fun buildProfiles(parent: LinearLayout) {
        parent.addView(sectionHeading("Profiles", "Keep separate layouts for different needs."))
        parent.addView(actionButton("+  Create profile", true) { createProfile() })
        val transferActions = row()
        transferActions.addView(actionButton("Import profile") { launchProfileImport() }, weighted())
        transferActions.addView(actionButton("Export profiles") { launchProfileExport() }, weighted(dp(8)))
        parent.addView(transferActions)
        profiles.forEach { item ->
            val profileCard = card()
            val title = row().apply { gravity = Gravity.CENTER_VERTICAL }
            val details = column(0)
            details.addView(label(item.name, 18f, WHITE, bold = true))
            details.addView(label(
                "${item.mappings.size} mapping(s)  ·  ${if (item.id == activeId) "Active" else "Saved locally"}",
                12f, if (item.id == activeId) PURPLE else MUTED
            ).apply { setPadding(0, dp(3), 0, 0) })
            title.addView(details, LinearLayout.LayoutParams(0, WRAP, 1f))
            if (item.id != activeId) {
                title.addView(actionButton("Use", true) {
                    activeId = item.id
                    repository.setActiveProfile(activeId)
                    render()
                })
            }

            profileCard.addView(title)
            val actions = row()
            actions.addView(actionButton("Rename") { renameProfile(item) }, weighted())
            actions.addView(actionButton("Duplicate") { duplicateProfile(item) }, weighted(dp(6)))
            actions.addView(actionButton("Delete") { deleteProfile(item) }, weighted(dp(6)))
            profileCard.addView(actions)
            parent.addView(profileCard)
        }
        parent.addView(noteCard(
            "Changing profiles updates QuestRemap's local editor and input test only; it does not reconfigure other apps.",
            MUTED
        ))
    }

    private fun buildInputTest(parent: LinearLayout) {
        parent.addView(sectionHeading(
            "Controller testing dashboard",
            "Live values are shown only when Android delivers real events to QuestRemap."
        ))
        parent.addView(noteCard(
            "Physical input is observed in this focused app only. Axis labels follow Android's generic gamepad conventions and may not match Quest firmware semantics. The translated output is an app-local preview; QuestRemap does not inject events in other apps.",
            WARNING
        ))

        Hand.entries.forEach { hand ->
            val state = controllerStates.getValue(hand)
            val handCard = card()
            val heading = row().apply { gravity = Gravity.CENTER_VERTICAL }
            heading.addView(label("${hand.title} controller", 18f, WHITE, bold = true),
                LinearLayout.LayoutParams(0, WRAP, 1f))
            heading.addView(pill(
                if (state.deviceId != null) "CONNECTED" else "NOT DETECTED",
                if (state.deviceId != null) GOOD else MUTED
            ))
            handCard.addView(heading)
            handCard.addView(label(
                state.deviceName ?: "No Android-visible controller identified for this hand.",
                11f, MUTED
            ).apply { setPadding(0, dp(4), 0, dp(3)) })
            val handButtons = physicalButtons(hand)
            val observedCount = state.observedButtons.intersect(handButtons.toSet()).size
            handCard.addView(label(
                "Button events observed: $observedCount/${handButtons.size} · unseen buttons remain unknown",
                11f, MUTED
            ))
            val controllerView = ControllerMonitorView(this).apply {
                this.state = visualState(state)
                contentDescription = "${hand.title} controller live physical input visualization"
            }
            monitorViews[hand] = controllerView
            handCard.addView(controllerView, LinearLayout.LayoutParams(MATCH, dp(285)))
            handCard.addView(label(
                "Stick X: ${state.stickX?.let(::formatAxis) ?: stickWaiting(state)}   " +
                    "Y: ${state.stickY?.let(::formatAxis) ?: stickWaiting(state)}",
                12f, TEXT
            ).apply { setPadding(0, dp(4), 0, 0) })
            parent.addView(handCard)
        }

        val unknownDevices = inputMonitor.controllerDevices().filter { it.hand == null }
        if (unknownDevices.isNotEmpty()) {
            parent.addView(noteCard(
                "Android-visible controller(s) could not be assigned to a hand from their device names: " +
                    unknownDevices.joinToString { it.name } +
                    ". Events from these devices are logged as physical input but are not translated.",
                WARNING
            ))
        }

        parent.addView(sectionHeading("Physical event", "What Android actually delivered"))
        val physicalCard = card()
        physicalEventView = label(physicalEventSummary, 14f, TEXT)
        physicalCard.addView(physicalEventView)
        parent.addView(physicalCard)

        parent.addView(sectionHeading("App-local translated output", "Mapping preview only · not injected"))
        val translatedCard = card()
        translatedEventView = label(translatedEventSummary, 14f, PURPLE)
        translatedCard.addView(translatedEventView)
        translatedCard.addView(label(
            "This shows the configured destination for an observed event. Android does not let this ordinary app replace input in another app.",
            11f, MUTED
        ).apply { setPadding(0, dp(8), 0, 0) })
        parent.addView(translatedCard)

        parent.addView(sectionHeading("Input event history", "Most recent physical events first"))
        val historyCard = card()
        eventHistoryView = label(historyText(), 12f, TEXT)
        historyCard.addView(eventHistoryView)
        historyCard.addView(actionButton("Clear history") {
            eventHistory.clear()
            refreshInputDashboard()
        })
        parent.addView(historyCard)
        parent.addView(actionButton("Refresh connected controllers") {
            updateDevices()
            Toast.makeText(this, "Android controller list refreshed.", Toast.LENGTH_SHORT).show()
        })
    }

    private fun buildSettings(parent: LinearLayout) {
        parent.addView(sectionHeading("Settings", "Local controls and input diagnostics."))
        val toggleCard = card()
        val toggle = Switch(this).apply {
            text = "Enable remapping engine"
            textSize = 16f
            setTextColor(WHITE)
            isChecked = remappingEnabled
            setOnCheckedChangeListener { _, checked ->
                remappingEnabled = checked
                repository.setRemappingEnabled(checked)
                render()
            }
        }
        toggleCard.addView(toggle)
        toggleCard.addView(label(
            "This switch controls only QuestRemap's in-app input translation test. It does not enable a headset-wide service.",
            12f, MUTED
        ).apply { setPadding(0, dp(8), 0, 0) })
        parent.addView(toggleCard)

        parent.addView(sectionHeading("Android input devices", "Devices visible to the Android input framework"))
        val deviceCard = card()
        deviceCard.addView(label(deviceSummary, 13f, TEXT))
        deviceCard.addView(actionButton("Refresh device list") {
            updateDevices()
            Toast.makeText(this, "Input device list refreshed", Toast.LENGTH_SHORT).show()
        })
        parent.addView(deviceCard)

        parent.addView(sectionHeading("Safe reset", "Remove mappings from the active profile"))
        parent.addView(actionButton("Restore original mappings", false) {
            AlertDialog.Builder(this)
                .setTitle("Restore original mappings?")
                .setMessage("All mappings in ${profile.name} will be removed. Other profiles are unchanged.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Restore") { _, _ ->
                    RemappingEngine.restoreOriginal(profile)
                    persist()
                    render()
                }
                .show()
        })
        parent.addView(noteCard(
            "No special permissions are requested. Device discovery uses Android's public InputManager API.",
            GOOD
        ))
    }

    private fun buildAbout(parent: LinearLayout) {
        parent.addView(sectionHeading("About QuestRemap", "Your controllers, your controls."))
        val limitation = card()
        limitation.addView(label("System-wide remapping is not available to this app.", 19f, WHITE, bold = true))
        limitation.addView(label(
            "Android gives a normal app input events for its own focused window; it does not let the app replace controller events routed to another game. Event injection requires privileged system access. OpenXR bindings are app-specific. QuestRemap therefore offers profile editing, device discovery, and an in-app input test, but does not claim to remap games.",
            14f, TEXT
        ).apply { setPadding(0, dp(10), 0, 0) })
        parent.addView(limitation)
        parent.addView(sectionHeading("What can be tested", "Depends on Quest firmware and event exposure"))
        parent.addView(noteCard(
            "Standard gamepad button codes and joystick motion events may be reported to an Android app. Trigger, grip, thumbstick, and extra controller data can differ by device and runtime. Analog values are observed as delivered; no analog events are injected into other apps.",
            MUTED
        ))
        parent.addView(label(
            "No root, accessibility service, network access, account, personal-data collection, or system-file changes.",
            13f, GOOD
        ).apply { setPadding(dp(4), dp(12), dp(4), dp(8)) })
        loadWarning?.let { parent.addView(noteCard(it, WARNING)) }
    }

    private fun showOutputPicker(source: Control) {
        val choices = Control.entries.filter {
            RemappingEngine.isSupportedMapping(source, it)
        }
        AlertDialog.Builder(this)
            .setTitle("Output for ${source.hand.title} ${source.label}")
            .setItems(choices.map { it.label }.toTypedArray()) { _, index ->
                RemappingEngine.setMapping(profile, source, choices[index])
                persist()
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun launchProfileExport() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "questremap_profiles.json")
        }
        try {
            startActivityForResult(intent, REQUEST_EXPORT_PROFILES)
        } catch (exception: Exception) {
            Toast.makeText(this, "Cannot open the file picker: ${exception.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun launchProfileImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
        }
        try {
            startActivityForResult(intent, REQUEST_IMPORT_PROFILES)
        } catch (exception: Exception) {
            Toast.makeText(this, "Cannot open the file picker: ${exception.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data
        if (uri == null) {
            Toast.makeText(this, "No file was selected.", Toast.LENGTH_SHORT).show()
            return
        }
        when (requestCode) {
            REQUEST_EXPORT_PROFILES -> exportProfiles(uri)
            REQUEST_IMPORT_PROFILES -> importProfiles(uri)
        }
    }

    private fun exportProfiles(uri: Uri) {
        try {
            contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                val json = repository.exportJson(profiles, activeId, remappingEnabled)
                stream.write(json.toByteArray(Charsets.UTF_8))
            } ?: throw IOException("Android could not open that file for writing.")
            Toast.makeText(this, "Profiles exported successfully.", Toast.LENGTH_SHORT).show()
        } catch (exception: Exception) {
            AlertDialog.Builder(this)
                .setTitle("Export failed")
                .setMessage(exception.message ?: "The selected file could not be written.")
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun importProfiles(uri: Uri) {
        try {
            val json = contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } ?: throw IOException("Android could not open that file for reading.")
            when (val result = repository.importJson(json)) {
                is ProfileRepository.ImportResult.Error -> {
                    AlertDialog.Builder(this)
                        .setTitle("Import failed")
                        .setMessage(result.message)
                        .setPositiveButton("OK", null)
                        .show()
                }
                is ProfileRepository.ImportResult.Success -> {
                    AlertDialog.Builder(this)
                        .setTitle("Replace local profiles?")
                        .setMessage(
                            "Import ${result.profiles.size} profile(s) and set '${result.profiles.firstOrNull {
                                it.id == result.activeProfileId
                            }?.name ?: "the first profile"}' active?"
                        )
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Import") { _, _ ->
                            profiles = result.profiles.toMutableList()
                            activeId = result.activeProfileId
                            remappingEnabled = result.remappingEnabled
                            persist()
                            repository.setActiveProfile(activeId)
                            repository.setRemappingEnabled(remappingEnabled)
                            loadWarning = null
                            render()
                            Toast.makeText(this, "Profiles imported successfully.", Toast.LENGTH_SHORT).show()
                        }
                        .show()
                }
            }
        } catch (exception: Exception) {
            AlertDialog.Builder(this)
                .setTitle("Import failed")
                .setMessage(exception.message ?: "The selected file could not be read.")
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun createProfile() {
        showNameDialog("Create profile", "New profile", null) { name ->
            val created = ControllerProfile(UUID.randomUUID().toString(), name)
            profiles.add(created)
            activeId = created.id
            persist()
            repository.setActiveProfile(activeId)
            render()
        }
    }

    private fun renameProfile(item: ControllerProfile) {
        showNameDialog("Rename profile", item.name, item) { name ->
            item.name = name
            persist()
            render()
        }
    }

    private fun duplicateProfile(item: ControllerProfile) {
        showNameDialog("Duplicate profile", "${item.name} copy", null) { name ->
            val duplicate = item.copyProfile(UUID.randomUUID().toString(), name)
            profiles.add(duplicate)
            activeId = duplicate.id
            persist()
            repository.setActiveProfile(activeId)
            render()
        }
    }

    private fun deleteProfile(item: ControllerProfile) {
        if (profiles.size <= 1) {
            Toast.makeText(this, "Keep at least one profile.", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Delete ${item.name}?")
            .setMessage("This profile and its local mappings will be removed.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                profiles.removeAll { it.id == item.id }
                if (activeId == item.id) {
                    activeId = profiles.first().id
                    repository.setActiveProfile(activeId)
                }
                persist()
                render()
            }
            .show()
    }

    private fun showNameDialog(
        title: String,
        initial: String,
        ignoredProfile: ControllerProfile?,
        onSave: (String) -> Unit
    ) {
        val input = EditText(this).apply {
            setText(initial)
            setSingleLine(true)
            setTextColor(WHITE)
            setHintTextColor(MUTED)
            hint = "Profile name"
        }
        val wrapper = LinearLayout(this).apply {
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(input, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(wrapper)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                val collision = profiles.any {
                    it.id != ignoredProfile?.id && it.name.equals(name, ignoreCase = true)
                }
                if (name.isBlank()) {
                    input.error = "Enter a profile name"
                } else if (collision) {
                    input.error = "A profile with this name already exists"
                } else {
                    dialog.dismiss()
                    onSave(name)
                }
            }
        }
        dialog.show()
    }

    private fun controlsForEditor(hand: Hand): List<Control> =
        RemappingEngine.controlsFor(hand)

    private fun persist() = repository.saveProfiles(profiles)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val device = event.device
        val source = inputMonitor.controlForKey(keyCode, device)
        if (source == null) {
            if (device != null && inputMonitor.isGameController(device)) {
                physicalEventSummary =
                    "${device.name} · physical key ${KeyEvent.keyCodeToString(keyCode)} pressed; controller hand or control is not identified."
                translatedEventSummary = "Not translated: QuestRemap cannot safely identify this physical control."
                if (event.repeatCount == 0) {
                    addHistory("PHYSICAL · ${physicalEventSummary}")
                }
                updateTestStatus(physicalEventSummary)
                refreshInputDashboard()
            }
            return super.onKeyDown(keyCode, event)
        }
        val state = controllerStates.getValue(source.hand)
        state.observedButtons.add(source)
        val wasPressed = source in state.pressed
        state.pressed.add(source)
        pressedControls.add(source)
        physicalEventSummary =
            "${state.deviceName ?: "Android controller"} · ${source.label} pressed"
        val output = RemappingEngine.outputFor(source, profile, remappingEnabled)
        translatedEventSummary =
            "${source.label} → ${output.label} · app-local preview only; no event injected"
        updateTestStatus("${source.label} pressed → ${output.label} (app-local preview)")
        if (!wasPressed && event.repeatCount == 0) {
            addHistory("PHYSICAL · ${physicalEventSummary}  |  APP PREVIEW · ${output.label}")
        }
        refreshInputDashboard()
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val source = inputMonitor.controlForKey(keyCode, event.device)
        if (source == null) {
            val device = event.device
            if (device != null && inputMonitor.isGameController(device)) {
                physicalEventSummary =
                    "${device.name} · physical key ${KeyEvent.keyCodeToString(keyCode)} released; control not identified."
                translatedEventSummary = "Not translated: QuestRemap cannot safely identify this physical control."
                addHistory("PHYSICAL · ${physicalEventSummary}")
                updateTestStatus(physicalEventSummary)
                refreshInputDashboard()
            }
            return super.onKeyUp(keyCode, event)
        }
        val state = controllerStates.getValue(source.hand)
        state.observedButtons.add(source)
        state.pressed.remove(source)
        pressedControls.remove(source)
        physicalEventSummary = "${state.deviceName ?: "Android controller"} · ${source.label} released"
        val output = RemappingEngine.outputFor(source, profile, remappingEnabled)
        translatedEventSummary =
            "${source.label} → ${output.label} · app-local preview only; no event injected"
        updateTestStatus("${source.label} released → ${output.label} (app-local preview)")
        addHistory("PHYSICAL · ${physicalEventSummary}  |  APP PREVIEW · release ${output.label}")
        refreshInputDashboard()
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val device = event.device
        if (device != null && inputMonitor.isGameController(device) &&
            inputMonitor.handForDevice(device) == null
        ) {
            val rawAxes = device.motionRanges.joinToString { range ->
                "${axisName(range.axis)}=${formatAxis(event.getAxisValue(range.axis))}"
            }.ifBlank { "no axes reported" }
            physicalEventSummary = "${device.name} · raw physical axes: $rawAxes"
            translatedEventSummary = "Not translated: device name does not identify a controller hand."
            addHistory("PHYSICAL · ${physicalEventSummary}")
            updateTestStatus(physicalEventSummary)
            refreshInputDashboard()
            return true
        }
        val readings = inputMonitor.readingsForMotion(event)
        if (readings.isEmpty()) return super.onGenericMotionEvent(event)
        val hand = readings.first().hand
        val state = controllerStates.getValue(hand)
        val directionControls = if (hand == Hand.LEFT) {
            setOf(
                Control.LEFT_STICK_UP,
                Control.LEFT_STICK_DOWN,
                Control.LEFT_STICK_LEFT,
                Control.LEFT_STICK_RIGHT
            )
        } else {
            setOf(
                Control.RIGHT_STICK_UP,
                Control.RIGHT_STICK_DOWN,
                Control.RIGHT_STICK_LEFT,
                Control.RIGHT_STICK_RIGHT
            )
        }
        val previousDirections = state.pressed.intersect(directionControls)
        state.observedButtons.addAll(directionControls)
        state.pressed.removeAll(directionControls)
        pressedControls.removeAll(directionControls)

        var changedHistoryReading: InputReading? = null
        readings.forEach { reading ->
            when (reading.control) {
                Control.LEFT_STICK_X, Control.RIGHT_STICK_X -> state.stickX = reading.value
                Control.LEFT_STICK_Y, Control.RIGHT_STICK_Y -> state.stickY = reading.value
                Control.LEFT_TRIGGER_AXIS -> {
                    state.trigger = reading.value.coerceIn(0f, 1f)
                    leftTriggerValue = state.trigger
                }
                Control.RIGHT_TRIGGER_AXIS -> {
                    state.trigger = reading.value.coerceIn(0f, 1f)
                    rightTriggerValue = state.trigger
                }
                Control.LEFT_GRIP_AXIS -> {
                    state.grip = reading.value.coerceIn(0f, 1f)
                    leftGripValue = state.grip
                }
                Control.RIGHT_GRIP_AXIS -> {
                    state.grip = reading.value.coerceIn(0f, 1f)
                    rightGripValue = state.grip
                }
                else -> Unit
            }
            if (reading.control in directionControls) {
                state.pressed.add(reading.control)
                pressedControls.add(reading.control)
            }
            if (reading.control.analog) {
                val lastValue = state.lastHistoryValues[reading.control]
                if (lastValue == null || abs(lastValue - reading.value) >= HISTORY_AXIS_DELTA) {
                    state.lastHistoryValues[reading.control] = reading.value
                    changedHistoryReading = reading
                }
            }
        }
        val newlyPressedDirections = state.pressed.intersect(directionControls) - previousDirections
        val releasedDirections = previousDirections - state.pressed
        val activeReading = readings.firstOrNull {
            it.control in state.pressed && it.control in directionControls
        } ?: readings.firstOrNull { it.control in newlyPressedDirections }
            ?: readings.filter { it.control.analog && abs(it.value) > 0.05f }
                .maxByOrNull { abs(it.value) } ?: changedHistoryReading
        if (activeReading != null) {
            val value = formatAxis(activeReading.value)
            val axisDescription = activeReading.axis?.let { " (${axisName(it)} axis)" }.orEmpty()
            physicalEventSummary =
                "${activeReading.deviceName} · physical ${activeReading.control.label}$axisDescription = $value"
            val output = RemappingEngine.outputFor(activeReading.control, profile, remappingEnabled)
            translatedEventSummary =
                "${activeReading.control.label} → ${output.label} (value $value) · app-local preview only; no event injected"
            updateTestStatus("${activeReading.control.label} = $value → ${output.label} (app-local preview)")
            if (changedHistoryReading != null || activeReading.control in newlyPressedDirections) {
                addHistory(
                    "PHYSICAL · ${activeReading.control.label}$axisDescription=$value  |  APP PREVIEW · ${output.label}"
                )
            }
        }
        releasedDirections.forEach { released ->
            val output = RemappingEngine.outputFor(released, profile, remappingEnabled)
            addHistory("PHYSICAL · ${released.label} released  |  APP PREVIEW · ${output.label}")
        }
        if (activeReading == null && releasedDirections.isNotEmpty()) {
            physicalEventSummary = "${device?.name ?: "Controller"} · thumbstick returned toward center"
            translatedEventSummary = "No active directional mapping; received axis state is shown above."
            updateTestStatus(physicalEventSummary)
        }
        refreshInputDashboard()
        if (currentScreen == Screen.EDITOR) {
            val activeHand = if (selectedHand == hand) hand else null
            if (activeHand != null) controllerEditorView?.invalidate()
        }
        return true
    }

    private fun updateTestStatus(message: String) {
        lastInput = message
        inputStatusView?.text = message
    }

    private fun updateLiveMonitor() {
        liveMonitorView?.text = liveButtonStatus()
        leftTriggerMeter?.text = analogMeterText("Left trigger", leftTriggerValue)
        leftGripMeter?.text = analogMeterText("Left grip", leftGripValue)
        rightTriggerMeter?.text = analogMeterText("Right trigger", rightTriggerValue)
        rightGripMeter?.text = analogMeterText("Right grip", rightGripValue)
    }

    private fun liveButtonStatus(): String = if (pressedControls.isNotEmpty()) {
        "Pressed: ${pressedControls.joinToString { it.label }}"
    } else if (Hand.entries.none { hand ->
            controllerStates.getValue(hand).observedButtons.any { it in physicalButtons(hand) }
        }
    ) {
        "No button event observed yet; button state is unknown."
    } else {
        "No observed button is currently pressed."
    }

    private fun analogMeter(labelText: String, value: Float?): TextView =
        label(analogMeterText(labelText, value), 12f, TEXT).apply {
            setPadding(0, dp(7), 0, 0)
        }

    private fun analogMeterText(labelText: String, value: Float?): String {
        if (value == null) return "$labelText  no input data"
        val percent = (value.coerceIn(0f, 1f) * 100f).toInt()
        val blocks = (percent / 10).coerceIn(0, 10)
        return "$labelText  ${"■".repeat(blocks)}${"·".repeat(10 - blocks)}  $percent%"
    }

    private fun buildCompatibility(parent: LinearLayout) {
        parent.addView(sectionHeading(
            "System compatibility",
            "Real capabilities detected from this Android device"
        ))
        val systemCard = card()
        systemCard.addView(label("Android SDK ${android.os.Build.VERSION.SDK_INT}", 15f, WHITE, bold = true))
        systemCard.addView(label(
            "QuestRemap targets API 29–32 behavior. Runtime APIs and controller event exposure are verified here.",
            12f, MUTED
        ).apply { setPadding(0, dp(6), 0, 0) })
        parent.addView(systemCard)

        parent.addView(sectionHeading("Permitted capabilities", "Available to a normal sideloaded app"))
        val permitted = card()
        permitted.addView(capabilityRow("Profile editing and local persistence", "AVAILABLE", GOOD))
        permitted.addView(capabilityRow("Connected-device discovery", "AVAILABLE", GOOD))
        permitted.addView(capabilityRow("Input while QuestRemap is focused", "BEST-EFFORT", WARNING))
        permitted.addView(capabilityRow("Analog value inspection", "WHEN EXPOSED", WARNING))
        parent.addView(permitted)

        parent.addView(sectionHeading("Restricted capabilities", "Require privileged Quest OS access"))
        val restricted = card()
        restricted.addView(capabilityRow("System-wide interception", "NOT AVAILABLE", WARNING))
        restricted.addView(capabilityRow("Event injection into other apps", "NOT AVAILABLE", WARNING))
        restricted.addView(capabilityRow("OpenXR-wide input rebinding", "NOT AVAILABLE", WARNING))
        restricted.addView(capabilityRow("Root/system-file remapping", "NOT USED", MUTED))
        parent.addView(restricted)

        parent.addView(sectionHeading("Connected controllers", "Android InputManager devices"))
        val devices = inputMonitor.devices()
        val controllers = devices.filter {
            it.supportsSource(InputDevice.SOURCE_GAMEPAD) ||
                it.supportsSource(InputDevice.SOURCE_JOYSTICK)
        }
        val compatibilityCard = card()
        if (controllers.isEmpty()) {
            compatibilityCard.addView(label(
                "No gamepad or joystick device is visible to Android. Meta Quest controllers may not be exposed as Android gamepad devices while in VR.",
                13f, WARNING
            ))
        } else {
            controllers.forEach { device ->
                val sources = mutableListOf<String>()
                if (device.supportsSource(InputDevice.SOURCE_GAMEPAD)) sources += "gamepad"
                if (device.supportsSource(InputDevice.SOURCE_JOYSTICK)) sources += "joystick"
                if (device.supportsSource(InputDevice.SOURCE_DPAD)) sources += "dpad"
                compatibilityCard.addView(label(device.name, 15f, WHITE, bold = true)
                    .apply { setPadding(0, dp(8), 0, dp(2)) })
                compatibilityCard.addView(label(
                    "ID ${device.id} · vendor ${device.vendorId} · product ${device.productId} · ${sources.joinToString(", ")}",
                    11f, MUTED
                ))
                val axes = device.motionRanges
                    .map { axisName(it.axis) }
                    .distinct()
                compatibilityCard.addView(label(
                    if (axes.isEmpty()) "No analog axes reported"
                    else "Reported axes: ${axes.joinToString(", ")}",
                    12f, TEXT
                ).apply { setPadding(0, dp(4), 0, dp(4)) })
            }
        }
        parent.addView(compatibilityCard)

        parent.addView(noteCard(
            "This page reports Android/Meta Quest platform boundaries. It does not verify the permission state of another app or claim that third-party system remapping is available.",
            MUTED
        ))
    }

    private fun capabilityRow(name: String, state: String, stateColor: Int): View {
        val row = row().apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(label(name, 12f, TEXT), LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(pill(state, stateColor))
        return row
    }

    private fun axisName(axis: Int): String = when (axis) {
        MotionEvent.AXIS_X -> "X"
        MotionEvent.AXIS_Y -> "Y"
        MotionEvent.AXIS_Z -> "Z"
        MotionEvent.AXIS_RZ -> "RZ"
        MotionEvent.AXIS_LTRIGGER -> "Left trigger"
        MotionEvent.AXIS_RTRIGGER -> "Right trigger"
        MotionEvent.AXIS_BRAKE -> "Left grip"
        MotionEvent.AXIS_GAS -> "Right grip"
        else -> "Axis $axis"
    }

    private fun sectionHeading(title: String, subtitle: String): View = column(dp(18)).apply {
        addView(label(title, 19f, WHITE, bold = true))
        addView(label(subtitle, 12f, MUTED).apply { setPadding(0, dp(3), 0, 0) })
    }

    private fun card(): LinearLayout = column(dp(12)).apply {
        setPadding(dp(16), dp(15), dp(16), dp(15))
        background = rounded(SURFACE, 20)
    }

    private fun noteCard(message: String, color: Int): View = TextView(this).apply {
        text = message
        textSize = 12f
        setTextColor(color)
        setPadding(dp(14), dp(13), dp(14), dp(13))
        background = rounded(SURFACE, 16)
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply {
            topMargin = dp(10)
        }
    }

    private fun actionButton(textValue: String, primary: Boolean = false, action: () -> Unit): Button =
        Button(this).apply {
            text = textValue
            textSize = 12f
            isAllCaps = false
            setTextColor(if (primary) WHITE else TEXT)
            background = rounded(if (primary) PURPLE_DARK else BUTTON, 13)
            setPadding(dp(9), dp(5), dp(9), dp(5))
            setOnClickListener { action() }
        }

    private fun pill(value: String, color: Int): TextView = TextView(this).apply {
        text = value
        textSize = 10f
        setTextColor(color)
        setPadding(dp(10), dp(7), dp(10), dp(7))
        background = rounded(SURFACE, 20)
    }

    private fun label(
        value: String,
        size: Float,
        color: Int,
        bold: Boolean = false
    ): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setLineSpacing(dp(2).toFloat(), 1f)
    }

    private fun row(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(8), 0, 0)
    }

    private fun column(topPadding: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        if (topPadding > 0) setPadding(0, topPadding, 0, 0)
    }

    private fun weighted(startMargin: Int = 0) =
        LinearLayout.LayoutParams(0, WRAP, 1f).apply {
            if (startMargin > 0) marginStart = startMargin
        }

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val REQUEST_EXPORT_PROFILES = 1001
        private const val REQUEST_IMPORT_PROFILES = 1002
        private const val MAX_HISTORY_ITEMS = 40
        private const val HISTORY_AXIS_DELTA = 0.1f
        private const val BG = 0xff0f111f.toInt()
        private const val SURFACE = 0xff1b1e31.toInt()
        private const val BUTTON = 0xff292d45.toInt()
        private const val PURPLE = 0xffb292ff.toInt()
        private const val PURPLE_DARK = 0xff6548b5.toInt()
        private const val WHITE = 0xfff5f3ff.toInt()
        private const val TEXT = 0xffd8daf0.toInt()
        private const val MUTED = 0xff9da3c2.toInt()
        private const val GOOD = 0xff75ddb0.toInt()
        private const val WARNING = 0xffffcc75.toInt()
    }
}
