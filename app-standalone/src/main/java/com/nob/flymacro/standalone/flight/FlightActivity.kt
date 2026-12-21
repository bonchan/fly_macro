package com.nob.flymacro.standalone.flight

import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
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
import androidx.core.view.updateLayoutParams
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nob.flymacro.core.macro.MacroCatalog
import com.nob.flymacro.standalone.BuildConfig
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.controller.SideButton
import com.nob.flymacro.standalone.controller.ThumbButton
import com.nob.flymacro.standalone.demo.DemoDrone
import com.nob.flymacro.standalone.demo.DemoMode
import com.nob.flymacro.standalone.demo.DemoVideoView
import com.nob.flymacro.standalone.demo.SceneCameras
import com.nob.flymacro.standalone.dji.DjiConnection
import com.nob.flymacro.standalone.dji.SimulatorFlight
import com.nob.flymacro.standalone.dji.djiType
import com.nob.flymacro.standalone.dji.toCamera
import com.nob.flymacro.standalone.types.FlightInUse
import com.nob.flymacro.standalone.types.FlightPart
import com.nob.flymacro.standalone.types.FlightScreen
import com.nob.flymacro.standalone.types.flightType
import com.nob.flymacro.standalone.types.setup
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
 *
 * It is the same for every type of flight. What each one adds is in its [FlightPart]. Those with two cameras have both
 * videos side by side: then the main video is the left one and the small video the right one, while the map is small.
 */
class FlightActivity : AppCompatActivity() {

    /** The simulated drone this screen was opened with, or null for the real one. It never changes: see [onCreate]. */
    private var demo: DemoDrone? = null

    /** Flies macros on a real drone, only while DJI's simulator runs on it. Null in demo mode. */
    private var simulatorFlight: SimulatorFlight? = null
    private val macroDrone: MacroDrone? get() = demo ?: simulatorFlight

    /** Hide the real video while DJI's simulator runs. */
    private val simulatedVideos = mutableListOf<View>()

    private val drawer by lazy { findViewById<DrawerLayout>(R.id.flight_root) }
    private val stage by lazy { findViewById<View>(R.id.stage) }
    private val topBar by lazy { findViewById<TopBarPanelWidget>(R.id.panel_top_bar) }
    private val mainVideo by lazy { findViewById<FPVWidget>(R.id.widget_primary_fpv) }
    private val smallVideo by lazy { findViewById<FPVWidget>(R.id.widget_secondary_fpv) }
    private val touchFocus by lazy { findViewById<FPVInteractionWidget>(R.id.widget_fpv_interaction) }
    private val zoomFrame by lazy { findViewById<ZoomFrame>(R.id.zoom_frame) }
    private val mapHolder by lazy { findViewById<MapHolder>(R.id.map_holder) }
    private val map by lazy { findViewById<MapWidget>(R.id.widget_map) }
    private val centreMap by lazy { findViewById<View>(R.id.centre_map) }
    private val viewButtons by lazy { findViewById<LinearLayout>(R.id.view_buttons) }
    private val moreViewButtons by lazy { findViewById<LinearLayout>(R.id.more_view_buttons) }
    private val situation by lazy { findViewById<HorizontalSituationIndicatorWidget>(R.id.widget_horizontal_situation_indicator) }
    private val fpvDisplay by lazy { findViewById<PrimaryFlightDisplayWidget>(R.id.widget_fpv_flight_display_widget) }
    private val gimbalTuning by lazy { findViewById<GimbalFineTuneWidget>(R.id.setting_menu_gimbal_fine_tune) }
    private val colourBands by lazy { findViewById<CameraNDVIPanelWidget>(R.id.panel_ndvi_camera) }
    private val warnings by lazy { findViewById<SystemStatusListPanelWidget>(R.id.widget_panel_system_status_list) }
    private val simulator by lazy { findViewById<SimulatorControlWidget>(R.id.widget_simulator_control) }

    private val cameraControls by lazy { findViewById<CameraControlsWidget>(R.id.widget_camera_controls) }

    /** DJI's widgets for one camera. */
    private val cameraWidgets by lazy {
        listOf<View>(
            findViewById<CameraVisiblePanelWidget>(R.id.panel_visual_camera),
            findViewById<AutoExposureLockWidget>(R.id.widget_auto_exposure_lock),
            findViewById<FocusModeWidget>(R.id.widget_focus_mode),
            findViewById<FocusExposureSwitchWidget>(R.id.widget_focus_exposure_switch),
            cameraControls,
            findViewById<FocalZoomWidget>(R.id.widget_focal_zoom),
        )
    }

