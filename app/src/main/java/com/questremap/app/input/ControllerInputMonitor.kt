package com.questremap.app.input

import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.questremap.app.model.Control
import com.questremap.app.model.Hand

data class InputReading(
    val control: Control,
    val value: Float,
    val deviceName: String,
    val deviceId: Int,
    val hand: Hand,
    val axis: Int? = null
)

data class ControllerDevice(
    val id: Int,
    val name: String,
    val hand: Hand?,
    val gamepad: Boolean,
    val joystick: Boolean,
    val axes: Set<Int>
)

class ControllerInputMonitor(context: Context) {
    private val inputManager = context.getSystemService(Context.INPUT_SERVICE) as InputManager

    fun devices(): List<InputDevice> =
        inputManager.inputDeviceIds.asIterable().mapNotNull { id ->
            inputManager.getInputDevice(id)
        }

    fun controllerDevices(): List<ControllerDevice> = devices()
        .filter { isGameController(it) }
        .map { device ->
            ControllerDevice(
                id = device.id,
                name = device.name,
                hand = handForDevice(device),
                gamepad = device.supportsSource(InputDevice.SOURCE_GAMEPAD),
                joystick = device.supportsSource(InputDevice.SOURCE_JOYSTICK),
                axes = device.motionRanges.map { it.axis }.toSet()
            )
        }

    fun isGameController(device: InputDevice): Boolean =
        device.supportsSource(InputDevice.SOURCE_GAMEPAD) ||
            device.supportsSource(InputDevice.SOURCE_JOYSTICK)

    fun handForDevice(device: InputDevice): Hand? = handHint(device.name)

    fun stickAxes(hand: Hand, axes: Set<Int>): Pair<Int, Int>? {
        if (hand == Hand.RIGHT && MotionEvent.AXIS_Z in axes && MotionEvent.AXIS_RZ in axes) {
            return MotionEvent.AXIS_Z to MotionEvent.AXIS_RZ
        }
        if (MotionEvent.AXIS_X in axes && MotionEvent.AXIS_Y in axes) {
            return MotionEvent.AXIS_X to MotionEvent.AXIS_Y
        }
        return if (MotionEvent.AXIS_Z in axes && MotionEvent.AXIS_RZ in axes) {
            MotionEvent.AXIS_Z to MotionEvent.AXIS_RZ
        } else null
    }

    fun triggerAxis(hand: Hand, axes: Set<Int>): Int? = when {
        hand == Hand.LEFT && MotionEvent.AXIS_LTRIGGER in axes -> MotionEvent.AXIS_LTRIGGER
        hand == Hand.RIGHT && MotionEvent.AXIS_RTRIGGER in axes -> MotionEvent.AXIS_RTRIGGER
        MotionEvent.AXIS_LTRIGGER in axes -> MotionEvent.AXIS_LTRIGGER
        MotionEvent.AXIS_RTRIGGER in axes -> MotionEvent.AXIS_RTRIGGER
        else -> null
    }

    fun gripAxis(hand: Hand, axes: Set<Int>): Int? = when {
        hand == Hand.LEFT && MotionEvent.AXIS_BRAKE in axes -> MotionEvent.AXIS_BRAKE
        hand == Hand.RIGHT && MotionEvent.AXIS_GAS in axes -> MotionEvent.AXIS_GAS
        MotionEvent.AXIS_BRAKE in axes -> MotionEvent.AXIS_BRAKE
        MotionEvent.AXIS_GAS in axes -> MotionEvent.AXIS_GAS
        else -> null
    }

    fun describeDevices(): String {
        val gamepads = devices().filter {
            it.supportsSource(InputDevice.SOURCE_GAMEPAD) ||
                it.supportsSource(InputDevice.SOURCE_JOYSTICK)
        }
        if (gamepads.isEmpty()) return "No generic gamepad/joystick devices reported to Android."
        return gamepads.joinToString("\n") { device ->
            val axes = device.motionRanges
                .map { it.axis }
                .distinct()
                .joinToString(", ") { InputEventNames.axisName(it) }
                .ifBlank { "no analog axes reported" }
            "${device.name} · ${axes}"
        }
    }

    fun controlForKey(keyCode: Int, device: InputDevice?): Control? {
        if (device == null || !isGameController(device)) return null
        val hand = handForDevice(device) ?: return null
        return when (hand) {
            Hand.LEFT -> when (keyCode) {
                KeyEvent.KEYCODE_BUTTON_X -> Control.X
                KeyEvent.KEYCODE_BUTTON_Y -> Control.Y
                KeyEvent.KEYCODE_BUTTON_L2,
                KeyEvent.KEYCODE_BUTTON_R2 -> Control.LEFT_TRIGGER
                KeyEvent.KEYCODE_BUTTON_L1,
                KeyEvent.KEYCODE_BUTTON_R1 -> Control.LEFT_GRIP
                KeyEvent.KEYCODE_BUTTON_THUMBL,
                KeyEvent.KEYCODE_BUTTON_THUMBR -> Control.LEFT_STICK_CLICK
                else -> null
            }
            Hand.RIGHT -> when (keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> Control.A
                KeyEvent.KEYCODE_BUTTON_B -> Control.B
                KeyEvent.KEYCODE_BUTTON_L2,
                KeyEvent.KEYCODE_BUTTON_R2 -> Control.RIGHT_TRIGGER
                KeyEvent.KEYCODE_BUTTON_L1,
                KeyEvent.KEYCODE_BUTTON_R1 -> Control.RIGHT_GRIP
                KeyEvent.KEYCODE_BUTTON_THUMBL,
                KeyEvent.KEYCODE_BUTTON_THUMBR -> Control.RIGHT_STICK_CLICK
                else -> null
            }
        }
    }

