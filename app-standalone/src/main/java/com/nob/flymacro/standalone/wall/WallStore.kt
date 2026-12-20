package com.nob.flymacro.standalone.wall

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.nob.flymacro.core.wall.Wall
import com.nob.flymacro.standalone.BuildConfig
import com.nob.flymacro.standalone.demo.DemoWall
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The pilot's wall, kept when the app closes. Demo mode has its own, so a real drone never flies to its points. */
class WallStore private constructor(private val name: String) {
    private val _changes = MutableStateFlow(Wall())
    val changes: StateFlow<Wall> = _changes.asStateFlow()

    /** Any thread can ask. */
    val wall: Wall get() = _changes.value

    private fun load(unused: Wall) {
        _changes.value = saved.getString(name, null)?.let(Wall::of) ?: unused
    }

    @Synchronized
    fun update(change: (Wall) -> Wall) {
        val before = wall
        _changes.update(change)
        if (wall != before) saved.edit { putString(name, wall.toText()) }
    }

    companion object {
        private lateinit var saved: SharedPreferences
        private val real = WallStore("wall")
        private val demo = WallStore("wall.demo")

        /** Call once, when the app starts. */
        fun start(context: Context) {
            saved = context.getSharedPreferences("walls", Context.MODE_PRIVATE)
            real.load(unused = Wall())
            demo.load(unused = DemoWall.madeUp(BuildConfig.START_LATITUDE, BuildConfig.START_LONGITUDE))
        }

        fun of(isDemo: Boolean) = if (isDemo) demo else real
    }
}
