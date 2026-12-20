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
import com.nob.flymacro.core.macro.MacroPlan
import com.nob.flymacro.core.macro.MacroStatus
import com.nob.flymacro.core.macro.MacroType
import com.nob.flymacro.core.macro.Situation
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.controller.SideButton
import com.nob.flymacro.standalone.demo.DemoDrone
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
 * @param showLine shows the marked line on the map
 */
class MacroPanel(
    private val activity: Activity,
    private val demo: DemoDrone?,
    private val hasSideButtons: Boolean,
    private val showLine: (List<GeoPoint>) -> Unit,
) {
    private val preferences = MacroPreferences(activity)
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

    /** The button that is marking a point, until another one is pressed. */
    private var marking: SideButton? = null

    init {
        laserButton.setOnClickListener { laser.toggle() }
        openManager.setOnClickListener { activity.startActivity(Intent(activity, MacrosActivity::class.java)) }

        val list = activity.findViewById<ViewGroup>(R.id.macro_buttons)
        macroButtons = SideButton.FOR_MACROS.associateWith { side ->
            val button = activity.layoutInflater.inflate(R.layout.button_view, list, false) as Button
            button.setOnClickListener { press(side) }
            button.setOnLongClickListener {
                val marks = preferences.actionOf(side) == ButtonAction.MarkLine && !isRunning
                if (marks) clearLine()
                marks
            }
            list.addView(button)
            button
        }
    }

    private val isRunning get() = demo?.macroStatus is MacroStatus.Running

    /** [camera] is the one with the laser, and [inMainVideo] whether the main video shows what it points at. */
    fun onVideoChanged(camera: Camera?, inMainVideo: Boolean) {
        laser.use(camera)
        videoShowsLaser = inMainVideo
        refresh()
    }

    /** While a macro flies, any macro button stops it. */
    fun press(button: SideButton) {
        val action = preferences.actionOf(button)
        marking = null
        when {
            demo == null -> show(activity.getString(R.string.macros_only_in_demo))
            isRunning -> demo.stopMacro("you pressed stop")
            else -> when (action) {
                is ButtonAction.Fly -> when (val plan = plan(demo, action.type)) {
                    is MacroPlan.Ready -> demo.startMacro(plan.macro)
                    is MacroPlan.NotReady -> show(plan.reason)
                }
                ButtonAction.MarkLine -> {
                    marking = button
                    val problem = demo.line.mark(demo.state)
                    show(problem ?: activity.getString(R.string.point_marked, demo.line.summary))
                }
                ButtonAction.None -> show(activity.getString(R.string.button_unused))
            }
        }
        refresh()
    }

    /** Call when a button of the controller has been down for a while after [press]. */
    fun hold(button: SideButton) {
        if (marking == button) clearLine()
    }

    private fun clearLine() {
        demo?.line?.clear()
        show(activity.getString(R.string.line_cleared))
        refresh()
    }

    private fun plan(demo: DemoDrone, type: MacroType): MacroPlan =
        type.plan(Situation(demo.state, demo.line.points), preferences.valuesOf(type))

    fun refresh() {
        val status = demo?.macroStatus
        val running = status as? MacroStatus.Running
        val marked = demo?.line?.points.orEmpty()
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
        showLine(marked)

        for ((side, button) in macroButtons) {
            val action = actions.getValue(side)
            val name = when {
                action is ButtonAction.Fly && action.type == running?.type -> activity.getString(R.string.macro_stop)
                action == ButtonAction.MarkLine && marked.isNotEmpty() ->
                    activity.getString(R.string.mark_line_count, marked.size)
                else -> action.label(activity)
            }
            val canUse = when (action) {
                is ButtonAction.Fly -> action.type == running?.type || plans[action.type] is MacroPlan.Ready
                ButtonAction.MarkLine -> running == null && laser.distanceM != null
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

    fun stop() = laser.stop()

    /** Replaces the last message, so the pilot never reads an old one. */
    private fun show(text: String) {
        message?.cancel()
        message = Toast.makeText(activity, text, Toast.LENGTH_LONG).also { it.show() }
    }

    private companion object {
        const val DIMMED = 0.5f
    }
}
