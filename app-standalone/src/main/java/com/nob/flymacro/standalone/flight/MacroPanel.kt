package com.nob.flymacro.standalone.flight

import android.app.Activity
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import com.nob.flymacro.core.macro.CrossLine
import com.nob.flymacro.core.macro.CrossLine.Plan
import com.nob.flymacro.core.macro.MacroStatus
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.demo.DemoDrone
import kotlin.math.roundToInt

/**
 * The laser and macro buttons, the target in the middle of the video and the text below it.
 * Call [refresh] a few times a second, from the main thread.
 *
 * @param demo the simulated drone, or null for a real one, which cannot fly macros yet
 * @param sideButton name of the controller's button that does the same as the macro button, if it has one
 */
class MacroPanel(private val activity: Activity, private val demo: DemoDrone?, private val sideButton: String?) {
    private val laserButton = activity.findViewById<Button>(R.id.laser)
    private val macroButton = activity.findViewById<Button>(R.id.macro)
    private val target = activity.findViewById<View>(R.id.laser_target)
    private val text = activity.findViewById<TextView>(R.id.macro_text)

    private val laser = Laser(onFailure = { show(activity.getString(R.string.laser_failed)) })
    private var videoShowsLaser = false

    /** The last result the pilot was told about. */
    private var toldStatus = demo?.macroStatus

    init {
        laserButton.setOnClickListener { laser.toggle() }
        macroButton.setOnClickListener { startOrStop() }
    }

    /** [camera] is the one with the laser, and [inMainVideo] whether the main video shows what it points at. */
    fun onVideoChanged(camera: Camera?, inMainVideo: Boolean) {
        laser.use(camera)
        videoShowsLaser = inMainVideo
        refresh()
    }

    fun startOrStop() {
        when {
            demo == null -> show(activity.getString(R.string.macros_only_in_demo))
            demo.macroStatus is MacroStatus.Running -> demo.stopMacro("you pressed stop")
            !laser.isOn -> show(activity.getString(R.string.macro_needs_laser))
            else -> when (val plan = CrossLine.plan(demo.state)) {
                is Plan.Ready -> demo.startMacro(CrossLine(plan))
                is Plan.NotReady -> show(plan.reason)
            }
        }
        refresh()
    }

    fun refresh() {
        val status = demo?.macroStatus
        val running = status as? MacroStatus.Running

        laserButton.isVisible = laser.camera != null
        laserButton.setText(if (laser.isOn) R.string.laser_on else R.string.laser_off)
        val macro = if (running != null) activity.getString(R.string.macro_stop) else CrossLine.NAME
        macroButton.text = if (sideButton == null) macro else activity.getString(R.string.side_button, sideButton, macro)

        target.isInvisible = !laser.isOn || !videoShowsLaser
        text.isVisible = running != null || laser.isOn
        text.text = running?.doing ?: laserText()

        if (status is MacroStatus.Ended && status !== toldStatus) {
            toldStatus = status
            val problem = status.problem
            show(
                if (problem == null) {
                    activity.getString(R.string.macro_finished, status.name)
                } else {
                    activity.getString(R.string.macro_stopped, status.name, problem)
                },
            )
        }
    }

    /** The distance, and what the macro would do with it. */
    private fun laserText(): String {
        val distance = laser.distanceM?.let { activity.getString(R.string.laser_distance, it) }
        val plan = when (val plan = demo?.let { CrossLine.plan(it.state) }) {
            is Plan.Ready -> activity.getString(R.string.macro_plan, plan.forwardM.roundToInt(), plan.aboveM.roundToInt())
            is Plan.NotReady -> plan.reason
            null -> if (distance == null) activity.getString(R.string.laser_no_distance) else null
        }
        return listOfNotNull(distance, plan).joinToString(" · ")
    }

    fun stop() = laser.stop()

    private fun show(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
}
