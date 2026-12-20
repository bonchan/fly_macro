package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneLimits
import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.lines.Direction
import com.nob.flymacro.core.lines.PowerLine
import com.nob.flymacro.core.wall.Wall
import kotlin.math.min

/** The macros of the app. To add one, write its class and add it here: the manager and the buttons read these lists. */
object MacroCatalog {
    /** Those of one type of flight, which may have none. The first ones go on the R buttons until the pilot chooses. */
    fun of(type: FlightType): List<MacroType> = when (type) {
        FlightType.POWER_LINES -> listOf(CrossLine, FollowLine)
        FlightType.WALL -> listOf(FlyWall, ContinueWall, GoToPoint)
        FlightType.ODOMETER -> emptyList()
    }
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
 * @property line the one the pilot selected on the map
 * @property direction the way the pilot goes along it, once the photos or another macro tell
 * @property lastFlightsM how far the pilot went the last times they followed a line, the newest at the end
 * @property wall the pilot's points and wind, and how far the last flight along them got
 * @property wallValues the settings of [FlyWall], which [ContinueWall] uses too
 */
data class Situation(
    val drone: DroneState,
    val line: PowerLine? = null,
    val direction: Direction? = null,
    val lastFlightsM: List<Double> = emptyList(),
    val wall: Wall = Wall(),
    val wallValues: SettingValues = SettingValues(),
)

sealed interface MacroPlan {
    /** [summary] tells the pilot what will happen, for example "64 m, 13 m above". Fly [macro] only once. */
    data class Ready(val macro: Macro, val summary: String) : MacroPlan

    data class NotReady(val reason: String) : MacroPlan
}

/**
 * A number the pilot can change, or one of several [options]. [id] is saved, so never change it. An option is saved as its
 * position, so only add new ones at the end.
 *
 * @property zeroMeans what to show instead of 0, when that is not just a number
 */
data class Setting(
    val id: String,
    val name: String,
    val unit: String,
    val default: Double,
    val min: Double,
    val max: Double,
    val step: Double,
    val options: List<String> = emptyList(),
    val zeroMeans: String? = null,
) {
    init {
        require(default in min..max && step > 0) { "Wrong setting: $this" }
    }

    /** A value that is safe to use, whatever was saved. */
    fun clean(value: Double?): Double = if (value == null || !value.isFinite()) default else value.coerceIn(min, max)

    /** The most that makes sense with a drone. */
    fun maxFor(limits: DroneLimits): Double = if (unit == SPEED_UNIT) min(max, limits.maxHorizontalMps) else max

    fun describe(value: Double): String = when {
        options.isNotEmpty() -> options[value.toInt()]
        value == 0.0 && zeroMeans != null -> zeroMeans
        else -> "${if (value % 1.0 == 0.0) value.toInt() else value} $unit"
    }

    companion object {
        private const val SPEED_UNIT = "m/s"

        /** DJI takes no faster stick commands. Most drones fly slower: see [maxFor]. */
        private const val FASTEST_MPS = 23.0

        fun speed(default: Double, min: Double) =
            Setting("speed", "Speed", SPEED_UNIT, default, min, max = FASTEST_MPS, step = 0.5)

        fun choice(id: String, name: String, options: List<String>, default: Int) =
            Setting(id, name, "", default.toDouble(), min = 0.0, max = options.lastIndex.toDouble(), step = 1.0, options)
    }
}

/** The values chosen for a macro, by the id of the setting. Without one, it is the default. */
class SettingValues(private val chosen: Map<String, Double> = emptyMap()) {
    operator fun get(setting: Setting): Double = setting.clean(chosen[setting.id])
}
