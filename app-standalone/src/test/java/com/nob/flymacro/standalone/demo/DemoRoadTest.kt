package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.odometer.OdometerConfig
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoRoadTest {
    private var timeMs = 0L
    private val road = DemoRoad(-38.95, -68.06) { timeMs }

    /** Where the cameras are when the drone hovers over home at 42 m. It faces the road, which is north. */
    private val eye = Point(northM = 0.0, eastM = 0.0, upM = 42.5)

    /** The middle of the road, between the lanes. */
    private val roadNorthM = 42.5

    private fun laser(yawDeg: Double, pitchDeg: Double) = road.laserDistance(eye, yawDeg, pitchDeg)!!

    /** How far north of home the laser ends. */
    private fun reachNorthM(yawDeg: Double, pitchDeg: Double) =
        laser(yawDeg, pitchDeg) * cos(Math.toRadians(pitchDeg)) * cos(Math.toRadians(yawDeg))

    /** A moment when no car is in the way. */
    private fun withoutCars(check: () -> Unit) {
        timeMs = (0L..60_000L step 100).first { time ->
            timeMs = time
            listOf(0.0 to -45.0, 40.0 to -45.0, 40.0 to -37.0, 58.0 to -28.0).all { (yaw, pitch) ->
                val toGround = eye.upM / -sin(Math.toRadians(pitch))
                laser(yaw, pitch) > toGround - 0.001
            }
        }
        check()
    }

    @Test
    fun `the left camera has the road in its centre at 60 m`() = withoutCars {
        val left = OdometerConfig.DEFAULT.left
        assertEquals(left.laserM!!, laser(left.yawDeg, left.pitchDeg), 0.5)
        assertEquals(roadNorthM, reachNorthM(left.yawDeg, left.pitchDeg), 0.1)
    }

    @Test
    fun `the right camera measures what it really points at`() = withoutCars {
        val right = OdometerConfig.DEFAULT.right
        assertEquals("not the 90 m of the config", 60.0, laser(right.yawDeg, right.pitchDeg), 0.5)
        assertEquals("short of the road", roadNorthM - 10, reachNorthM(right.yawDeg, right.pitchDeg), 0.5)

        assertEquals("aimed at the road", 70.0, laser(40.0, -37.0), 1.0)
        assertEquals(roadNorthM, reachNorthM(40.0, -37.0), 1.0)
        assertEquals("aimed at the road, at 90 m", 90.0, laser(58.0, -28.0), 1.0)
        assertEquals(roadNorthM, reachNorthM(58.0, -28.0), 1.0)
    }

    /** Where the roof of each car starts. */
    private fun cars(): List<Point> = road.faces.filter { !it.isOnGround && it.outwards.upM == 1.0 }.map { it.corners.first() }

    @Test
    fun `cars of both lanes go to the right`() {
        val before = cars()
        timeMs += 100
        val after = cars()
        // One that reaches the end of the road starts again.
        val moved = before.zip(after).filter { (from, to) -> to.eastM > from.eastM }
        assertTrue(moved.size >= before.size - 1)
        val speeds = moved.groupBy({ (from, _) -> from.northM < roadNorthM - 1 }, { (from, to) -> Math.round((to.eastM - from.eastM) * 10) })
        assertEquals("each lane at its own speed", mapOf(true to setOf(14L), false to setOf(20L)), speeds.mapValues { it.value.toSet() })
    }

    @Test
    fun `the laser hits the cars that pass`() {
        // Straight down over the near lane, so it measures the roof.
        val over = Point(northM = roadNorthM - 1.75, eastM = 0.0, upM = 30.0)
        val measured = (0L..60_000L step 50).map { time ->
            timeMs = time
            Math.round(road.laserDistance(over, 0.0, -90.0)!! * 10) / 10.0
        }
        assertEquals(setOf(30.0, 28.5), measured.toSet())
    }
}
