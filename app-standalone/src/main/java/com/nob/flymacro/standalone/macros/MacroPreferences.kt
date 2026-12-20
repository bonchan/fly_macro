package com.nob.flymacro.standalone.macros

import android.content.Context
import androidx.core.content.edit
import com.nob.flymacro.core.macro.FlightType
import com.nob.flymacro.core.macro.MacroType
import com.nob.flymacro.core.macro.Setting
import com.nob.flymacro.core.macro.SettingValues
import com.nob.flymacro.standalone.controller.SideButton

/** What the pilot chose in the macros manager for one type of [flight]. Kept when the app closes. */
class MacroPreferences(context: Context, private val flight: FlightType) {
    private val saved = context.applicationContext.getSharedPreferences("macros", Context.MODE_PRIVATE)

    fun actionOf(button: SideButton): ButtonAction =
        ButtonAction.of(flight, saved.getString(nameOf(flight, button), null)) ?: ButtonAction.defaultOf(flight, button)

    fun setAction(button: SideButton, action: ButtonAction) = saved.edit { putString(nameOf(flight, button), action.id) }

    fun valuesOf(type: MacroType): SettingValues {
        val chosen = type.settings.filter { saved.contains(nameOf(type, it)) }
        return SettingValues(chosen.associate { it.id to saved.getFloat(nameOf(type, it), 0f).toDouble() })
    }

    fun setValue(type: MacroType, setting: Setting, value: Double) =
        saved.edit { putFloat(nameOf(type, setting), setting.clean(value).toFloat()) }

    /** Back to the default settings. */
    fun reset(type: MacroType) = saved.edit { type.settings.forEach { remove(nameOf(type, it)) } }

    /** How far the last flights along a line went. Those of demo mode do not count for a real drone. */
    fun flightsM(isDemo: Boolean): List<Double> =
        saved.getString(flightsName(isDemo), null).orEmpty().split(' ').mapNotNull { it.toDoubleOrNull() }

    fun setFlightsM(isDemo: Boolean, lengthsM: List<Double>) =
        saved.edit { putString(flightsName(isDemo), lengthsM.joinToString(" ")) }

    private fun flightsName(isDemo: Boolean) = if (isDemo) "flights.demo" else "flights"
    private fun nameOf(type: MacroType, setting: Setting) = "setting.${type.id}.${setting.id}"

    companion object {
        /** Never change these names. Power lines came first, so its buttons were saved without a type. */
        internal fun nameOf(flight: FlightType, button: SideButton) = when (flight) {
            FlightType.POWER_LINES -> "button.${button.name}"
            FlightType.WALL -> "button.wall.${button.name}"
            FlightType.ODOMETER -> "button.odometer.${button.name}"
        }
    }
}
