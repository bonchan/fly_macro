package com.nob.flymacro.standalone.dji

/** What the app currently knows about DJI's SDK, the remote controller and the drone. */
data class DjiStatus(
    val registration: Registration = Registration.Starting,
    val controllerConnected: Boolean = false,
    val droneConnected: Boolean = false,
    val flying: Boolean = false,
    val droneModel: String? = null,
)

sealed interface Registration {
    data object Starting : Registration
    data object Registered : Registration
    data class Failed(val reason: String) : Registration
}
