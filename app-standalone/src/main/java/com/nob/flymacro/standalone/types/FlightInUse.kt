package com.nob.flymacro.standalone.types

import android.content.Context
import androidx.core.content.edit
import com.nob.flymacro.core.macro.FlightType

/**
 * Remembers the type of flight the pilot is in, to go straight back to it if the app closes in the middle.
 *
 * The flight screen is only remembered once it [worked][remember] for a while, and is forgotten when it opens. So if it
 * fails as soon as it opens, the app stays in the first screen the next time, instead of failing again and again.
 *
 * @param read what was saved, or null
 * @param write saves it at once, because the app may be about to fail
 */
class FlightInUse(private val read: () -> String?, private val write: (String?) -> Unit) {

    /** The one to go back to when the app starts, or null to let the pilot choose. */
    val type: FlightType? get() = FlightType.of(read())

    /** The flight screen has been open for [WORKS_AFTER_MS]. */
    fun remember(type: FlightType) = write(type.id)

    /** A flight screen is about to open, or the pilot chose to do something else. */
    fun forget() = write(null)

    companion object {
        const val WORKS_AFTER_MS = 5000L
        private const val TYPE = "type"

        fun of(context: Context): FlightInUse {
            val saved = context.applicationContext.getSharedPreferences("flight-in-use", Context.MODE_PRIVATE)
            return FlightInUse({ saved.getString(TYPE, null) }, { saved.edit(commit = true) { putString(TYPE, it) } })
        }
    }
}
