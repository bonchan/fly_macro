package com.nob.flymacro.core.drone

/**
 * What a macro knows about the drone at one moment. Each app fills this in from its own DJI SDK.
 *
 * @property timeMs monotonic clock in milliseconds, so macros never read the clock themselves
 * @property heightM metres above the take-off point
 * @property headingDeg 0 is north, 90 is east
 */
data class DroneState(
    val timeMs: Long,
    val latitude: Double,
    val longitude: Double,
    val heightM: Double,
    val headingDeg: Double,
)
