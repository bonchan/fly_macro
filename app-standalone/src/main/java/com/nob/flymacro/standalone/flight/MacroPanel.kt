package com.nob.flymacro.standalone.flight

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.macro.FlightType
import com.nob.flymacro.core.macro.LastFlights
import com.nob.flymacro.core.macro.Macro
import com.nob.flymacro.core.macro.MacroPlan
import com.nob.flymacro.core.macro.MacroStatus
import com.nob.flymacro.core.macro.MacroType
import com.nob.flymacro.core.macro.Situation
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.controller.SideButton
import com.nob.flymacro.standalone.demo.DemoDrone
import com.nob.flymacro.standalone.lines.LineStore
import com.nob.flymacro.standalone.macros.ButtonAction
import com.nob.flymacro.standalone.macros.MacroPreferences
import com.nob.flymacro.standalone.macros.MacrosActivity

/**
 * The laser and macro buttons, the target in the middle of the video and the text below it.
 * Every macro button of the controller is also on the screen, for controllers without them.
 * Call [refresh] a few times a second, from the main thread.
 *
 * @param demo the simulated drone, or null for a real one, which cannot fly macros yet
 * @param hasSideButtons whether the controller has the R buttons, to name them on the screen
 */
class MacroPanel(
    private val activity: Activity,
    private val demo: DemoDrone?,
    private val hasSideButtons: Boolean,
) {
    private val preferences = MacroPreferences(activity, FlightType.POWER_LINES)
    private val lastFlights = (demo != null).let { isDemo ->
        LastFlights(preferences.flightsM(isDemo)) { preferences.setFlightsM(isDemo, it) }
    }
    private val laserButton = activity.findViewById<Button>(R.id.laser)
    private val openManager = activity.findViewById<View>(R.id.open_macros)
    private val target = activity.findViewById<View>(R.id.laser_target)
    private val text = activity.findViewById<TextView>(R.id.macro_text)
    private val macroButtons: Map<SideButton, Button>

    private val laser = Laser(onFailure = { show(activity.getString(R.string.laser_failed)) })
    private var videoShowsLaser = false
    private var message: Toast? = null

    /** The last result the pilot was told about. */
    private var toldStatus = demo?.macroStatus

    init {
        laserButton.setOnClickListener { laser.toggle() }
        openManager.setOnClickListener { activity.startActivity(Intent(activity, MacrosActivity::class.java)) }

        val list = activity.findViewById<ViewGroup>(R.id.macro_buttons)
        macroButtons = SideButton.FOR_MACROS.associateWith { side ->
            val button = activity.layoutInflater.inflate(R.layout.button_view, list, false) as Button
            button.setOnClickListener { press(side) }
            list.addView(button)
            button
        }
    }

    val isRunning get() = demo?.macroStatus is MacroStatus.Running

    /** [camera] is the one with the laser, and [inMainVideo] whether the main video shows what it points at. */
    fun onVideoChanged(camera: Camera?, inMainVideo: Boolean) {
        laser.use(camera)
        videoShowsLaser = inMainVideo
        refresh()
    }

    /** While a macro flies, any macro button stops it. */
    fun press(button: SideButton) {
        val action = preferences.actionOf(button)
        when {
            demo == null -> show(activity.getString(R.string.macros_only_in_demo))
            isRunning -> demo.stopMacro("you pressed stop")
            else -> when (action) {
                is ButtonAction.Fly -> when (val plan = plan(demo, action.type)) {
                    is MacroPlan.Ready -> start(demo, plan.macro)
                    is MacroPlan.NotReady -> show(plan.reason)
                }
                ButtonAction.None -> show(activity.getString(R.string.button_unused))
            }
        }
        refresh()
    }

    /** The drone took a photo here. */
    fun onPhoto(place: GeoPoint) {
        if (demo == null) return
        lastFlights.onStatus(demo.macroStatus, demo.state)
        lastFlights.onPhoto(place)
    }

    private fun start(demo: DemoDrone, macro: Macro) {
        val state = demo.state
        lastFlights.onStart(macro, state)
        LineStore.update { it.withMacroFrom(state.latitude, state.longitude, state.headingDeg) }
        demo.startMacro(macro)
    }

    private fun plan(demo: DemoDrone, type: MacroType): MacroPlan {
        val lines = LineStore.map
        val state = demo.state
        val situation = Situation(state, lines.selected, lines.travel.direction, lastFlights.lengthsM(state))
        return type.plan(situation, preferences.valuesOf(type))
    }

    fun refresh() {
        val status = demo?.macroStatus
        if (demo != null && status != null) lastFlights.onStatus(status, demo.state)
        val running = status as? MacroStatus.Running
        val actions = macroButtons.mapValues { (side, _) -> preferences.actionOf(side) }
        val plans = if (demo == null || running != null) {
            emptyMap()
        } else {
            actions.values.filterIsInstance<ButtonAction.Fly>().map { it.type }.distinct().associateWith { plan(demo, it) }
        }

        laserButton.isVisible = laser.camera != null
        laserButton.setText(if (laser.isOn) R.string.laser_on else R.string.laser_off)
        openManager.isEnabled = running == null
        openManager.alpha = if (running == null) 1f else DIMMED
        target.isInvisible = !laser.isOn || !videoShowsLaser

        for ((side, button) in macroButtons) {
            val action = actions.getValue(side)
            val name = when {
                action is ButtonAction.Fly && action.type == running?.type -> activity.getString(R.string.macro_stop)
                else -> action.label(activity)
            }
            val canUse = when (action) {
                is ButtonAction.Fly -> action.type == running?.type || plans[action.type] is MacroPlan.Ready
                ButtonAction.None -> false
            }
            button.isVisible = action != ButtonAction.None
            button.text = if (hasSideButtons) activity.getString(R.string.side_button, side.name, name) else name
            // Still reacts when dimmed: pressing it tells why it cannot start.
            button.alpha = if (canUse) 1f else DIMMED
        }

        val lines = if (running != null) listOf(running.doing) else laserText() + plansText(plans)
        text.isVisible = lines.isNotEmpty()
        text.text = lines.joinToString("\n")

        if (status is MacroStatus.Ended && status !== toldStatus) {
            toldStatus = status
            val problem = status.problem
            show(
                if (problem == null) {
                    activity.getString(R.string.macro_finished, status.type.name)
                } else {
                    activity.getString(R.string.macro_stopped, status.type.name, problem)
                },
            )
        }
    }

    private fun laserText(): List<String> {
        if (!laser.isOn) return emptyList()
        val distanceM = laser.distanceM ?: return listOf(activity.getString(R.string.laser_no_distance))
        return listOf(activity.getString(R.string.laser_distance, distanceM))
    }

    /** What every macro that can start would do. */
    private fun plansText(plans: Map<MacroType, MacroPlan>): List<String> = plans.mapNotNull { (type, plan) ->
        (plan as? MacroPlan.Ready)?.let { activity.getString(R.string.macro_plan, type.name, it.summary) }
    }

    fun stop() {
        demo?.let { lastFlights.finish(it.state) }
        laser.stop()
    }

    /** Replaces the last message, so the pilot never reads an old one. */
    fun show(text: String) {
        message?.cancel()
        message = Toast.makeText(activity, text, Toast.LENGTH_LONG).also { it.show() }
    }

    private companion object {
        const val DIMMED = 0.5f
    }
}
