package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneLimits
import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.Sticks

sealed interface MacroStatus {
    data object Idle : MacroStatus
    data class Running(val type: MacroType, val doing: String) : MacroStatus

    /** [problem] is null when the macro finished. */
    data class Ended(val type: MacroType, val problem: String?) : MacroStatus
}

/**
 * Runs one macro at a time. The pilot always wins: moving a stick ends the macro.
 *
 * [onChange] is called with every new status, from the thread that caused it.
 */
class MacroRunner(private val limits: DroneLimits, private val onChange: (MacroStatus) -> Unit) {
    private var macro: Macro? = null
    private var status: MacroStatus = MacroStatus.Idle

    /** Does nothing if a macro is already running. */
    @Synchronized
    fun start(macro: Macro) {
        if (this.macro != null) return
        this.macro = macro
        change(MacroStatus.Running(macro.type, macro.doing))
    }

    /** Does nothing if no macro is running. */
    @Synchronized
    fun stop(reason: String) {
        end(reason)
    }

    /** What the drone must do now, or null when the pilot is flying. */
    @Synchronized
    fun next(state: DroneState, sticks: Sticks): MacroStep.Move? {
        val macro = macro ?: return null
        if (sticks.areMoved) return end("you moved a stick")
        if (!state.acceptsCommands) return end("the drone is landing or returning home")

        val step = try {
            macro.next(state)
        } catch (e: RuntimeException) {
            MacroStep.Abort("error in the macro: $e")
        }
        return when (step) {
            is MacroStep.Move -> {
                change(MacroStatus.Running(macro.type, macro.doing))
                step.copy(command = limits.clamp(step.command))
            }
            MacroStep.Done -> end(null)
            is MacroStep.Abort -> end(step.reason)
        }
    }

    private fun end(problem: String?): MacroStep.Move? {
        val ended = macro ?: return null
        macro = null
        change(MacroStatus.Ended(ended.type, problem))
        return null
    }

    private fun change(new: MacroStatus) {
        if (new == status) return
        status = new
        onChange(new)
    }
}
