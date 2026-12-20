package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.lines.PowerLine
import com.nob.flymacro.standalone.BuildConfig
import com.nob.flymacro.standalone.dji.DjiConnection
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

    /** Call once, when the app starts. */
    fun start() {
        MainScope().launch {
            DjiConnection.status.map { it.droneConnected }.distinctUntilChanged().collect { connected ->
                if (connected) exit()
            }
        }
    }

    /** Starts next to [line], or to a made-up one. Returns whether demo mode is on. */
    fun enter(line: PowerLine?): Boolean {
        if (DjiConnection.status.value.droneConnected) return false
        if (_drone.value == null) {
            val landscape = line?.let(DemoLandscape::nextTo)
                ?: DemoLandscape.madeUp(BuildConfig.START_LATITUDE, BuildConfig.START_LONGITUDE)
            _drone.value = DemoDrone(landscape).apply { start(RemoteSticks()) }
        }
        return true
    }

    fun exit() {
        _drone.value?.stop()
        _drone.value = null
    }
}
