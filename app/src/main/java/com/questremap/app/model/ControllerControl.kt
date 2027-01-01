package com.questremap.app.model

enum class Hand(val title: String) {
    LEFT("Left"),
    RIGHT("Right")
}

enum class Control(
    val label: String,
    val hand: Hand,
    val analog: Boolean = false
) {
    A("A", Hand.RIGHT),
    B("B", Hand.RIGHT),
    RIGHT_TRIGGER("Right trigger", Hand.RIGHT),
    RIGHT_GRIP("Right grip", Hand.RIGHT),
    RIGHT_STICK_CLICK("Right stick click", Hand.RIGHT),
    RIGHT_STICK_UP("Right stick up", Hand.RIGHT),
    RIGHT_STICK_DOWN("Right stick down", Hand.RIGHT),
    RIGHT_STICK_LEFT("Right stick left", Hand.RIGHT),
    RIGHT_STICK_RIGHT("Right stick right", Hand.RIGHT),
    RIGHT_TRIGGER_AXIS("Right trigger value", Hand.RIGHT, analog = true),
    RIGHT_GRIP_AXIS("Right grip value", Hand.RIGHT, analog = true),
    RIGHT_STICK_X("Right stick X", Hand.RIGHT, analog = true),
    RIGHT_STICK_Y("Right stick Y", Hand.RIGHT, analog = true),
    X("X", Hand.LEFT),
    Y("Y", Hand.LEFT),
    LEFT_TRIGGER("Left trigger", Hand.LEFT),
    LEFT_GRIP("Left grip", Hand.LEFT),
    LEFT_STICK_CLICK("Left stick click", Hand.LEFT),
    LEFT_STICK_UP("Left stick up", Hand.LEFT),
    LEFT_STICK_DOWN("Left stick down", Hand.LEFT),
    LEFT_STICK_LEFT("Left stick left", Hand.LEFT),
    LEFT_STICK_RIGHT("Left stick right", Hand.LEFT),
    LEFT_TRIGGER_AXIS("Left trigger value", Hand.LEFT, analog = true),
    LEFT_GRIP_AXIS("Left grip value", Hand.LEFT, analog = true),
    LEFT_STICK_X("Left stick X", Hand.LEFT, analog = true),
    LEFT_STICK_Y("Left stick Y", Hand.LEFT, analog = true)
}

data class ControlMapping(
    val source: Control,
    val target: Control,
    val enabled: Boolean = true
)

data class ControllerProfile(
    val id: String,
    var name: String,
    val mappings: MutableList<ControlMapping> = mutableListOf()
) {
    fun copyProfile(newId: String, newName: String) =
        ControllerProfile(newId, newName, mappings.toMutableList())
}