    /** The left and the right camera, or null with one large video. */
    private val sideBySide by lazy { flightType.setup.sideBySide }
    private val cameras by lazy { CameraSwitcher(mainVideo, smallVideo, sideBySide, ::refresh) }
    private val flightInUse by lazy { FlightInUse.of(this) }
    private val part: FlightPart by lazy { flightType.setup.addTo(lent) }
    private val macros by lazy { MacroPanel(this, flightType, part, macroDrone) }
    private val zoom by lazy { CameraZoom(::showZoom, onFailure = { macros.show(getString(R.string.zoom_failed)) }) }
    private val pitchButtons by lazy {
        PitchButtons(
            findViewById(R.id.pitch_buttons),
            above = moreViewButtons,
            onFailure = { macros.show(getString(R.string.pitch_failed)) },
        )
    }

    /** Room on the right for the R buttons, if the type of flight has macros. The small window goes beside them. */
    private val macroButtonsWidth by lazy {
        if (MacroCatalog.of(flightType).isEmpty()) {
            0
        } else {
            resources.getDimensionPixelSize(R.dimen.side_button_width) +
                resources.getDimensionPixelSize(R.dimen.side_buttons_edge)
        }
    }
    private lateinit var photos: PhotoWatcher
    private var thumbButton: ThumbButton? = null
    private val shownLenses = HashMap<FPVWidget, CameraLensType>()
    private var mapIsLarge = false
    private var mapFollowsDrone = true
    private var resumed = CompositeDisposable()

    /** What the type of flight can use of this screen. */
    private val lent = object : FlightScreen {
        override val activity get() = this@FlightActivity
        override val demo get() = this@FlightActivity.demo
        override val macroDrone get() = this@FlightActivity.macroDrone
        override val isInSimulator get() = simulatorFlight?.isSimulatorOn == true
        override val map get() = this@FlightActivity.map
        override val mapButtons: ViewGroup get() = findViewById(R.id.map_buttons)
        override val panel: ViewGroup get() = findViewById(R.id.type_panel)
        override val isMacroRunning get() = macros.isRunning
        override fun show(message: String) = macros.show(message)
        override fun stopFollowingDrone() = followDrone(false)
        override val isMapLarge get() = mapIsLarge
        override fun videoOf(camera: Camera) = if (camera == sideBySide?.small) smallVideo else mainVideo
        override fun control(camera: Camera) = cameras.control(camera)
    }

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
        DemoMode.prepare(flightType)
        demo = DemoMode.drone.value
        DJISDKModel.setSource(demo)
        if (demo == null) {
            simulatorFlight = SimulatorFlight(DjiConnection.status.value.limits, flightType.setup::simulatorScene)
                .also { it.start() }
        }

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
        photos = PhotoWatcher(part::onPhoto)
        placeMapAndVideo()
        refresh()

