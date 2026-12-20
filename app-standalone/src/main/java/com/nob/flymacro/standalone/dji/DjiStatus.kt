package com.nob.flymacro.standalone.dji

import com.nob.flymacro.core.drone.DroneLimits

/** What the app currently knows about DJI's SDK, the remote controller and the drone. */
data class DjiStatus(
    val registration: Registration = Registration.Starting,
    val controllerConnected: Boolean = false,
    val droneConnected: Boolean = false,
    val flying: Boolean = false,
    val droneModel: String? = null,
) {
    /** What macros may ask of this drone. */
    val limits: DroneLimits get() = limitsOf(droneModel)
}

const val M300 = "M300_RTK"

/**
 * DJI only lets apps fly in normal mode, so these are the top speeds of that mode, not those of sport mode. The M300 does
 * 17 m/s (https://www.dji.com/support/product/matrice-300) and the Matrice 4TD 15, looking ahead.
 *
 * @param model the name of DJI's `ProductType`, or null when it is not known
 */
fun limitsOf(model: String?) =
    DroneLimits(maxHorizontalMps = if (model == M300) 17.0 else 15.0, maxVerticalMps = 4.0, maxYawRateDegPerSec = 60.0)

sealed interface Registration {
    data object Starting : Registration
    data object Registered : Registration
    data class Failed(val reason: String) : Registration
}