    fun readingsForMotion(event: MotionEvent): List<InputReading> {
        if (event.action != MotionEvent.ACTION_MOVE) return emptyList()
        val device = event.device ?: return emptyList()
        if (!isGameController(device)) return emptyList()
        val hand = handForDevice(device) ?: return emptyList()
        val output = mutableListOf<InputReading>()
        val axes = device.motionRanges.map { it.axis }.toSet()
        fun add(control: Control, axis: Int, value: Float = event.getAxisValue(axis)) {
            if (device.motionRanges.any { it.axis == axis }) {
                output += reading(control, value, device, hand, axis)
            }
        }
        val stickAxes = stickAxes(hand, axes)
        val xAxis = stickAxes?.first
        val yAxis = stickAxes?.second
        val x = xAxis?.let { normalizedStickValue(event, device, it) } ?: 0f
        val y = yAxis?.let { normalizedStickValue(event, device, it) } ?: 0f
        if (xAxis != null && yAxis != null) {
            add(if (hand == Hand.LEFT) Control.LEFT_STICK_X else Control.RIGHT_STICK_X, xAxis, x)
            add(if (hand == Hand.LEFT) Control.LEFT_STICK_Y else Control.RIGHT_STICK_Y, yAxis, y)
        }
        triggerAxis(hand, axes)?.let { axis ->
            addPressure(
                if (hand == Hand.LEFT) Control.LEFT_TRIGGER_AXIS else Control.RIGHT_TRIGGER_AXIS,
                axis,
                event,
                device,
                hand,
                output
            )
        }
        gripAxis(hand, axes)?.let { axis ->
            addPressure(
                if (hand == Hand.LEFT) Control.LEFT_GRIP_AXIS else Control.RIGHT_GRIP_AXIS,
                axis,
                event,
                device,
                hand,
                output
            )
        }
        if (stickAxes == null) return output
        val directions = if (hand == Hand.LEFT) {
            listOf(
                Control.LEFT_STICK_UP,
                Control.LEFT_STICK_DOWN,
                Control.LEFT_STICK_LEFT,
                Control.LEFT_STICK_RIGHT
            )
        } else {
            listOf(
                Control.RIGHT_STICK_UP,
                Control.RIGHT_STICK_DOWN,
                Control.RIGHT_STICK_LEFT,
                Control.RIGHT_STICK_RIGHT
            )
        }
        if (y < -0.65f) output += reading(directions[0], -y, device, hand, yAxis)
        if (y > 0.65f) output += reading(directions[1], y, device, hand, yAxis)
        if (x < -0.65f) output += reading(directions[2], -x, device, hand, xAxis)
        if (x > 0.65f) output += reading(directions[3], x, device, hand, xAxis)
        return output
    }

    private fun reading(
        control: Control,
        value: Float,
        device: InputDevice,
        hand: Hand,
        axis: Int? = null
    ) =
        InputReading(
            control = control,
            value = value,
            deviceName = device.name,
            deviceId = device.id,
            hand = hand,
            axis = axis
        )

    private fun addPressure(
        control: Control,
        axis: Int,
        event: MotionEvent,
        device: InputDevice,
        hand: Hand,
        output: MutableList<InputReading>
    ) {
        val range = device.motionRanges.firstOrNull { it.axis == axis } ?: return
        val span = range.max - range.min
        val pressure = if (span > 0f) {
            ((event.getAxisValue(axis) - range.min) / span).coerceIn(0f, 1f)
        } else {
            event.getAxisValue(axis).coerceIn(0f, 1f)
        }
        output += reading(control, pressure, device, hand, axis)
    }

    private fun normalizedStickValue(event: MotionEvent, device: InputDevice, axis: Int): Float {
        val range = device.motionRanges.firstOrNull { it.axis == axis } ?: return event.getAxisValue(axis)
        val value = event.getAxisValue(axis)
        return when {
            range.min < 0f && range.max > 0f ->
                if (value < 0f) (value / -range.min).coerceIn(-1f, 0f)
                else (value / range.max).coerceIn(0f, 1f)
            range.max > range.min ->
                (((value - range.min) / (range.max - range.min)) * 2f - 1f).coerceIn(-1f, 1f)
            else -> value.coerceIn(-1f, 1f)
        }
    }

    private fun handHint(name: String): Hand? {
        val normalized = name.lowercase()
        return when {
            LEFT_HAND_PATTERN.containsMatchIn(normalized) -> Hand.LEFT
            RIGHT_HAND_PATTERN.containsMatchIn(normalized) -> Hand.RIGHT
            else -> null
        }
    }

    private companion object {
        val LEFT_HAND_PATTERN =
            Regex("""\bleft\b|touch\s*l\b|controller\s*l\b|(?:^|[\s(-])l(?:$|[\s)-])""")
        val RIGHT_HAND_PATTERN =
            Regex("""\bright\b|touch\s*r\b|controller\s*r\b|(?:^|[\s(-])r(?:$|[\s)-])""")
    }
}

private object InputEventNames {
    fun axisName(axis: Int): String = when (axis) {
        MotionEvent.AXIS_X -> "X"
        MotionEvent.AXIS_Y -> "Y"
        MotionEvent.AXIS_Z -> "Z"
        MotionEvent.AXIS_RZ -> "RZ"
        MotionEvent.AXIS_LTRIGGER -> "LTrigger"
        MotionEvent.AXIS_RTRIGGER -> "RTrigger"
        MotionEvent.AXIS_BRAKE -> "Brake"
        MotionEvent.AXIS_GAS -> "Gas"
        else -> "axis $axis"
    }
}
