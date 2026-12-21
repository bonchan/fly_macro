package com.nob.flymacro.standalone.dji

import kotlin.math.sin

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

/**
 * What the laser would measure in DJI's simulator, where the real one only sees the bench: the distance along the
 * camera to flat ground at the height of the take-off point. So `CrossLine` takes a line on that ground, as far below
 * as the drone is high. Null when the camera does not look down, or the ground is out of the laser's reach.
 *
 * @param heightM above the take-off point
 * @param pitchDeg of the camera, negative down
 */
fun laserInSimulator(heightM: Double, pitchDeg: Double): Double? {
    val down = Math.toRadians(-pitchDeg)
    if (heightM <= 0.0 || down < Math.toRadians(MIN_DOWN_DEG)) return null
    return (heightM / sin(down)).takeIf { it in LASER_RANGE_M }
}

private const val MIN_DOWN_DEG = 1.0

/** That of the H20 series. */
private val LASER_RANGE_M = 3.0..1200.0
