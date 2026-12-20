package com.nob.flymacro.standalone.macros

import android.content.Context
import com.nob.flymacro.core.macro.FlightType
import com.nob.flymacro.core.macro.MacroCatalog
import com.nob.flymacro.core.macro.MacroType
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.controller.SideButton

/** What a macro button can do. The app saves [id], so never change it. */
sealed interface ButtonAction {
    val id: String

    fun label(context: Context): String

    data class Fly(val type: MacroType) : ButtonAction {
        override val id = type.id
        override fun label(context: Context) = type.name
    }

    data object None : ButtonAction {
        override val id = "none"
        override fun label(context: Context) = context.getString(R.string.no_action)
    }

    companion object {
        fun allOf(flight: FlightType): List<ButtonAction> = MacroCatalog.of(flight).map(::Fly) + None

        /** Null if [flight] has no such action. */
        fun of(flight: FlightType, id: String?): ButtonAction? = allOf(flight).find { it.id == id }

        /** Until the pilot chooses: the first macros of [flight], in order. */
        fun defaultOf(flight: FlightType, button: SideButton): ButtonAction =
            MacroCatalog.of(flight).getOrNull(SideButton.FOR_MACROS.indexOf(button))?.let(::Fly) ?: None
    }
}
