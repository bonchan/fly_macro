package com.nob.flymacro.standalone.wall

import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.macro.ContinueWall
import com.nob.flymacro.core.macro.FlightType
import com.nob.flymacro.core.macro.FlyWall
import com.nob.flymacro.core.macro.Macro
import com.nob.flymacro.core.macro.MacroStatus
import com.nob.flymacro.core.macro.Situation
import com.nob.flymacro.core.macro.WallFlight
import com.nob.flymacro.core.wall.Wall
import com.nob.flymacro.standalone.BuildConfig
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.demo.DemoScene
import com.nob.flymacro.standalone.demo.DemoWall
import com.nob.flymacro.standalone.macros.MacroPreferences
import com.nob.flymacro.standalone.types.FlightPart
import com.nob.flymacro.standalone.types.FlightScreen
import com.nob.flymacro.standalone.types.FlightSetup
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Scans a wall of air, to measure gas: the pilot's points and the wind, on the map and in a panel. */
object WallScan : FlightSetup {
    override fun demoScene(): DemoScene {
        val store = WallStore.of(isDemo = true)
        return DemoWall.near(store.wall, BuildConfig.START_LATITUDE, BuildConfig.START_LONGITUDE) { store.wall }
    }

    /** With the real wall, because the simulated drone flies to its points. */
    override fun simulatorScene(home: GeoPoint): DemoScene {
        val store = WallStore.of(isDemo = false)
        return DemoWall.near(store.wall, home.latitude, home.longitude) { store.wall }
    }

    override fun addTo(screen: FlightScreen): FlightPart = WallPart(screen)
}

private class WallPart(private val screen: FlightScreen) : FlightPart, WallPanel.Actions {
    private val activity = screen.activity
    private val store = WallStore.of(isDemo = screen.demo != null)
    private val preferences = MacroPreferences(activity, FlightType.WALL)
    private val drone = DronePlace()
    private val onMap = WallOnMap(screen.map, ::tapMap)
    private val panel: WallPanel
    private val addPoint: TextView
    private val movePoint: TextView
    private val showWall: View

    /** What the next tap on the map does. Null to select points. */
    private var placing: Placing? = null

    private sealed interface Placing {
        object New : Placing
        data class Move(val name: String) : Placing
    }

    /** The macro that flies now. */
    private var flying: WallFlight? = null
    private var toldToContinue = false

