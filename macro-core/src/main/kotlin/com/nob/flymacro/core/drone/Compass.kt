package com.nob.flymacro.core.drone

import kotlin.math.abs
import kotlin.math.roundToInt

private val COMPASS = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")

/** The closest of eight directions, for the pilot. */
fun compassName(degrees: Double): String = COMPASS[(degrees.mod(360.0) / 45).roundToInt() % COMPASS.size]

/** The angle between two directions, from 0 to 180. */
fun degreesApart(one: Double, other: Double): Double = abs((one - other + 180.0).mod(360.0) - 180.0)