        onBackPressedDispatcher.addCallback(this) {
            when {
                drawer.isDrawerOpen(GravityCompat.END) -> drawer.closeDrawers()
                warnings.isVisible -> warnings.isVisible = false
                simulator.isVisible -> simulator.isVisible = false
                else -> leave()
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { DemoMode.drone.collect { if (it !== demo) leaveDemo() } }
                launch {
                    delay(FlightInUse.WORKS_AFTER_MS)
                    if (!isFinishing) flightInUse.remember(flightType)
                }
                while (true) {
                    val inSimulator = simulatorFlight?.world != null
                    for (scene in simulatedVideos) scene.isVisible = inSimulator
                    macros.refresh()
                    part.refresh()
                    zoom.refresh()
                    showZoom()
                    delay(MACRO_REFRESH_MS)
                }
            }
        }
    }

    /** The pilot chose to, so the app does not come back here by itself. */
    private fun leave() {
        flightInUse.forget()
        finish()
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
        smallVideo.setOnClickListener { if (sideBySide == null) cameras.swap() else swapMap() }
        listenToLens(mainVideo)
        if (sideBySide != null) listenToLens(smallVideo)

        val demo = demo
        for (video in listOf(mainVideo, smallVideo)) {
            // Right above the video, and below everything else. With a real drone, only while DJI's simulator runs.
            val world: () -> SceneCameras? = if (demo != null) ({ demo }) else ({ simulatorFlight?.world })
            val scene = DemoVideoView(this, world) { video.widgetModel.getCameraIndex() }
            scene.isVisible = demo != null
            video.addView(scene, 1, ConstraintLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            if (demo == null) simulatedVideos += scene
        }
        if (demo == null) {
            MediaDataCenter.getInstance().cameraStreamManager.addAvailableCameraUpdatedListener(cameraListener)
        } else {
            cameras.onCamerasAvailable(demo.cameras)
        }
        DJINetworkManager.getInstance().addNetworkStatusListener(networkListener)
    }

    private fun listenToLens(video: FPVWidget) = video.setOnFPVStreamSourceListener(object : FPVStreamSourceListener {
        override fun onStreamSourceUpdated(devicePosition: ComponentIndexType, lensType: CameraLensType) {
            runOnUiThread {
                if (isDestroyed || shownLenses[video] == lensType) return@runOnUiThread
                shownLenses[video] = lensType
                refresh()
            }
        }
    })

    private fun setUpMap() {
        map.initMapLibreMap(applicationContext) { it.uiSettings?.setZoomControlsEnabled(false) }
        map.onCreate(null)
        mapHolder.onDrag = { if (mapIsLarge && mapFollowsDrone) followDrone(false) }
        centreMap.setOnClickListener { followDrone(true) }
        findViewById<View>(R.id.swap_map).apply {
            setOnClickListener { swapMap() }
            updateLayoutParams<ConstraintLayout.LayoutParams> {
                marginEnd = resources.getDimensionPixelSize(R.dimen.flight_margin) + macroButtonsWidth
            }
        }
        if (sideBySide != null) {
            val placeAgainOnResize = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) stage.post(::placeSideBySide)
            }
            stage.addOnLayoutChangeListener(placeAgainOnResize)
            findViewById<View>(R.id.type_panel).addOnLayoutChangeListener(placeAgainOnResize)
        }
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
        part.refresh()
    }

    private fun placeMapAndVideo() {
        val margin = resources.getDimensionPixelSize(R.dimen.flight_margin)
        val small = FrameLayout.LayoutParams(
            resources.getDimensionPixelSize(R.dimen.small_window_width),
            resources.getDimensionPixelSize(R.dimen.small_window_height),
            Gravity.BOTTOM or Gravity.END,
        ).apply { setMargins(margin, margin, margin + macroButtonsWidth, margin) }
        val large = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)

        mapHolder.layoutParams = if (mapIsLarge) large else small
        mainVideo.layoutParams = if (mapIsLarge) small else large
        (if (mapIsLarge) mainVideo else mapHolder).bringToFront()
        smallVideo.bringToFront()
        if (sideBySide != null) placeSideBySide()
        findViewById<View>(R.id.map_buttons).isVisible = mapIsLarge
        followDrone(true)
    }

    /**
     * Two videos as large as they fit, with the panel of the type of flight below them and the camera buttons below that.
     * With the large map, the right one and the panel go where the other types of flight have them.
     */
    private fun placeSideBySide() {
        val gap = resources.getDimensionPixelSize(R.dimen.side_by_side_gap)
        val margin = resources.getDimensionPixelSize(R.dimen.flight_margin)
        val top = resources.getDimensionPixelSize(R.dimen.type_panel_top)
        val panel = findViewById<View>(R.id.type_panel)
        var width = (stage.width - 2 * margin - gap) / 2
        var height = (width / VIDEO_SHAPE).toInt()
        // Nothing has a size until the screen is measured, and then this runs again.
        if (width <= 0) return
        // Lower if they would cover the camera buttons. Before those are measured, room is not positive.
        val buttonsTop = (if (moreViewButtons.height > 0) moreViewButtons.top else viewButtons.top) - stage.top
        val room = buttonsTop - top - gap - panel.height - gap
        if (room in 1 until height) {
            height = room
            width = (height * VIDEO_SHAPE).toInt()
        }

        if (mapIsLarge) {
            smallVideo.layoutParams = FrameLayout.LayoutParams(
                resources.getDimensionPixelSize(R.dimen.small_window_width),
                resources.getDimensionPixelSize(R.dimen.small_window_height),
            ).apply { setMargins(margin, margin, margin, margin) }
        } else {
            listOf(mainVideo, smallVideo).forEachIndexed { i, video ->
                video.layoutParams = FrameLayout.LayoutParams(width, height)
                    .apply { setMargins(margin + i * (width + gap), top, 0, 0) }
            }
        }
        panel.updateLayoutParams<ConstraintLayout.LayoutParams> {
            marginStart = if (mapIsLarge) resources.getDimensionPixelSize(R.dimen.type_panel_start) else margin
            topMargin = if (mapIsLarge) top else top + height + gap
        }
    }

    private fun followDrone(follow: Boolean) {
        mapFollowsDrone = follow
        map.setMapCenterLock(if (follow) MapWidget.MapCenterLock.AIRCRAFT else MapWidget.MapCenterLock.NONE)
        centreMap.isVisible = !follow
    }

    //endregion

    /** The video of the camera that the buttons control. */
    private val controlledVideo: FPVWidget
        get() = if (sideBySide != null && cameras.controlled == sideBySide?.small) smallVideo else mainVideo

    /** Shows what fits the camera that the buttons control. */
    private fun refresh() {
        val camera = cameras.controlled
        val lens = shownLenses[controlledVideo] ?: CameraLensType.UNKNOWN
        val showsPayload = camera != null && !camera.isForFlying

        smallVideo.isVisible = cameras.sources.small != null || sideBySide != null
        // DJI's photo and video button is for one camera, and two side by side record together.
        cameraWidgets.forEach { it.isVisible = showsPayload && !mapIsLarge && (sideBySide == null || it !== cameraControls) }
        colourBands.isVisible = showsPayload && !mapIsLarge && CameraUtil.isSupportForNDVI(lens)
        fpvDisplay.isVisible = camera != null && !showsPayload && !mapIsLarge
        // DJI's name is misleading: "true" shows speed and height here. The FPV display has its own.
        situation.setSimpleModeEnable(!fpvDisplay.isVisible)
        // It is only in one of the videos, and with two side by side a tap chooses the camera.
        touchFocus.isInteractionEnabled = showsPayload && !mapIsLarge && sideBySide == null

        if (camera != null && showsPayload) {
            (cameraWidgets + colourBands + touchFocus + situation).forEach {
                (it as? ICameraIndex)?.updateIfNeeded(camera.djiType, lens)
            }
        }
        if (sideBySide == null) {
            val payload = listOfNotNull(camera, cameras.sources.small).find { !it.isForFlying }
            macros.onVideoChanged(payload, inMainVideo = showsPayload && !mapIsLarge)
            pitchButtons.camera = payload.takeIf { flightType.setup.hasPitchButtons }
        } else {
            macros.onVideoChanged(null, inMainVideo = false)
            pitchButtons.camera = camera.takeIf { flightType.setup.hasPitchButtons }
        }
        val canZoom = showsPayload && !mapIsLarge && Lens.ZOOM in cameras.lenses && cameras.lens in listOf(Lens.WIDE, Lens.ZOOM)
        zoom.use(camera.takeIf { canZoom })
        showZoom()
        refreshViewButtons()
    }

    /** With the zoom lens there is DJI's zoom bar instead, as in DJI Pilot. */
    private fun showZoom() {
        val ratio = zoom.ratio
        zoomFrame.isVisible = ratio != null && cameras.lens == Lens.WIDE
        if (ratio == null || !zoomFrame.isVisible) return
        if (zoomFrame.parent !== controlledVideo) {
            (zoomFrame.parent as ViewGroup).removeView(zoomFrame)
            controlledVideo.addView(zoomFrame)
        }
        zoomFrame.show(ratio, zoom.isMoving, videoShape(), zoom.shotShape)
    }

    /** Width divided by height of the video that the buttons control. It depends on the camera and its mode. Null if not known. */
    private fun videoShape(): Double? {
        val camera = cameras.controlled ?: return null
        demo?.let { return it.cameraAt(camera.djiType).shape }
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

    /** A camera button at the bottom of the screen. [side] is the controller's own button that does the same. */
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
        // L1 to L3 each keep their place above the controller's button, also when one has nothing to do.
        fill(viewButtons, SideButton.FOR_VIEWS.map { side -> actions.find { it.side == side } }, keepPlaces = true)
        fill(moreViewButtons, actions.filter { it.side == null }, keepPlaces = false)
    }

    private fun fill(row: LinearLayout, actions: List<ViewAction?>, keepPlaces: Boolean) {
        while (row.childCount < actions.size) layoutInflater.inflate(R.layout.button_view, row)
        for (i in 0 until row.childCount) {
            val button = row.getChildAt(i) as Button
            val action = actions.getOrNull(i)
            button.visibility = when {
                action != null -> View.VISIBLE
                keepPlaces && i < actions.size -> View.INVISIBLE
                else -> View.GONE
            }
            if (action == null) continue
            button.text = action.name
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
        thumbButton = ThumbButton(zoom::step)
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
        map.onPause()
        ViewUtil.setKeepScreen(this, false)
        super.onPause()
    }

    /** The pilot cannot see or stop a macro from another screen. */
    override fun onStop() {
        macroDrone?.stopMacro("you left the flight screen")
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
        simulatorFlight?.stop()
        part.stop()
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
