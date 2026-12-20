package com.nob.flymacro.core.macro

/**
 * What the pilot can fly for. [MacroCatalog] has the macros of each, if it has any. Only those that work are here, because
 * the app offers them all.
 *
 * @property id the app saves it, so never change it
 * @property title short, because it goes on a button
 */
enum class FlightType(val id: String, val title: String) {
    POWER_LINES("power-lines", "Power lines"),
    WALL("wall", "Wall (beta)"),
    ODOMETER("odometer", "Odometer");

    companion object {
        fun of(id: String?): FlightType? = entries.find { it.id == id }
    }
}
