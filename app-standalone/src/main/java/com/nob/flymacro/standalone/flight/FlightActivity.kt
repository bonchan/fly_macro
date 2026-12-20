package com.nob.flymacro.standalone.flight

import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nob.flymacro.core.inspection.Inspections
import com.nob.flymacro.core.inspection.Shot
import com.nob.flymacro.core.lines.LineMap
import com.nob.flymacro.core.lines.PowerLine
import com.nob.flymacro.standalone.BuildConfig
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.controller.SideButton
import com.nob.flymacro.standalone.controller.ThumbButton
import com.nob.flymacro.standalone.demo.DemoDrone
import com.nob.flymacro.standalone.demo.DemoMode
import com.nob.flymacro.standalone.demo.DemoVideoView
import com.nob.flymacro.standalone.dji.DjiConnection
import com.nob.flymacro.standalone.dji.djiType
import com.nob.flymacro.standalone.dji.toCamera
import com.nob.flymacro.standalone.lines.InspectionStore
import com.nob.flymacro.standalone.lines.LineStore
import com.nob.flymacro.standalone.lines.LinesActivity
import dji.sdk.keyvalue.value.common.CameraLensType
import dji.sdk.keyvalue.value.common.ComponentIndexType
import dji.v5.common.utils.GeoidManager
import dji.v5.manager.datacenter.MediaDataCenter
import dji.v5.manager.interfaces.ICameraStreamManager
import dji.v5.network.DJINetworkManager
import dji.v5.network.IDJINetworkStatusListener
import dji.v5.ux.accessory.RTKStartServiceHelper
import dji.v5.ux.cameracore.widget.autoexposurelock.AutoExposureLockWidget
import dji.v5.ux.cameracore.widget.cameracontrols.CameraControlsWidget
import dji.v5.ux.cameracore.widget.focusexposureswitch.FocusExposureSwitchWidget
import dji.v5.ux.cameracore.widget.focusmode.FocusModeWidget
import dji.v5.ux.cameracore.widget.fpvinteraction.FPVInteractionWidget
import dji.v5.ux.core.base.DJISDKModel
import dji.v5.ux.core.base.ICameraIndex
import dji.v5.ux.core.communication.DefaultGlobalPreferences
import dji.v5.ux.core.communication.GlobalPreferenceKeys
import dji.v5.ux.core.communication.GlobalPreferencesManager
import dji.v5.ux.core.communication.ObservableInMemoryKeyedStore
import dji.v5.ux.core.communication.UXKeys
import dji.v5.ux.core.extension.toggleVisibility
import dji.v5.ux.core.panel.systemstatus.SystemStatusListPanelWidget
import dji.v5.ux.core.panel.topbar.TopBarPanelWidget
import dji.v5.ux.core.util.CameraUtil
import dji.v5.ux.core.util.UxSharedPreferencesUtil
import dji.v5.ux.core.util.ViewUtil
import dji.v5.ux.core.widget.fpv.FPVStreamSourceListener
import dji.v5.ux.core.widget.fpv.FPVWidget
import dji.v5.ux.core.widget.hsi.HorizontalSituationIndicatorWidget
import dji.v5.ux.core.widget.hsi.PrimaryFlightDisplayWidget
import dji.v5.ux.gimbal.GimbalFineTuneWidget
import dji.v5.ux.map.MapWidget
import dji.v5.ux.training.simulatorcontrol.SimulatorControlWidget
import dji.v5.ux.visualcamera.CameraNDVIPanelWidget
import dji.v5.ux.visualcamera.CameraVisiblePanelWidget
import dji.v5.ux.visualcamera.zoom.FocalZoomWidget
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The flight screen: video, map and DJI's widgets. Based on DefaultLayoutActivity in DJI's sample, with our own
 * camera buttons, a map that swaps places with the video, the controller's side buttons, macros and demo mode.
 */
class FlightActivity : AppCompatActivity() {

    /** The simulated drone this screen was opened with, or null for the real one. It never changes: see [onCreate]. */
    private var demo: DemoDrone? = null

