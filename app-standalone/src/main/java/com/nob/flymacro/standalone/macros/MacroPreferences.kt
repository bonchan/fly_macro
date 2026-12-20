package com.nob.flymacro.standalone.macros

import android.content.Context
import androidx.core.content.edit
import com.nob.flymacro.core.macro.CrossLine
import com.nob.flymacro.core.macro.FollowLine
import com.nob.flymacro.core.macro.MacroType
import com.nob.flymacro.core.macro.Setting
import com.nob.flymacro.core.macro.SettingValues
import com.nob.flymacro.standalone.controller.SideButton

/** What the pilot chose in the macros manager. Kept when the app closes. */
class MacroPreferences(context: Context) {
    private val saved = context.applicationContext.getSharedPreferences("macros", Context.MODE_PRIVATE)

    fun actionOf(button: SideButton): ButtonAction =
        ButtonAction.of(saved.getString(nameOf(button), null)) ?: DEFAULT_ACTIONS[button] ?: ButtonAction.None

    fun setAction(button: SideButton, action: ButtonAction) = saved.edit { putString(nameOf(button), action.id) }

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
    private fun nameOf(button: SideButton) = "button.${button.name}"
    private fun nameOf(type: MacroType, setting: Setting) = "setting.${type.id}.${setting.id}"

    private companion object {
        val DEFAULT_ACTIONS = mapOf(
            SideButton.R1 to ButtonAction.Fly(CrossLine),
            SideButton.R2 to ButtonAction.Fly(FollowLine),
        )
    }
}
