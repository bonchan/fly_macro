package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.MoveCommand

/**
 * One automated manoeuvre. Each macro is its own class in this package.
 *
 * The app calls [next] several times a second and sends the result to the drone. Use a new
 * instance for every run, because a macro may remember where it started.
 */
interface Macro {
    val name: String

    fun next(state: DroneState): MacroStep
}

sealed interface MacroStep {
    /** Keep going at this speed until the next call. */
    data class Move(val command: MoveCommand) : MacroStep

    /** Finished: the app must stop the drone and give control back to the pilot. */
    data object Done : MacroStep

    /** Something is wrong: same as [Done], and the app shows [reason]. */
    data class Abort(val reason: String) : MacroStep
}