    private val drawer by lazy { findViewById<DrawerLayout>(R.id.flight_root) }
    private val topBar by lazy { findViewById<TopBarPanelWidget>(R.id.panel_top_bar) }
    private val mainVideo by lazy { findViewById<FPVWidget>(R.id.widget_primary_fpv) }
    private val smallVideo by lazy { findViewById<FPVWidget>(R.id.widget_secondary_fpv) }
    private val touchFocus by lazy { findViewById<FPVInteractionWidget>(R.id.widget_fpv_interaction) }
    private val zoomFrame by lazy { findViewById<ZoomFrame>(R.id.zoom_frame) }
    private val mapHolder by lazy { findViewById<MapHolder>(R.id.map_holder) }
    private val map by lazy { findViewById<MapWidget>(R.id.widget_map) }
    private val centreMap by lazy { findViewById<View>(R.id.centre_map) }
    private val goToLine by lazy { findViewById<View>(R.id.go_to_line) }
    private val inspectionText by lazy { findViewById<TextView>(R.id.inspection_text) }
    private val viewButtons by lazy { findViewById<LinearLayout>(R.id.view_buttons) }
    private val situation by lazy { findViewById<HorizontalSituationIndicatorWidget>(R.id.widget_horizontal_situation_indicator) }
    private val fpvDisplay by lazy { findViewById<PrimaryFlightDisplayWidget>(R.id.widget_fpv_flight_display_widget) }
    private val gimbalTuning by lazy { findViewById<GimbalFineTuneWidget>(R.id.setting_menu_gimbal_fine_tune) }
    private val colourBands by lazy { findViewById<CameraNDVIPanelWidget>(R.id.panel_ndvi_camera) }
    private val warnings by lazy { findViewById<SystemStatusListPanelWidget>(R.id.widget_panel_system_status_list) }
    private val simulator by lazy { findViewById<SimulatorControlWidget>(R.id.widget_simulator_control) }

    /** Widgets that control the camera in the main video. */
    private val cameraWidgets by lazy {
        listOf<View>(
            findViewById<CameraVisiblePanelWidget>(R.id.panel_visual_camera),
            findViewById<AutoExposureLockWidget>(R.id.widget_auto_exposure_lock),
            findViewById<FocusModeWidget>(R.id.widget_focus_mode),
            findViewById<FocusExposureSwitchWidget>(R.id.widget_focus_exposure_switch),
            findViewById<CameraControlsWidget>(R.id.widget_camera_controls),
            findViewById<FocalZoomWidget>(R.id.widget_focal_zoom),
        )
    }

    private val cameras by lazy { CameraSwitcher(mainVideo, smallVideo, ::refresh) }
    private val linesOnMap by lazy { LinesOnMap(map, ::select) }
    private val macros by lazy { MacroPanel(this, demo, hasSideButtons) }
    private val zoom by lazy { CameraZoom(::showZoom, onFailure = { macros.show(getString(R.string.zoom_failed)) }) }
    private val pitchButtons by lazy {
        PitchButtons(findViewById(R.id.pitch_buttons), onFailure = { macros.show(getString(R.string.pitch_failed)) })
    }
    private lateinit var photos: PhotoWatcher
    private var thumbButton: ThumbButton? = null
    private var lens = CameraLensType.UNKNOWN
    private var mapIsLarge = false
    private var mapFollowsDrone = true
    private var resumed = CompositeDisposable()

    private val hasSideButtons = SideButton.existOn(Build.MODEL)

    private val cameraListener = object : ICameraStreamManager.AvailableCameraUpdatedListener {
        override fun onAvailableCameraUpdated(available: List<ComponentIndexType>) {
            runOnUiThread { if (!isDestroyed) cameras.onCamerasAvailable(available.mapNotNull { it.toCamera() }) }
        }

        /** Not used, but the app crashes without it: the SDK on the controller has no default for this method. */
        override fun onCameraStreamEnableUpdate(enabled: Map<ComponentIndexType, Boolean>) = Unit
    }

