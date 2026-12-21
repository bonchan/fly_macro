package com.nob.flymacro.standalone.lines

import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.core.inspection.Inspections
import com.nob.flymacro.core.inspection.Shot
import com.nob.flymacro.core.lines.LineMap
import com.nob.flymacro.core.lines.PowerLine
import com.nob.flymacro.core.macro.FlightType
import com.nob.flymacro.core.macro.LastFlights
import com.nob.flymacro.core.macro.Macro
import com.nob.flymacro.core.macro.MacroStatus
import com.nob.flymacro.core.macro.Situation
import com.nob.flymacro.standalone.BuildConfig
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.demo.DemoLandscape
import com.nob.flymacro.standalone.demo.DemoScene
import com.nob.flymacro.standalone.macros.MacroPreferences
import com.nob.flymacro.standalone.types.FlightPart
import com.nob.flymacro.standalone.types.FlightScreen
import com.nob.flymacro.standalone.types.FlightSetup
import kotlinx.coroutines.launch
import kotlin.math.hypot

/** Inspects power lines: the pilot's lines on the map, and the inspection that gets the photos. */
object PowerLines : FlightSetup {
    override val screens = mapOf(R.string.lines to LinesActivity::class.java)
    override val hasPitchButtons = true

    /** Next to the selected line, or to a made-up one. */
    override fun demoScene(): DemoScene = LineStore.map.selected?.let(DemoLandscape::nextTo)
        ?: DemoLandscape.madeUp(BuildConfig.START_LATITUDE, BuildConfig.START_LONGITUDE)

    /** The selected line, if it is close enough to fly to, or a made-up one north of [home]. */
    override fun simulatorScene(home: GeoPoint): DemoScene {
        val frame = LocalFrame(home.latitude, home.longitude)
        fun isNear(point: GeoPoint) = frame.toLocal(point).run { hypot(northM, eastM) } < NEAR_LINE_M
        return LineStore.map.selected?.takeIf { it.points.any(::isNear) }?.let(DemoLandscape::nextTo)
            ?: DemoLandscape.madeUp(home.latitude, home.longitude)
    }

    private const val NEAR_LINE_M = 3000.0

    override fun addTo(screen: FlightScreen): FlightPart = PowerLinesPart(screen)
}

private class PowerLinesPart(private val screen: FlightScreen) : FlightPart {
    private val activity = screen.activity
    private val isDemo = screen.demo != null
    private val linesOnMap = LinesOnMap(screen.map, ::select)
    private val lastFlights = MacroPreferences(activity, FlightType.POWER_LINES).let { preferences ->
        LastFlights(preferences.flightsM(isDemo)) { preferences.setFlightsM(isDemo, it) }
    }
    private val goToLine: View
    private val inspectionText: TextView

    init {
        activity.layoutInflater.inflate(R.layout.map_buttons_lines, screen.mapButtons)
        activity.layoutInflater.inflate(R.layout.panel_inspection, screen.panel)
        goToLine = screen.mapButtons.findViewById(R.id.go_to_line)
        inspectionText = screen.panel.findViewById(R.id.inspection_text)

        goToLine.setOnClickListener {
            screen.stopFollowingDrone()
            linesOnMap.goToLines()
        }
        screen.mapButtons.findViewById<View>(R.id.open_lines).setOnClickListener { openLines() }
        inspectionText.setOnClickListener { openLines() }

        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { LineStore.changes.collect(::showLines) }
                launch { InspectionStore.changes.collect(::showInspection) }
            }
        }
    }

    private fun showLines(lines: LineMap) {
        linesOnMap.show(lines)
        goToLine.isVisible = lines.lines.isNotEmpty()
    }

    private fun openLines() {
        if (screen.isMacroRunning) return screen.show(activity.getString(R.string.stop_macro_first))
        activity.startActivity(Intent(activity, LinesActivity::class.java))
    }

    private fun showInspection(inspections: Inspections) {
        val inspection = inspections.current
        linesOnMap.show(inspection)
        val waiting = inspections.waiting.count { it.isDemo == isDemo }
        inspectionText.isVisible = inspection != null || waiting > 0
        if (inspection == null) {
            inspectionText.text = activity.resources.getQuantityString(R.plurals.photos_waiting, waiting, waiting)
            return
        }
        val photos = inspection.photos.size
        val count = activity.resources.getQuantityString(R.plurals.photos, photos, photos)
        inspectionText.text = when {
            inspection.isDemo == isDemo -> activity.getString(R.string.inspection_now, inspection.name, inspection.percent, count)
            isDemo -> activity.getString(R.string.inspection_is_real, inspection.name)
            else -> activity.getString(R.string.inspection_is_demo, inspection.name)
        }
    }

    /** The pilot tapped a line on the map. Not during a macro, which goes on along the line it started with. */
    private fun select(line: PowerLine) {
        if (screen.isMacroRunning) return screen.show(activity.getString(R.string.stop_macro_first))
        LineStore.update { it.toggle(line) }
        val selected = LineStore.map.selected
        screen.show(
            if (selected == null) {
                activity.getString(R.string.nothing_selected)
            } else {
                activity.getString(R.string.selected, selected.name)
            },
        )
    }

    override fun situation(drone: DroneState): Situation {
        val lines = LineStore.map
        return Situation(drone, lines.selected, lines.travel.direction, lastFlights.lengthsM(drone))
    }

    override fun onMacroStart(macro: Macro, drone: DroneState) {
        lastFlights.onStart(macro, drone)
        LineStore.update { it.withMacroFrom(drone.latitude, drone.longitude, drone.headingDeg) }
    }

    override fun onMacroStatus(status: MacroStatus, drone: DroneState) = lastFlights.onStatus(status, drone)

    override fun onPhoto(photo: Shot?) {
        if (photo == null) return screen.show(activity.getString(R.string.photo_without_position))
        screen.macroDrone?.let {
            lastFlights.onStatus(it.macroStatus, it.state)
            lastFlights.onPhoto(photo.position)
        }
        // The camera sees the bench there, and the place is made up: it would mark real towers as done.
        if (screen.isInSimulator) return screen.show(activity.getString(R.string.photo_in_simulator))
        LineStore.update { it.withPhotoAt(photo.position.latitude, photo.position.longitude) }
        InspectionStore.addPhoto(photo, LineStore.map.selected?.id, isDemo) { problem ->
            if (!activity.isDestroyed) screen.show(activity.getString(problem))
        }
    }

    override fun refresh() = linesOnMap.refresh()

    override fun stop() {
        screen.macroDrone?.let { lastFlights.finish(it.state) }
    }
}
