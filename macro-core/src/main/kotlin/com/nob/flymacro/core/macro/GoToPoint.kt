package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.drone.LocalPoint
import com.nob.flymacro.core.wall.WallStop
import kotlin.math.roundToInt

/** Flies to the point the pilot selected, at the height it was set, whatever pass the wall was on. */
object GoToPoint : MacroType {
    override val id = "go-to-point"
    override val name = "Go to point"
    override val description = "Flies to the point you selected, at the height it was set, also if it is off. It climbs " +
        "first if the point is higher, flies straight there with the nose into the wind, and descends at the end if it is " +
        "lower. It does not avoid obstacles: look at what is in between."

    val SPEED = Setting.speed(default = 5.0, min = 0.5)
    override val settings = listOf(SPEED)

    private const val THERE_M = 0.5

    override fun plan(situation: Situation, values: SettingValues): MacroPlan {
        val drone = situation.drone
        if (!drone.acceptsCommands) return MacroPlan.NotReady("Take off first")
        val point = situation.wall.selected ?: return MacroPlan.NotReady("Select a point first")
        val goal = WallStop(pass = 1, raisedM = 0.0, isForth = true, point)
        FlyWall.whyTooFar(goal, drone)?.let { return MacroPlan.NotReady(it) }
        val away = LocalFrame(drone.latitude, drone.longitude).placeOf(goal)
        if (away.distanceTo(LocalPoint(0.0, 0.0, drone.heightM)) < THERE_M) return MacroPlan.NotReady("Already at ${point.name}")

        val macro = WallFlight(
            this, drone, situation.wall.windFromDeg ?: drone.headingDeg, values[SPEED], WallRoute.to(goal, drone),
        )
        return MacroPlan.Ready(
            macro,
            "${point.name} at ${point.heightM.roundToInt()} m, ${drone.metresTo(goal).roundToInt()} m away. Look out for obstacles",
        )
    }
}
