package com.nob.flymacro.standalone.wall

import android.content.Context
import android.graphics.Paint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import com.nob.flymacro.core.drone.compassName
import com.nob.flymacro.core.drone.degreesApart
import com.nob.flymacro.core.wall.Wall
import com.nob.flymacro.core.wall.WallPoint
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.repeatWhileHeld
import kotlin.math.roundToInt

/**
 * The wind and the points, over the video or the map. A tap on the wind shows the buttons to change it, and a tap on a
 * point selects it and shows its own.
 */
class WallPanel(private val root: View, private val actions: Actions) {
    /** What the pilot can do here. */
    interface Actions {
        /** The drone looks into the wind now. */
        fun windFromNose()
        
        /** Negative to the left. */
        fun turnWind(byDeg: Double)

        /** A new point where the drone is. */
        fun addHere()
        fun select(name: String)
        
        /** One metre, or down. */
        fun raise(name: String, up: Boolean)
        fun turn(name: String, on: Boolean)
        fun moveHere(name: String)
        fun remove(name: String)
        fun removeAll()
    }

    private val context: Context = root.context
    private val compass = root.findViewById<WindCompass>(R.id.wind_compass)
    private val windText = root.findViewById<TextView>(R.id.wind_text)
    private val windButtons = root.findViewById<View>(R.id.wind_buttons)
    private val windDegrees = root.findViewById<TextView>(R.id.wind_degrees)
    private val points = root.findViewById<ViewGroup>(R.id.points)
    private val noPoints = root.findViewById<View>(R.id.no_points)
    private val pointButtons = root.findViewById<View>(R.id.point_buttons)
    private val pointHeight = root.findViewById<TextView>(R.id.point_height)
    private val pointOn = root.findViewById<Button>(R.id.point_on)

    private var wall = Wall()
    private var headingDeg: Double? = null

    init {
        root.findViewById<View>(R.id.wind).setOnClickListener { windButtons.isVisible = !windButtons.isVisible }
        root.findViewById<View>(R.id.wind_left).repeatWhileHeld { actions.turnWind(-WIND_STEP_DEG) }
        root.findViewById<View>(R.id.wind_right).repeatWhileHeld { actions.turnWind(WIND_STEP_DEG) }
        root.findViewById<View>(R.id.wind_from_nose).setOnClickListener { actions.windFromNose() }

        root.findViewById<View>(R.id.add_here).setOnClickListener { actions.addHere() }
        root.findViewById<View>(R.id.point_lower).repeatWhileHeld { onSelected { actions.raise(it.name, up = false) } }
        root.findViewById<View>(R.id.point_higher).repeatWhileHeld { onSelected { actions.raise(it.name, up = true) } }
        pointOn.setOnClickListener { onSelected { actions.turn(it.name, !it.isOn) } }
        root.findViewById<View>(R.id.point_more).setOnClickListener { button -> onSelected { showMore(button, it) } }
    }

    private fun onSelected(run: (WallPoint) -> Unit) {
        wall.selected?.let(run)
    }

    private fun showMore(button: View, point: WallPoint) = PopupMenu(context, button).run {
        fun add(title: String, run: () -> Unit) = menu.add(title).setOnMenuItemClickListener {
            run()
            true
        }
        add(context.getString(R.string.point_move_here, point.name)) { actions.moveHere(point.name) }
        add(context.getString(R.string.point_remove, point.name)) { actions.remove(point.name) }
        add(context.getString(R.string.point_remove_all)) { actions.removeAll() }
        show()
    }

    fun show(wall: Wall) {
        this.wall = wall
        windDegrees.text = wall.windFromDeg?.let { context.getString(R.string.degrees, it.roundToInt()) } ?: "–"
        showWind()

        noPoints.isVisible = wall.points.isEmpty()
        while (points.childCount < wall.points.size) LayoutInflater.from(context).inflate(R.layout.button_point, points)
        for (i in 0 until points.childCount) {
            val button = points.getChildAt(i) as Button
            val point = wall.points.getOrNull(i)
            button.isVisible = point != null
            if (point == null) continue
            button.text = point.name
            button.isSelected = point == wall.selected
            button.alpha = if (point.isOn) 1f else DIMMED
            button.paintFlags = if (point.isOn) {
                button.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            } else {
                button.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            }
            button.setOnClickListener { actions.select(point.name) }
        }

        val selected = wall.selected
        pointButtons.isVisible = selected != null
        if (selected == null) return
        pointHeight.text = context.getString(R.string.point_height, selected.name, selected.heightM.roundToInt())
        pointOn.setText(if (selected.isOn) R.string.point_is_on else R.string.point_is_off)
    }

    /** Call it several times a second. */
    fun showNose(headingDeg: Double?) {
        if (headingDeg == this.headingDeg) return
        this.headingDeg = headingDeg
        showWind()
    }

    private fun showWind() {
        val fromDeg = wall.windFromDeg
        val headingDeg = headingDeg
        compass.show(fromDeg, headingDeg)
        val wind = if (fromDeg == null) {
            context.getString(R.string.wind_not_set)
        } else {
            context.getString(R.string.wind_from, compassName(fromDeg), fromDeg.roundToInt())
        }
        val nose = if (fromDeg == null || headingDeg == null) null else {
            val offDeg = degreesApart(fromDeg, headingDeg).roundToInt()
            if (offDeg <= FACING_DEG) context.getString(R.string.nose_into_wind) else context.getString(R.string.nose_off_wind, offDeg)
        }
        windText.text = listOfNotNull(wind, nose).joinToString("\n")
    }

    private companion object {
        const val WIND_STEP_DEG = 5.0
        const val FACING_DEG = 5
        const val DIMMED = 0.5f
    }
}
