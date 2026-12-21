package com.nob.flymacro.standalone.flight

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import com.nob.flymacro.core.macro.FlightType
import com.nob.flymacro.core.macro.MacroCatalog
import com.nob.flymacro.core.macro.MacroPlan
import com.nob.flymacro.core.macro.MacroStatus
import com.nob.flymacro.core.macro.MacroType
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.controller.SideButton
import com.nob.flymacro.standalone.macros.ButtonAction
import com.nob.flymacro.standalone.macros.MacroPreferences
import com.nob.flymacro.standalone.macros.MacrosActivity
import com.nob.flymacro.standalone.types.FlightPart
import com.nob.flymacro.standalone.types.open

/**
 * The macro buttons, the laser's target in the middle of the video and the text below it.
 * Every macro button of the controller is also on the screen, above it, and for controllers without them.
 * Call [refresh] a few times a second, from the main thread.
 *
 * @param flight what the pilot flies for, which decides the macros
 * @param part tells the macros what they need to know, and hears about them
 * @param drone what flies the macros: the demo drone, or the real one while DJI's simulator runs on it
 */
class MacroPanel(
    private val activity: Activity,
    private val flight: FlightType,
    private val part: FlightPart,
    private val drone: MacroDrone?,
) {
    private val preferences = MacroPreferences(activity, flight)
    private val hasMacros = MacroCatalog.of(flight).isNotEmpty()
    private val openManager = activity.findViewById<View>(R.id.open_macros)
    private val target = activity.findViewById<View>(R.id.laser_target)
    private val text = activity.findViewById<TextView>(R.id.macro_text)
    private val macroButtons: Map<SideButton, Button>

    private val laser = Laser()
    private var videoShowsLaser = false
    private var message: Toast? = null

    /** The last result the pilot was told about. */
    private var toldStatus = drone?.macroStatus

    init {
        openManager.isVisible = hasMacros
        openManager.setOnClickListener { activity.open(MacrosActivity::class.java, flight) }

        val list = activity.findViewById<ViewGroup>(R.id.macro_buttons)
        list.isVisible = hasMacros
        macroButtons = SideButton.FOR_MACROS.associateWith { side ->
            val button = activity.layoutInflater.inflate(R.layout.button_view, list, false) as Button
            button.setOnClickListener { press(side) }
            list.addView(button)
            button
        }
    }

    val isRunning get() = drone?.macroStatus is MacroStatus.Running

    /**
     * [camera] is the one whose laser to use, or null to leave the lasers to the type of flight, and [inMainVideo] whether
     * the main video shows what it points at.
     */
    fun onVideoChanged(camera: Camera?, inMainVideo: Boolean) {
        laser.use(camera)
        videoShowsLaser = inMainVideo
        refresh()
    }

    /** While a macro flies, any macro button stops it. */
    fun press(button: SideButton) {
        val action = preferences.actionOf(button)
        when {
            !hasMacros -> show(activity.getString(R.string.no_macros))
            drone == null -> show(activity.getString(R.string.macros_only_in_demo))
            isRunning -> drone.stopMacro("you pressed stop")
            !drone.canFlyMacros -> show(activity.getString(R.string.macros_only_in_demo))
            else -> when (action) {
                is ButtonAction.Fly -> when (val plan = plan(drone, action.type)) {
                    is MacroPlan.Ready -> {
                        part.onMacroStart(plan.macro, drone.state)
                        drone.startMacro(plan.macro)
                    }
                    is MacroPlan.NotReady -> show(plan.reason)
                }
                ButtonAction.None -> show(activity.getString(R.string.button_unused))
            }
        }
        refresh()
    }

    private fun plan(drone: MacroDrone, type: MacroType): MacroPlan =
        type.plan(part.situation(drone.state), preferences.valuesOf(type))

    fun refresh() {
        laser.refresh()
        val drone = drone
        val status = drone?.macroStatus
        if (drone != null && status != null) part.onMacroStatus(status, drone.state)
        val running = status as? MacroStatus.Running
        val actions = macroButtons.mapValues { (side, _) -> preferences.actionOf(side) }
        val plans = if (drone == null || !drone.canFlyMacros || running != null) {
            emptyMap()
        } else {
            actions.values.filterIsInstance<ButtonAction.Fly>().map { it.type }.distinct().associateWith { plan(drone, it) }
        }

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
            // Each keeps its place above the controller's button.
            button.isInvisible = action == ButtonAction.None
            button.text = name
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
        val drone = drone
        if (drone != null && drone.simulatesLaser) {
            val simulatedM = drone.state.camera.laserM ?: return listOf(activity.getString(R.string.laser_no_distance))
            return listOf(activity.getString(R.string.laser_distance, simulatedM))
        }
        if (!laser.isPresent) return emptyList()
        val distanceM = laser.distanceM ?: return listOf(activity.getString(R.string.laser_no_distance))
        return listOf(activity.getString(R.string.laser_distance, distanceM))
    }

    /** What every macro that can start would do. */
    private fun plansText(plans: Map<MacroType, MacroPlan>): List<String> = plans.mapNotNull { (type, plan) ->
        (plan as? MacroPlan.Ready)?.let { activity.getString(R.string.macro_plan, type.name, it.summary) }
    }

    fun stop() = laser.stop()

    /** Replaces the last message, so the pilot never reads an old one. */
    fun show(text: String) {
        message?.cancel()
        message = Toast.makeText(activity, text, Toast.LENGTH_LONG).also { it.show() }
    }

    private companion object {
        const val DIMMED = 0.5f
    }
}
