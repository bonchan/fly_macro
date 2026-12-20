package com.nob.flymacro.standalone.macros

import android.content.Context
import com.nob.flymacro.core.macro.MacroCatalog
import com.nob.flymacro.core.macro.MacroType
import com.nob.flymacro.standalone.R

/** What a macro button can do. The app saves [id], so never change it. */
sealed interface ButtonAction {
    val id: String

    fun label(context: Context): String

    data class Fly(val type: MacroType) : ButtonAction {
        override val id = type.id
        override fun label(context: Context) = type.name
    }

    /** Adds what the laser hits to the line that macros can follow. */
    data object MarkLine : ButtonAction {
        override val id = "mark-line"
        override fun label(context: Context) = context.getString(R.string.mark_line)
    }

    data object None : ButtonAction {
        override val id = "none"
        override fun label(context: Context) = context.getString(R.string.no_action)
    }

    companion object {
        val all: List<ButtonAction> = MacroCatalog.all.map(::Fly) + MarkLine + None

        fun of(id: String?): ButtonAction? = all.find { it.id == id }
    }
}
