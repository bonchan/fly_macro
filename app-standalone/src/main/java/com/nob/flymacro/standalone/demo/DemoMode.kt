package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.macro.FlightType
import com.nob.flymacro.standalone.dji.DjiConnection
import com.nob.flymacro.standalone.types.setup
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Lets the app be tried without a drone. Off every time the app starts, refused while a real drone is
 * connected, and ended as soon as one connects. Use it from the main thread.
 */
object DemoMode {
    private val _drone = MutableStateFlow<DemoDrone?>(null)

    /** The simulated drone, or null when demo mode is off. */
    val drone: StateFlow<DemoDrone?> = _drone.asStateFlow()

    /** To see what the app does when only one of two cameras records. Off every time the app starts. */
    @Volatile
    var rightCameraFails = false

    /** Whose scene the drone flies in. */
    private var type = FlightType.entries.first()

    /** Call once, when the app starts. */
    fun start() {
        MainScope().launch {
            DjiConnection.status.map { it.droneConnected }.distinctUntilChanged().collect { connected ->
                if (connected) exit()
            }
        }
    }

    /** Returns whether demo mode is on. */
    fun enter(): Boolean {
        if (DjiConnection.status.value.droneConnected) return false
        if (_drone.value == null) _drone.value = newDrone().apply { start(RemoteSticks()) }
        return true
    }

    private fun newDrone() = type.setup.run { DemoDrone(demoScene(), hasRightCamera = sideBySide != null) }

    /** The pilot is going to fly [type]: if the drone is in the scene of another one, it starts again in the right one. */
    fun prepare(type: FlightType) {
        if (type == this.type) return
        this.type = type
        if (_drone.value == null) return
        exit()
        enter()
    }

    fun exit() {
        _drone.value?.stop()
        _drone.value = null
    }
}
