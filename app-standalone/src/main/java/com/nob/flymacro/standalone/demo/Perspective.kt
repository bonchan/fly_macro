package com.nob.flymacro.standalone.demo

import kotlin.math.cos
import kotlin.math.sin

/**
 * Where the points of a [DemoScene] are in a picture of it.
 *
 * @param focal the picture's width divided by twice the tangent of half the angle it covers
 */
class Perspective(
    private val eye: Point,
    headingDeg: Double,
    pitchDeg: Double,
    private val focal: Double,
    private val width: Double,
    private val height: Double,
) {
    class Spot(val x: Float, val y: Float)

    /** Distance ahead, to the right and up, as the camera sees a point. */
    private class Seen(val ahead: Double, val right: Double, val up: Double)

    private val heading = Math.toRadians(headingDeg)
    private val pitch = Math.toRadians(pitchDeg)

    private fun see(point: Point): Seen {
        val from = point - eye
        val ahead = from.northM * cos(heading) + from.eastM * sin(heading)
        return Seen(
            ahead = ahead * cos(pitch) + from.upM * sin(pitch),
            right = from.eastM * cos(heading) - from.northM * sin(heading),
            up = from.upM * cos(pitch) - ahead * sin(pitch),
        )
    }

    private fun Seen.toSpot() = Spot((width / 2 + focal * right / ahead).toFloat(), (height / 2 - focal * up / ahead).toFloat())

    /** The ends of a line, without the part behind the camera. Null if nothing is left. */
    fun line(from: Point, to: Point): Pair<Spot, Spot>? {
        val a = see(from)
        val b = see(to)
        if (a.ahead < NEAR_M && b.ahead < NEAR_M) return null
        return (if (a.ahead < NEAR_M) cut(a, b) else a).toSpot() to (if (b.ahead < NEAR_M) cut(b, a) else b).toSpot()
    }

    /** Moves [behind] along the line to just in front of the camera. */
    private fun cut(behind: Seen, ahead: Seen) = between(behind, ahead, (NEAR_M - behind.ahead) / (ahead.ahead - behind.ahead))

    private fun between(a: Seen, b: Seen, share: Double) = Seen(
        a.ahead + (b.ahead - a.ahead) * share,
        a.right + (b.right - a.right) * share,
        a.up + (b.up - a.up) * share,
    )

    /** The corners of the part of [face] that is inside the picture. Empty if it is outside, or seen from behind. */
    fun outline(face: Face): List<Spot> {
        if (face.outwards dot (eye - face.corners.first()) <= 0) return emptyList()
        val sideways = width / 2 / focal
        val upwards = height / 2 / focal
        // How far inside each border of the picture a corner is.
        val borders = listOf<(Seen) -> Double>(
            { it.ahead - NEAR_M },
            { it.ahead * sideways - it.right },
            { it.ahead * sideways + it.right },
            { it.ahead * upwards - it.up },
            { it.ahead * upwards + it.up },
        )
        return borders.fold(face.corners.map(::see), ::keepInside).map { it.toSpot() }
    }

    private fun keepInside(corners: List<Seen>, inside: (Seen) -> Double): List<Seen> = corners.indices.flatMap { i ->
        val from = corners[i]
        val to = corners[(i + 1) % corners.size]
        val fromInside = inside(from)
        val toInside = inside(to)
        val crossing = if ((fromInside >= 0) != (toInside >= 0)) between(from, to, fromInside / (fromInside - toInside)) else null
        listOfNotNull(from.takeIf { fromInside >= 0 }, crossing)
    }

    private companion object {
        const val NEAR_M = 0.3
    }
}

/** In the order to draw them: first those on the ground as they come, then from far to near, so what is near covers the rest. */
fun List<Face>.farthestFirst(eye: Point): List<Face> {
    val (onGround, others) = partition { it.isOnGround }
    return onGround + others.sortedByDescending { face ->
        val middle = face.corners.reduce(Point::plus) * (1.0 / face.corners.size) - eye
        middle dot middle
    }
}
