package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.drone.GeoPoint

/** Metres from home. */
data class Point(val northM: Double, val eastM: Double, val upM: Double)

/** A straight piece of a wire or a tower. */
data class Beam(val from: Point, val to: Point, val isWire: Boolean)

/** What there is around the demo drone, besides flat ground. Each type of flight has its own. */
interface DemoScene {
    /** Where the drone starts. */
    val home: GeoPoint

    /** What the video draws. */
    val beams: List<Beam>

    /** What a laser at [eye] would measure, or null if it hits nothing in its range. */
    fun laserDistance(eye: Point, headingDeg: Double, pitchDeg: Double): Double?
}
