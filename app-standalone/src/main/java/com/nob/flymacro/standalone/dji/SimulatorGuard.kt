package com.nob.flymacro.standalone.dji

/**
 * Why a macro flying the real drone must stop now, or null if it may go on. For now only DJI's simulator may fly macros
 * on a real drone: with it the drone stays on the ground with its propellers still, and DJI moves a simulated one.
 * The pilot's sticks, the pause button and the end of the macro are `MacroRunner`'s and `SimulatorFlight`'s.
 *
 * @param connected the drone answers
 * @param simulatorOn both of DJI's ways of telling say that its simulator runs
 * @param lostControl why DJI took stick control back, or null
 */
fun whyStopOnRealDrone(connected: Boolean, simulatorOn: Boolean, lostControl: String?): String? = when {
    !connected -> "the drone disconnected"
    !simulatorOn -> "DJI's simulator is off, and macros only fly a real drone in it"
    lostControl != null -> lostControl
    else -> null
}
