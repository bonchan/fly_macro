package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.MoveCommand

/**
 * One flight of a macro. Each macro is its own class in this package, described by its [type].
 *
 * [MacroRunner] calls [next] several times a second and the app sends the result to the drone. Use a new
 * instance for every run, because a macro remembers where it started.
 */
interface Macro {
    val type: MacroType

    /** What it is doing right now, for the pilot. */
    val doing: String

    fun next(state: DroneState): MacroStep
}

sealed interface MacroStep {
    /**
     * Keep going at this speed until the next call.
     *
     * @property centreCamera also turn the camera back in line with the drone's nose, without changing its tilt
     */
    data class Move(val command: MoveCommand, val centreCamera: Boolean = false) : MacroStep

    /** Finished: the app must stop the drone and give control back to the pilot. */
    data object Done : MacroStep

    /** Something is wrong: same as [Done], and the app shows [reason]. */
    data class Abort(val reason: String) : MacroStep
}