    private val networkListener = IDJINetworkStatusListener { available ->
        if (available) RTKStartServiceHelper.startRtkService(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // DJI's widgets ask DJISDKModel for everything, so this decides whether they show the real drone or the demo.
        // It only changes here, before any widget exists: a tap meant for the demo can never reach a real drone.
        demo = DemoMode.drone.value
        DJISDKModel.setSource(demo)

        // DJI's settings panel cannot be rebuilt from saved state, so always start it clean. See onRestoreInstanceState.
        super.onCreate(null)
        prepareUiKit()
        setContentView(R.layout.activity_flight)
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        hideSystemBars()

        findViewById<View>(R.id.demo_banner).isVisible = demo != null
        mapIsLarge = savedInstanceState?.getBoolean(MAP_IS_LARGE) ?: false
        setUpVideo()
        setUpMap()
        setUpPanels()
        photos = PhotoWatcher(::onPhoto)
        placeMapAndVideo()
        refresh()

        onBackPressedDispatcher.addCallback(this) {
            when {
                drawer.isDrawerOpen(GravityCompat.END) -> drawer.closeDrawers()
                warnings.isVisible -> warnings.isVisible = false
                simulator.isVisible -> simulator.isVisible = false
                else -> finish()
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { DemoMode.drone.collect { if (it !== demo) leaveDemo() } }
                launch { LineStore.changes.collect(::showLines) }
                launch { InspectionStore.changes.collect(::showInspection) }
                while (true) {
                    macros.refresh()
                    linesOnMap.refresh()
                    zoom.refresh()
                    showZoom()
                    delay(MACRO_REFRESH_MS)
                }
            }
        }
    }

    /** A real drone connected, so start this screen again with the real one. */
    private fun leaveDemo() {
        Toast.makeText(this, R.string.demo_ended, Toast.LENGTH_LONG).show()
        recreate()
    }

    private fun prepareUiKit() {
        UxSharedPreferencesUtil.initialize(applicationContext)
        GlobalPreferencesManager.initialize(DefaultGlobalPreferences(applicationContext))
        GeoidManager.getInstance().init(applicationContext)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, drawer).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun setUpVideo() {
        // Keeps the small video in front of the large one.
        smallVideo.setSurfaceViewZOrderMediaOverlay(true)
        smallVideo.setOnClickListener { cameras.swap() }
        mainVideo.setOnFPVStreamSourceListener(object : FPVStreamSourceListener {
            override fun onStreamSourceUpdated(devicePosition: ComponentIndexType, lensType: CameraLensType) {
                runOnUiThread {
                    if (isDestroyed || lens == lensType) return@runOnUiThread
                    lens = lensType
                    refresh()
                }
            }
        })

        val demo = demo
        if (demo == null) {
            MediaDataCenter.getInstance().cameraStreamManager.addAvailableCameraUpdatedListener(cameraListener)
        } else {
            for (video in listOf(mainVideo, smallVideo)) {
                // Right above the empty video, and below everything else.
                val scene = DemoVideoView(this, demo) { video.widgetModel.getCameraIndex() }
                video.addView(scene, 1, ConstraintLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            }
            cameras.onCamerasAvailable(DemoDrone.CAMERAS)
        }
        DJINetworkManager.getInstance().addNetworkStatusListener(networkListener)
    }

    private fun setUpMap() {
        map.initMapLibreMap(applicationContext) { it.uiSettings?.setZoomControlsEnabled(false) }
        map.onCreate(null)
        mapHolder.onDrag = { if (mapIsLarge && mapFollowsDrone) followDrone(false) }
        centreMap.setOnClickListener { followDrone(true) }
        goToLine.setOnClickListener {
            followDrone(false)
            linesOnMap.goToLines()
        }
        for (id in listOf(R.id.open_lines, R.id.inspection_text)) findViewById<View>(id).setOnClickListener { openLines() }
        findViewById<View>(R.id.swap_map).setOnClickListener { swapMap() }
    }

    private fun setUpPanels() {
        topBar.settingWidget?.setOnClickListener { drawer.openDrawer(GravityCompat.END) }
        topBar.systemStatusWidget?.setOnClickListener { warnings.toggleVisibility() }
        topBar.simulatorIndicatorWidget?.setOnClickListener {
            simulator.toggleVisibility()
            if (simulator.isVisible && !DjiConnection.status.value.droneConnected) {
                Toast.makeText(this, R.string.simulator_needs_drone, Toast.LENGTH_LONG).show()
            }
        }
        findViewById<EditText>(R.id.edit_text_simulator_lat).setText(BuildConfig.START_LATITUDE.toString())
        findViewById<EditText>(R.id.edit_text_simulator_lng).apply {
            setText(BuildConfig.START_LONGITUDE.toString())
            // Without this the keyboard offers "next", which has nowhere to go and leaves it open.
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        findViewById<View>(R.id.fpv_gimbal_ok_btn).setOnClickListener { showGimbalTuning(false) }
    }

    private fun showGimbalTuning(show: Boolean) {
        gimbalTuning.isVisible = show
        situation.isVisible = !show
    }

    //region Map and video

    private fun swapMap() {
        mapIsLarge = !mapIsLarge
        placeMapAndVideo()
        refresh()
    }

    private fun placeMapAndVideo() {
        val margin = resources.getDimensionPixelSize(R.dimen.flight_margin)
        val small = FrameLayout.LayoutParams(
            resources.getDimensionPixelSize(R.dimen.small_window_width),
            resources.getDimensionPixelSize(R.dimen.small_window_height),
            Gravity.BOTTOM or Gravity.END,
        ).apply { setMargins(margin, margin, margin, margin) }
        val large = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)

        mapHolder.layoutParams = if (mapIsLarge) large else small
        mainVideo.layoutParams = if (mapIsLarge) small else large
        (if (mapIsLarge) mainVideo else mapHolder).bringToFront()
        smallVideo.bringToFront()
        findViewById<View>(R.id.map_buttons).isVisible = mapIsLarge
        followDrone(true)
    }

    private fun followDrone(follow: Boolean) {
        mapFollowsDrone = follow
        map.setMapCenterLock(if (follow) MapWidget.MapCenterLock.AIRCRAFT else MapWidget.MapCenterLock.NONE)
        centreMap.isVisible = !follow
    }

    private fun showLines(lines: LineMap) {
        linesOnMap.show(lines)
        goToLine.isVisible = lines.lines.isNotEmpty()
    }

    private fun openLines() {
        if (macros.isRunning) return macros.show(getString(R.string.stop_macro_first))
        startActivity(Intent(this, LinesActivity::class.java))
    }

    private fun showInspection(inspections: Inspections) {
        val inspection = inspections.current
        linesOnMap.show(inspection)
        val waiting = inspections.waiting.count { it.isDemo == (demo != null) }
        inspectionText.isVisible = inspection != null || waiting > 0
        if (inspection == null) {
            inspectionText.text = resources.getQuantityString(R.plurals.photos_waiting, waiting, waiting)
            return
        }
        val count = resources.getQuantityString(R.plurals.photos, inspection.photos.size, inspection.photos.size)
        inspectionText.text = when {
            inspection.isDemo == (demo != null) -> getString(R.string.inspection_now, inspection.name, inspection.percent, count)
            demo != null -> getString(R.string.inspection_is_real, inspection.name)
            else -> getString(R.string.inspection_is_demo, inspection.name)
        }
    }

    private fun onPhoto(photo: Shot?) {
        if (photo == null) {
            macros.show(getString(R.string.photo_without_position))
            return
        }
        macros.onPhoto(photo.position)
        LineStore.update { it.withPhotoAt(photo.position.latitude, photo.position.longitude) }
        InspectionStore.addPhoto(photo, LineStore.map.selected?.id, isDemo = demo != null) { problem ->
            if (!isDestroyed) macros.show(getString(problem))
        }
    }

    /** The pilot tapped a line on the map. Not during a macro, which goes on along the line it started with. */
    private fun select(line: PowerLine) {
        if (macros.isRunning) return macros.show(getString(R.string.stop_macro_first))
        LineStore.update { it.toggle(line) }
        val selected = LineStore.map.selected
        macros.show(if (selected == null) getString(R.string.nothing_selected) else getString(R.string.selected, selected.name))
    }

    //endregion

    /** Shows what fits the camera in the main video. */
    private fun refresh() {
        val camera = cameras.sources.main
        val showsPayload = camera != null && !camera.isForFlying

        smallVideo.isVisible = cameras.sources.small != null
        cameraWidgets.forEach { it.isVisible = showsPayload && !mapIsLarge }
        colourBands.isVisible = showsPayload && !mapIsLarge && CameraUtil.isSupportForNDVI(lens)
        fpvDisplay.isVisible = camera != null && !showsPayload && !mapIsLarge
        // DJI's name is misleading: "true" shows speed and height here. The FPV display has its own.
        situation.setSimpleModeEnable(!fpvDisplay.isVisible)
        touchFocus.isInteractionEnabled = showsPayload && !mapIsLarge

        if (camera != null && showsPayload) {
            (cameraWidgets + colourBands + touchFocus + situation).forEach {
                (it as? ICameraIndex)?.updateIfNeeded(camera.djiType, lens)
            }
        }
        val payload = listOfNotNull(camera, cameras.sources.small).find { !it.isForFlying }
        macros.onVideoChanged(payload, inMainVideo = showsPayload && !mapIsLarge)
        pitchButtons.camera = payload
        val canZoom = showsPayload && !mapIsLarge && Lens.ZOOM in cameras.lenses && cameras.lens in listOf(Lens.WIDE, Lens.ZOOM)
        zoom.use(camera.takeIf { canZoom })
        showZoom()
        refreshViewButtons()
    }

    /** With the zoom lens there is DJI's zoom bar instead, as in DJI Pilot. */
    private fun showZoom() {
        val ratio = zoom.ratio
        zoomFrame.isVisible = ratio != null && cameras.lens == Lens.WIDE
        if (ratio != null && zoomFrame.isVisible) zoomFrame.show(ratio, zoom.isMoving, videoShape())
    }

    /** Width divided by height of the main video, which depends on the camera and its mode. Null if not known. */
    private fun videoShape(): Double? {
        val camera = cameras.sources.main
        if (demo != null || camera == null) return null
        val frame = MediaDataCenter.getInstance().cameraStreamManager.getAircraftStreamFrameInfo(camera.djiType) ?: return null
        return if (frame.width > 0 && frame.height > 0) frame.width.toDouble() / frame.height else null
    }

    /** Widgets restart when their camera is set, so only do it for a new one. */
    private fun ICameraIndex.updateIfNeeded(camera: ComponentIndexType, lens: CameraLensType) {
        val wanted = camera to lens
        val view = this as View
        if (view.getTag(R.id.shown_camera) == wanted) return
        view.setTag(R.id.shown_camera, wanted)
        updateCameraSource(camera, lens)
    }

    //region Buttons

    /** A button on the left of the screen. [side] is the controller's own button that does the same. */
    private class ViewAction(val name: String, val side: SideButton?, val run: () -> Unit)

    /** The other cameras on L1 and L2, the map on L3. Any more cameras only get a button on screen. */
    private fun viewActions(): List<ViewAction> {
        val views = cameras.choices.mapIndexed { i, view ->
            ViewAction(nameOf(view), listOf(SideButton.L1, SideButton.L2).getOrNull(i)) { showView(view) }
        }
        val map = getString(if (mapIsLarge) R.string.view_video else R.string.view_map)
        return views.take(2) + ViewAction(map, SideButton.L3, ::swapMap) + views.drop(2)
    }

    private fun showView(view: CameraView) {
        if (mapIsLarge) swapMap()
        cameras.show(view)
    }

    private fun refreshViewButtons() {
        val actions = viewActions()
        while (viewButtons.childCount < actions.size) layoutInflater.inflate(R.layout.button_view, viewButtons)
        for (i in 0 until viewButtons.childCount) {
            val button = viewButtons.getChildAt(i) as Button
            val action = actions.getOrNull(i)
            button.isVisible = action != null
            if (action == null) continue
            button.text = if (hasSideButtons && action.side != null) {
                getString(R.string.side_button, action.side.name, action.name)
            } else {
                action.name
            }
            button.setOnClickListener { action.run() }
        }
    }

    /** The L buttons change the view and the R buttons belong to [MacroPanel]. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val side = SideButton.of(event.keyCode) ?: return super.dispatchKeyEvent(event)
        if (event.action != KeyEvent.ACTION_DOWN) return true
        when {
            event.repeatCount > 0 -> Unit
            side in SideButton.FOR_MACROS -> macros.press(side)
            else -> viewActions().find { it.side == side }?.run?.invoke()
        }
        return true
    }

    /** Closes the keyboard on a tap outside the text field: DJI's panels leave it open. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP && (currentFocus as? EditText)?.isUnder(event) != true) {
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(drawer.windowToken, 0)
        }
        return handled
    }

    private fun View.isUnder(event: MotionEvent): Boolean {
        val area = Rect()
        return getGlobalVisibleRect(area) && area.contains(event.x.toInt(), event.y.toInt())
    }

    private fun nameOf(view: CameraView): String = getString(
        when (view.lens) {
            Lens.WIDE -> R.string.lens_wide
            Lens.ZOOM -> R.string.lens_zoom
            Lens.THERMAL -> R.string.lens_thermal
            Lens.NDVI -> R.string.lens_ndvi
            Lens.VISIBLE -> R.string.lens_visible
            Lens.POINT_CLOUD -> R.string.lens_point_cloud
            null -> when (view.camera) {
                Camera.MAIN -> R.string.camera_main
                Camera.RIGHT -> R.string.camera_right
                Camera.TOP -> R.string.camera_top
                else -> R.string.camera_other
            }
        },
    )

    //endregion

    //region Lifecycle

    override fun onResume() {
        super.onResume()
        map.onResume()
        ViewUtil.setKeepScreen(this, true)
        thumbButton = ThumbButton(zoom::hold)
        resumed = CompositeDisposable(
            warnings.closeButtonPressed().observeOn(AndroidSchedulers.mainThread())
                .subscribe { if (it) warnings.isVisible = false },
            ObservableInMemoryKeyedStore.getInstance()
                .addObserver(UXKeys.create(GlobalPreferenceKeys.GIMBAL_ADJUST_CLICKED))
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe {
                    drawer.closeDrawers()
                    showGimbalTuning(true)
                },
        )
    }

    override fun onPause() {
        resumed.dispose()
        thumbButton?.stop()
        zoom.hold(null)
        map.onPause()
        ViewUtil.setKeepScreen(this, false)
        super.onPause()
    }

    /** The pilot cannot see or stop a macro from another screen. */
    override fun onStop() {
        demo?.stopMacro("you left the flight screen")
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(MAP_IS_LARGE, mapIsLarge)
    }

    /** Left empty on purpose: restoring the views would look for the settings panel's old pages and crash. */
    override fun onRestoreInstanceState(savedInstanceState: Bundle) = Unit

    override fun onDestroy() {
        MediaDataCenter.getInstance().cameraStreamManager.removeAvailableCameraUpdatedListener(cameraListener)
        DJINetworkManager.getInstance().removeNetworkStatusListener(networkListener)
        cameras.stop()
        macros.stop()
        zoom.stop()
        pitchButtons.stop()
        photos.stop()
        map.onDestroy()
        super.onDestroy()
    }

    //endregion

    private companion object {
        const val MAP_IS_LARGE = "mapIsLarge"
        const val MACRO_REFRESH_MS = 200L
        const val MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT
    }
}
