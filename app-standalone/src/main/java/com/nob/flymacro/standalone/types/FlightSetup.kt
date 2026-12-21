package com.nob.flymacro.standalone.types

import android.app.Activity
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.inspection.Shot
import com.nob.flymacro.core.macro.FlightType
import com.nob.flymacro.core.macro.Macro
import com.nob.flymacro.core.macro.MacroStatus
import com.nob.flymacro.core.macro.Situation
import com.nob.flymacro.standalone.demo.DemoDrone
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.standalone.demo.DemoScene
import com.nob.flymacro.standalone.flight.Camera
import com.nob.flymacro.standalone.flight.MacroDrone
import com.nob.flymacro.standalone.flight.VideoSources
import com.nob.flymacro.standalone.lines.PowerLines
import com.nob.flymacro.standalone.odometer.Odometer
import com.nob.flymacro.standalone.wall.WallScan
import dji.v5.ux.map.MapWidget

/** What a type of flight adds to the app. The first screen, the flight screen and demo mode are the same for all. */
interface FlightSetup {
    /** Its own screens, which the first screen also opens: their names and classes. */
    val screens: Map<Int, Class<out Activity>> get() = emptyMap()

    /** Whether the flight screen has the buttons that tilt the camera to fixed angles. */
    val hasPitchButtons: Boolean get() = false

    /** The left and the right camera, for flights that use both at once. Null to show one large, as the pilot chooses. */
    val sideBySide: VideoSources? get() = null

    /** What demo mode shows around the drone. */
    fun demoScene(): DemoScene

    /**
     * What the video shows in place of the bench while DJI's simulator runs on a real drone, around [home], where the
     * simulated drone is when the simulator starts. Macros fly to real places there, so the scene must be where they go.
     */
    fun simulatorScene(home: GeoPoint): DemoScene

    /** Adds its part to a flight screen that is opening. */
    fun addTo(screen: FlightScreen): FlightPart
}

val FlightType.setup: FlightSetup
    get() = when (this) {
        FlightType.POWER_LINES -> PowerLines
        FlightType.WALL -> WallScan
        FlightType.ODOMETER -> Odometer
    }

/** What the flight screen lends to the type of flight. */
interface FlightScreen {
    val activity: AppCompatActivity

    /** The simulated drone, or null for the real one. */
    val demo: DemoDrone?

    /** What flies the macros: the demo drone, or the real one while DJI's simulator runs on it. */
    val macroDrone: MacroDrone?

    /** A real drone is connected and DJI's simulator runs on it. */
    val isInSimulator: Boolean
    val map: MapWidget

    /** A row of buttons, only visible with the large map. */
    val mapButtons: ViewGroup

    /** An empty place next to the small video, or below two side by side. */
    val panel: ViewGroup

    /** Whether the map is large and the videos are small. */
    val isMapLarge: Boolean

    /** The video of one of two cameras side by side, to put something over it. */
    fun videoOf(camera: Camera): ViewGroup

    /** Of two cameras side by side, the one that the buttons and DJI's widgets control from now on. At first the left one. */
    fun control(camera: Camera)
    val isMacroRunning: Boolean

    /** Tells the pilot something, in place of the last message. */
    fun show(message: String)

    /** Lets the map stay somewhere else. */
    fun stopFollowingDrone()
}

/** The part of one open flight screen that belongs to its type of flight. Everything runs on the main thread. */
interface FlightPart {
    /** What the macros base their plan on. Asked several times a second. */
    fun situation(drone: DroneState): Situation = Situation(drone)

    /** [macro] starts here. */
    fun onMacroStart(macro: Macro, drone: DroneState) = Unit

    /** Called several times a second with a drone that can fly macros, also when nothing changed. */
    fun onMacroStatus(status: MacroStatus, drone: DroneState) = Unit

    /** The drone took a photo, whoever asked for it. Null if it did not know where it was. */
    fun onPhoto(photo: Shot?) = Unit

    /** Called several times a second while the pilot sees the screen. */
    fun refresh() = Unit

    /** The screen closes. */
    fun stop() = Unit
}
