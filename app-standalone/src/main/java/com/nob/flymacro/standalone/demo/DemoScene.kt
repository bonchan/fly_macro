package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.drone.GeoPoint
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Metres from home. */
data class Point(val northM: Double, val eastM: Double, val upM: Double) {
    operator fun plus(o: Point) = Point(northM + o.northM, eastM + o.eastM, upM + o.upM)
    operator fun minus(o: Point) = Point(northM - o.northM, eastM - o.eastM, upM - o.upM)
    operator fun times(by: Double) = Point(northM * by, eastM * by, upM * by)
    infix fun dot(o: Point) = northM * o.northM + eastM * o.eastM + upM * o.upM
}

/** A straight piece of a wire or a tower. */
data class Beam(val from: Point, val to: Point, val isWire: Boolean)

/** A flat piece of something solid, with straight edges. [outwards] is the way that its visible side looks. */
data class Face(val corners: List<Point>, val outwards: Point, val colour: Int) {
    val isOnGround get() = corners.all { it.upM == 0.0 }
}

/** What there is around the demo drone, besides flat ground. Each type of flight has its own. */
interface DemoScene {
    /** Where the drone starts. */
    val home: GeoPoint

    /** What the video draws. */
    val beams: List<Beam>

    /** Also in the video, below the beams. The laser goes through them, unless the scene measures them itself. */
    val faces: List<Face> get() = emptyList()

    /** Also in the video, in another colour, but not really there: the laser goes through. */
    val marks: List<Beam> get() = emptyList()

    /** The drone does not climb higher than this. Null for no limit. */
    val heightLimitM: Double? get() = null

    /** Where the drone is now. A scene too large to draw whole then keeps only what is near it. */
    fun droneAt(place: Point) {}

    /**
     * What a laser at [eye] would measure, or null if it hits nothing in its range. Passing within a degree of a beam is
     * enough, so wires are easier to hit than in real life.
     */
    fun laserDistance(eye: Point, headingDeg: Double, pitchDeg: Double): Double? {
        val heading = Math.toRadians(headingDeg)
        val pitch = Math.toRadians(pitchDeg)
        val ray = Point(cos(pitch) * cos(heading), cos(pitch) * sin(heading), sin(pitch))

        val ground = if (ray.upM < 0) eye.upM / -ray.upM else null
        val nearest = (beams.mapNotNull { distanceTo(it, eye, ray) } + listOfNotNull(ground)).minOrNull()
        return nearest?.takeIf { it in LASER_MIN_M..LASER_MAX_M }
    }
}

private const val LASER_MIN_M = 3.0
private const val LASER_MAX_M = 1200.0

/** How far along [ray] it passes closest to [beam], or null if that is not close enough to hit it. */
private fun distanceTo(beam: Beam, eye: Point, ray: Point): Double? {
    val along = beam.to - beam.from
    val toEye = eye - beam.from
    val slant = ray dot along
    val length2 = along dot along
    val share = ((along dot toEye) - slant * (ray dot toEye)) / max(1e-9, length2 - slant * slant)
    val nearest = share.coerceIn(0.0, 1.0)
    val distance = nearest * slant - (ray dot toEye)
    if (distance <= 0) return null

    val miss = toEye + ray * distance - along * nearest
    return distance.takeIf { sqrt(miss dot miss) <= max(0.3, distance * tan(Math.toRadians(1.0))) }
}
