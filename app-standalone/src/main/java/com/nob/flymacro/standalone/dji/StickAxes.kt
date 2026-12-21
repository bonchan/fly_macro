package com.nob.flymacro.standalone.dji

import com.nob.flymacro.core.drone.MoveCommand

/**
 * A [MoveCommand] with DJI's names, for its virtual stick in velocity mode, relative to the nose (`BODY`). DJI's names
 * are easy to mix up: here roll is the speed forward and pitch the speed to the right, as in the table on DJI's
 * flight controller page. Its text says the opposite, so check it in the simulator with a slow move.
 *
 * @property roll metres per second forward, negative back
 * @property pitch metres per second to the right, negative left
 * @property throttle metres per second up, negative down
 * @property yaw degrees per second, positive clockwise seen from above
 */
data class DjiVelocity(val roll: Double, val pitch: Double, val throttle: Double, val yaw: Double)

fun MoveCommand.toDjiVelocity() = DjiVelocity(
    roll = forwardMps,
    pitch = rightMps,
    throttle = upMps,
    yaw = yawRateDegPerSec,
)
