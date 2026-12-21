package com.nob.flymacro.standalone.flight

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.macro.Macro
import com.nob.flymacro.core.macro.MacroStatus

/**
 * What flies the macros: the demo drone, or the real one while DJI's simulator runs on it
 * (`dji/SimulatorFlight`). Its members can be read from any thread.
 */
interface MacroDrone {
    /** What a macro knows about the drone now. */
    val state: DroneState

    val macroStatus: MacroStatus

    /** Whether a macro may start now. A real drone outside DJI's simulator never flies them. */
    val canFlyMacros: Boolean

    /** The laser distance in [state] is made up, not the camera's. */
    val simulatesLaser: Boolean get() = false

    /** Does nothing if a macro is already running, and ends it at once if it cannot fly. */
    fun startMacro(macro: Macro)

    /** Does nothing if no macro is running. */
    fun stopMacro(reason: String)
}