    init {
        activity.layoutInflater.inflate(R.layout.map_buttons_wall, screen.mapButtons)
        activity.layoutInflater.inflate(R.layout.panel_wall, screen.panel)
        panel = WallPanel(screen.panel, this)
        addPoint = screen.mapButtons.findViewById(R.id.add_point)
        movePoint = screen.mapButtons.findViewById(R.id.move_point)
        showWall = screen.mapButtons.findViewById(R.id.show_wall)

        addPoint.setOnClickListener { startPlacing(Placing.New) }
        movePoint.setOnClickListener { store.wall.selected?.let { startPlacing(Placing.Move(it.name)) } }
        showWall.setOnClickListener {
            screen.stopFollowingDrone()
            onMap.goToWall()
        }
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) { store.changes.collect(::show) }
        }
    }

    private fun show(wall: Wall) {
        onMap.show(wall)
        panel.show(wall)
        showWall.isVisible = wall.points.isNotEmpty()
        place(placing.takeIf { it !is Placing.Move || it.name == wall.selected?.name })
    }

    private fun say(text: Int, vararg values: Any) = screen.show(activity.getString(text, *values))

    //region Points

    /** The points stay as they are while a macro flies along them. */
    private fun edit(change: (Wall) -> Wall): Boolean {
        if (screen.isMacroRunning) {
            say(R.string.stop_macro_first)
            return false
        }
        store.update(change)
        return true
    }

    /** Where the drone is, or null after telling the pilot why a point cannot go there. */
    private fun placeOfDrone(): GeoPoint? {
        if (!drone.isFlying) say(R.string.point_needs_flight)
        else if (drone.position == null) say(R.string.point_without_position)
        return drone.position.takeIf { drone.isFlying }
    }

    override fun addHere() {
        placeOfDrone()?.let(::add)
    }

    private fun add(place: GeoPoint) {
        if (store.wall.isFull) return say(R.string.no_more_points)
        if (edit { it.add(place) }) sayWhereItIs()
    }

    /** Also its letter, because it depends on the place. */
    private fun sayWhereItIs() {
        store.wall.selected?.let { say(R.string.point_set, it.name, it.heightM.roundToInt()) }
    }

    override fun select(name: String) = store.update { it.toggle(name) }

    override fun raise(name: String, up: Boolean) {
        edit { wall -> wall.change(name) { it.raised(up) } }
    }

    override fun turn(name: String, on: Boolean) {
        edit { wall -> wall.change(name) { it.copy(isOn = on) } }
    }

    override fun moveHere(name: String) {
        val place = placeOfDrone() ?: return
        if (edit { it.move(name, place) }) sayWhereItIs()
    }

    override fun remove(name: String) {
        edit { it.remove(name) }
    }

    override fun removeAll() {
        edit { it.removeAll() }
    }

    //endregion

    //region The map

    /** The same button cancels it. */
    private fun startPlacing(what: Placing) {
        if (placing == what) return place(null)
        if (screen.isMacroRunning) return say(R.string.stop_macro_first)
        if (what == Placing.New && store.wall.isFull) return say(R.string.no_more_points)
        place(what)
        if (what is Placing.Move) say(R.string.tap_the_map, what.name) else say(R.string.tap_the_map_new)
    }

    private fun place(what: Placing?) {
        placing = what
        val selected = store.wall.selected
        addPoint.setText(if (what == Placing.New) R.string.cancel else R.string.add_point)
        movePoint.isVisible = selected != null
        movePoint.text = activity.getString(if (what is Placing.Move) R.string.cancel else R.string.move_point, selected?.name)
    }

    private fun tapMap(latitude: Double, longitude: Double, withinM: Double) {
        when (placing) {
            null -> store.wall.nearest(latitude, longitude, withinM)?.let { select(it.name) }
            Placing.New -> add(GeoPoint(latitude, longitude, usualHeightM()))
            is Placing.Move -> store.wall.selected?.let { point ->
                edit { it.move(point.name, GeoPoint(latitude, longitude, point.heightM)) }
            }
        }
        place(null)
    }

    /** The map does not tell a height, and most walls are level. */
    private fun usualHeightM(): Double = store.wall.points.lastOrNull()?.heightM
        ?: drone.position?.heightM?.takeIf { drone.isFlying && it > LOW_M }
        ?: USUAL_M

    //endregion

    //region Wind

    /** Also while a macro flies: the nose follows. */
    private fun setWind(fromDeg: Double) {
        store.update { it.withWindFrom(fromDeg) }
        store.wall.windFromDeg?.let { flying?.windFromDeg = it }
    }

    override fun windFromNose() {
        val headingDeg = drone.headingDeg ?: return say(R.string.nose_unknown)
        setWind(headingDeg.roundToInt().toDouble())
    }

    override fun turnWind(byDeg: Double) {
        store.wall.withWindTurned(byDeg, drone.headingDeg).windFromDeg?.let(::setWind)
    }

    //endregion

    //region Macros

    override fun situation(drone: DroneState) =
        Situation(drone, wall = store.wall, wallValues = preferences.valuesOf(FlyWall))

    override fun onMacroStart(macro: Macro, drone: DroneState) {
        // The last one may have ended a moment ago.
        keepPlace()
        flying = macro as? WallFlight
        place(null)
    }

    override fun onMacroStatus(status: MacroStatus, drone: DroneState) {
        keepPlace()
        if (status is MacroStatus.Ended) flying = null
    }

    /** To continue from there, even if the app closes now. */
    private fun keepPlace() {
        val flying = flying ?: return
        val place = flying.place
        if (flying.isOver) store.update { it.copy(place = null) } else if (place != null) store.update { it.copy(place = place) }
    }

    //endregion

    override fun refresh() {
        onMap.refresh()
        panel.showNose(drone.headingDeg)
        if (placing != null && !screen.mapButtons.isVisible) place(null)
        if (toldToContinue) return
        toldToContinue = true
        store.wall.place?.let { say(R.string.wall_to_continue, it.pass, it.next, ContinueWall.name) }
    }

    override fun stop() {
        keepPlace()
        drone.stop()
    }

    private companion object {
        /** Lower than this the drone has just taken off, and that is no height for a wall. */
        const val LOW_M = 3.0
        const val USUAL_M = 15.0
    }
}
