package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.GeoPoint

/** The macros of the app. To add one, write its class and add it here: the manager and the buttons read this list. */
object MacroCatalog {
    val all: List<MacroType> = listOf(CrossLine, FollowLine)
}

/** What the pilot can choose: describes a macro and prepares its flights. Usually the companion of the macro. */
interface MacroType {
    /** The app saves this, so never change it. */
    val id: String

    /** Short, because it goes on a button. */
    val name: String
    val description: String

    /** What the pilot can change in the manager. */
    val settings: List<Setting>

    /** What the macro would do from here. It is also asked several times a second to keep the pilot informed. */
    fun plan(situation: Situation, values: SettingValues = SettingValues()): MacroPlan
}

/**
 * Everything a macro can base its plan on.
 *
 * @property line points of the power line in order, marked with the laser. Later also from a KML.
 */
data class Situation(val drone: DroneState, val line: List<GeoPoint> = emptyList())

sealed interface MacroPlan {
    /** [summary] tells the pilot what will happen, for example "64 m, 13 m above". Fly [macro] only once. */
    data class Ready(val macro: Macro, val summary: String) : MacroPlan

    data class NotReady(val reason: String) : MacroPlan
}

/** A number the pilot can change. [id] is saved, so never change it. */
data class Setting(
    val id: String,
    val name: String,
    val unit: String,
    val default: Double,
    val min: Double,
    val max: Double,
    val step: Double,
) {
    init {
        require(default in min..max && step > 0) { "Wrong setting: $this" }
    }

    /** A value that is safe to use, whatever was saved. */
    fun clean(value: Double?): Double = if (value == null || !value.isFinite()) default else value.coerceIn(min, max)

    fun describe(value: Double): String = "${if (value % 1.0 == 0.0) value.toInt() else value} $unit"
}

/** The values chosen for a macro, by the id of the setting. Without one, it is the default. */
class SettingValues(private val chosen: Map<String, Double> = emptyMap()) {
    operator fun get(setting: Setting): Double = setting.clean(chosen[setting.id])
}
