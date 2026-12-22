package com.nob.flymacro.standalone.demo

import android.util.Log
import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.MoveCommand
import com.nob.flymacro.core.drone.SimulatedCamera
import com.nob.flymacro.core.drone.SimulatedDrone
import com.nob.flymacro.core.drone.SimulatedDrone.Phase
import com.nob.flymacro.core.macro.Macro
import com.nob.flymacro.core.macro.MacroRunner
import com.nob.flymacro.core.macro.MacroStatus
import com.nob.flymacro.standalone.dji.M300
import com.nob.flymacro.standalone.dji.djiType
import com.nob.flymacro.standalone.dji.limitsOf
import com.nob.flymacro.standalone.flight.Camera
import com.nob.flymacro.standalone.flight.MacroDrone
import com.nob.flymacro.standalone.flight.PHOTO_SHAPE
import com.nob.flymacro.standalone.flight.VIDEO_SHAPE
import dji.sdk.keyvalue.key.AirLinkKey
import dji.sdk.keyvalue.key.BatteryKey
import dji.sdk.keyvalue.key.CameraKey
import dji.sdk.keyvalue.key.DJIActionKeyInfo
import dji.sdk.keyvalue.key.DJIKey
import dji.sdk.keyvalue.key.DJIKeyInfo
import dji.sdk.keyvalue.key.FlightControllerKey
import dji.sdk.keyvalue.key.GimbalKey
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.key.ProductKey
import dji.sdk.keyvalue.key.RemoteControllerKey
import dji.sdk.keyvalue.value.battery.BatteryOverviewValue
import dji.sdk.keyvalue.value.camera.CameraMode
import dji.sdk.keyvalue.value.camera.CameraShootPhotoMode
import dji.sdk.keyvalue.value.camera.CameraStorageInfo
import dji.sdk.keyvalue.value.camera.CameraStorageInfos
import dji.sdk.keyvalue.value.camera.CameraStorageLocation
import dji.sdk.keyvalue.value.camera.CameraType
import dji.sdk.keyvalue.value.camera.CameraVideoStreamSourceType
import dji.sdk.keyvalue.value.camera.GeneratedMediaFileInfo
import dji.sdk.keyvalue.value.camera.LaserMeasureInformation
import dji.sdk.keyvalue.value.camera.LaserMeasureState
import dji.sdk.keyvalue.value.camera.MediaFileType
import dji.sdk.keyvalue.value.camera.SDCardLoadState
import dji.sdk.keyvalue.value.camera.ZoomRatiosRange
import dji.sdk.keyvalue.value.common.Attitude
import dji.sdk.keyvalue.value.common.ComponentIndexType
import dji.sdk.keyvalue.value.common.DoubleMinMax
import dji.sdk.keyvalue.value.common.LocationCoordinate2D
import dji.sdk.keyvalue.value.common.LocationCoordinate3D
import dji.sdk.keyvalue.value.common.Velocity3D
import dji.sdk.keyvalue.value.flightcontroller.FCFlightMode
import dji.sdk.keyvalue.value.flightcontroller.GPSSignalLevel
import dji.sdk.keyvalue.value.flightcontroller.LowBatteryRTHInfo
import dji.sdk.keyvalue.value.flightcontroller.LowBatteryRTHState
import dji.sdk.keyvalue.value.gimbal.GimbalAttitudeRange
import dji.sdk.keyvalue.value.product.ProductType
import dji.v5.ux.core.base.DroneSource
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Flowable
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.processors.BehaviorProcessor
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the demo video of one camera needs to draw. Metres from home, degrees, and [yawDeg] from the drone's nose. */
data class DemoCamera(
    val northM: Double = 0.0,
    val eastM: Double = 0.0,
    val heightM: Double = 0.0,
    val headingDeg: Double = 0.0,
    val yawDeg: Double = 0.0,
    val pitchDeg: Double = 0.0,
    val lens: CameraVideoStreamSourceType = CameraVideoStreamSourceType.WIDE_CAMERA,
    val zoom: Double = 1.0,
    val shape: Double = VIDEO_SHAPE,
)

/**
 * A pretend M300 with a Zenmuse H20T, and an H20 to its right for the flights that need two cameras. DJI's widgets ask it
 * instead of DJI's SDK while demo mode is on, and nothing they send to it reaches a real drone.
 *
 * @property scene what it sees, and where it starts
 */
class DemoDrone(override val scene: DemoScene, hasRightCamera: Boolean = false) : DroneSource, MacroDrone, SceneCameras {
    val limits = limitsOf(M300)
    private val flight = SimulatedDrone(scene.home.latitude, scene.home.longitude, limits)
        .apply { heightLimitM = scene.heightLimitM }

    /** Every value the widgets can read, by [nameOf] its key. Only [thread] publishes to them. */
    private val values = ConcurrentHashMap<String, BehaviorProcessor<Any>>()
    private val thread = Executors.newSingleThreadScheduledExecutor { Thread(it, "demo-drone").apply { isDaemon = true } }

    private var sticks: StickSource? = null
    private var battery = 96.0
    private var flightTimeMs = 0L

    /** One of its cameras, with its own gimbal and recording. */
    private inner class Payload(val camera: Camera, val type: CameraType, val lenses: List<CameraVideoStreamSourceType>) {
        val place = camera.djiType
        val gimbal = if (camera == Camera.MAIN) flight.camera else SimulatedCamera()
        var recordingMs = 0L

        /** Where the pilot sent the zoom and the gimbal. Like real ones, they take a moment. */
        var zoomGoal = START_ZOOM
        var zoom = START_ZOOM
        var pitchGoalDeg: Double? = null
        var yawGoalDeg: Double? = null

        @Volatile
        var view = DemoCamera()

        fun <T : Any> report(info: DJIKeyInfo<T>, value: T) = publish(info, value, place)
        fun <T : Any> read(info: DJIKeyInfo<T>): T? = getCacheValue(KeyTools.createKey(info, place))
    }

    private val mainCamera = Payload(Camera.MAIN, CameraType.ZENMUSE_H20T, LENSES)
    private val payloads = listOfNotNull(
        mainCamera,
        if (hasRightCamera) Payload(Camera.RIGHT, CameraType.ZENMUSE_H20, LENSES - CameraVideoStreamSourceType.INFRARED_CAMERA) else null,
    )

    /** The cameras it announces. */
    val cameras = payloads.map { it.camera } + Camera.FPV

    /** What the camera at [place] sees. The FPV camera gets that of the main one. */
    override fun cameraAt(place: ComponentIndexType): DemoCamera = (payloads.find { it.place == place } ?: mainCamera).view

    @Volatile
    override var state: DroneState = flight.state
        private set

    @Volatile
    override var macroStatus: MacroStatus = MacroStatus.Idle
        private set

    override val canFlyMacros = true

    private val macros = MacroRunner(limits) { macroStatus = it }

    override fun startMacro(macro: Macro) = macros.start(macro)

    override fun stopMacro(reason: String) = macros.stop(reason)

    /** Call once. */
    fun start(sticks: StickSource) {
        this.sticks = sticks
        sticks.onPause = { stopMacro("you pressed pause") }
        sticks.onShutter = { onThread(::takePhoto).subscribe({}, { Log.w(TAG, "No photo: $it") }) }
        thread.execute { logErrors(::publishFixedValues) }
        thread.scheduleWithFixedDelay({ logErrors { step(sticks) } }, 0, STEP_MS, TimeUnit.MILLISECONDS)
    }

    /** Without this, an error would stop the demo drone without a trace. */
    private fun logErrors(run: () -> Unit) {
        try {
            run()
        } catch (e: Exception) {
            Log.e(TAG, "The demo drone failed", e)
        }
    }

    /** Afterwards the last values stay readable, but nothing moves. */
    fun stop() {
        thread.shutdownNow()
        sticks?.stop()
    }

    //region What the widgets ask

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> addListener(key: DJIKey<T>, listener: Any): Flowable<T> =
        valueOf(key).onBackpressureLatest() as Flowable<T>

    override fun <T : Any> getValue(key: DJIKey<T>): Single<T> =
        getCacheValue(key)?.let { Single.just(it) } ?: Single.error(NotInDemo(key))

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> getCacheValue(key: DJIKey<T>): T? = valueOf(key).value as T?

    override fun <T : Any> setValue(key: DJIKey<T>, value: T): Completable = onThread {
        if (nameOf(key) == nameOf(KeyTools.createKey(FlightControllerKey.KeyGoHomeHeight))) {
            flight.returnHeightM = (value as Int).toDouble()
        }
        if (nameOf(key) == nameOf(KeyTools.createKey(FlightControllerKey.KeyHeightLimit)) && flight.heightLimitM != null) {
            flight.heightLimitM = (value as Int).toDouble()
        }
        val zooming = payloads.find { nameOf(key) == nameOf(KeyTools.createKey(CameraKey.KeyCameraZoomRatios, it.place)) }
        if (zooming != null) zooming.zoomGoal = value as Double else publish(key, value)
    }

    override fun <P : Any, R : Any> performAction(key: DJIKey.ActionKey<P, R>, argument: P?): Completable {
        val action = actions[nameOf(key)] ?: return Completable.error(NotInDemo(key))
        return onThread { action(argument) }
    }

    override fun <T : Any> isKeySupported(key: DJIKey<T>): Boolean = valueOf(key).hasValue() || nameOf(key) in actions

    private val actions: Map<String, (Any?) -> Unit> = mapOf(
        action(FlightControllerKey.KeyStartTakeoff) { flight.takeOff() },
        action(FlightControllerKey.KeyStartAutoLanding) { flight.land() },
        action(FlightControllerKey.KeyStopAutoLanding) { flight.cancel() },
        action(FlightControllerKey.KeyStartGoHome) { flight.returnHome() },
        action(FlightControllerKey.KeyStopGoHome) { flight.cancel() },
        action(CameraKey.KeyStartShootPhoto) { takePhoto() },
        action(CameraKey.KeyStopShootPhoto) { publish(CameraKey.KeyIsShootingPhoto, false) },
    ) + payloads.flatMap(::actionsOf)

    private fun actionsOf(payload: Payload) = listOf(
        action(GimbalKey.KeyRotateByAngle, payload.place) { angles ->
            payload.pitchGoalDeg = angles?.pitch
            payload.yawGoalDeg = angles?.yaw?.takeIf { angles.yawIgnored != true }
        },
        action(CameraKey.KeyStartRecord, payload.place) { startRecording(payload) },
        action(CameraKey.KeyStopRecord, payload.place) { payload.report(CameraKey.KeyIsRecording, false) },
    )

    private fun startRecording(payload: Payload) {
        if (payload.camera == Camera.RIGHT && DemoMode.rightCameraFails) return
        payload.recordingMs = 0
        payload.report(CameraKey.KeyRecordingTime, 0)
        payload.report(CameraKey.KeyIsRecording, true)
    }

    private var photos = 0

    private fun takePhoto() {
        if (read(CameraKey.KeyIsShootingPhoto) == true) return
        publish(CameraKey.KeyIsShootingPhoto, true)
        thread.schedule({ logErrors(::savePhoto) }, PHOTO_MS, TimeUnit.MILLISECONDS)
    }

    private fun savePhoto() {
        publish(CameraKey.KeyIsShootingPhoto, false)
        photos++
        val file = GeneratedMediaFileInfo()
        file.type = MediaFileType.JPEG
        file.index = photos
        file.file_no = photos
        publish(CameraKey.KeyNewlyGeneratedMediaFile, file)
    }

    //endregion

    //region What the drone reports

    private fun publishFixedValues() {
        publish(ProductKey.KeyProductType, ProductType.M300_RTK)
        publish(ProductKey.KeyConnection, true)
        publish(FlightControllerKey.KeyConnection, true)
        publish(AirLinkKey.KeyConnection, true)
        publish(RemoteControllerKey.KeyConnection, true)

        val home = LocationCoordinate2D(scene.home.latitude, scene.home.longitude)
        publish(FlightControllerKey.KeyHomeLocation, home)
        publish(FlightControllerKey.KeyTakeoffLocationAltitude, 0.0)
        publish(FlightControllerKey.KeyGoHomeHeight, flight.returnHeightM.toInt())
        publish(FlightControllerKey.KeyHeightLimit, (flight.heightLimitM ?: USUAL_LIMIT_M).toInt())
        publish(FlightControllerKey.KeyGPSSatelliteCount, 18)
        publish(FlightControllerKey.KeyGPSSignalLevel, GPSSignalLevel.LEVEL_5)
        publish(FlightControllerKey.KeyLowBatteryWarningThreshold, 30)
        publish(FlightControllerKey.KeySeriousLowBatteryWarningThreshold, 15)
        // The compass does not show where the camera looks until it has this correction.
        publish(FlightControllerKey.KeyImuCoordinateTran, 0.0)
        publish(AirLinkKey.KeyUpLinkQuality, 100)
        publish(AirLinkKey.KeyDownLinkQuality, 100)
        publish(AirLinkKey.KeyLinkSignalQuality, 100)

        payloads.forEach(::publishFixedValues)
    }

    private fun publishFixedValues(payload: Payload) = with(payload) {
        report(GimbalKey.KeyConnection, true)
        report(
            GimbalKey.KeyGimbalAttitudeRange,
            GimbalAttitudeRange(DoubleMinMax(0.0, 0.0), DoubleMinMax(-90.0, 30.0), DoubleMinMax(-170.0, 170.0)),
        )

        report(CameraKey.KeyConnection, true)
        report(CameraKey.KeyCameraType, type)
        report(CameraKey.KeyCameraVideoStreamSourceRange, ArrayList(lenses))
        report(CameraKey.KeyCameraVideoStreamSource, CameraVideoStreamSourceType.WIDE_CAMERA)
        report(CameraKey.KeyCameraMode, CameraMode.PHOTO_NORMAL)
        report(CameraKey.KeyShootPhotoMode, CameraShootPhotoMode.NORMAL)
        report(CameraKey.KeyIsShootingPhoto, false)
        // DJI's photo button does nothing until the camera says this.
        report(CameraKey.KeyShootPhotoNotAllowed, false)
        report(CameraKey.KeyIsRecording, false)
        report(CameraKey.KeyRecordingTime, 0)
        report(CameraKey.KeyCameraZoomRatiosRange, ZoomRange(2, 5, 10, 20, 40, 80, 160, 200))
        report(CameraKey.KeyCameraZoomRatios, START_ZOOM)
        report(CameraKey.KeyThermalZoomRatiosRange, ZoomRange(1, 2, 4, 8))
        report(CameraKey.KeyThermalZoomRatios, 1.0)
        // The app has to turn it on, as with a real camera.
        report(CameraKey.KeyLaserMeasureEnabled, false)
        report(CameraKey.KeySDCardAvailablePhotoCount, 999)
        report(
            CameraKey.KeyCameraStorageInfos,
            CameraStorageInfos(
                CameraStorageLocation.SDCARD,
                listOf(CameraStorageInfo(64_000, 48_000, CameraStorageLocation.SDCARD, SDCardLoadState.INSERTED, 999, 3600)),
            ),
        )
    }

    /** Moves the camera on every step, and reports the rest at about the rate of a real drone. */
    private fun step(sticks: StickSource) {
        val macro = macros.next(state, sticks.sticks)
        flight.step(macro?.command ?: sticks.sticks.toCommand(sticks.mode, limits), STEP_MS)
        scene.droneAt(Point(flight.northM, flight.eastM, flight.heightM))
        val withDials = read(RemoteControllerKey.KeyControllingGimbal)
        val turned = payloads.find { it.place == withDials } ?: mainCamera
        turned.gimbal.turn(sticks.turnDial * GIMBAL_DEG_PER_SEC, sticks.tiltDial * GIMBAL_DEG_PER_SEC, STEP_MS)
        // The dials win, so the pilot can always stop the camera.
        if (sticks.tiltDial != 0.0) turned.pitchGoalDeg = null
        if (sticks.turnDial != 0.0) turned.yawGoalDeg = null
        if (macro?.centreCamera == true) flight.camera.turnTo(0.0, STEP_MS)
        for (payload in payloads) {
            moveToGoals(payload)
            updateView(payload)
        }
        state = flight.state.run { copy(camera = camera.copy(laserM = measure(mainCamera))) }
        steps++
        if (steps % STEPS_PER_REPORT == 0) report(STEP_MS * STEPS_PER_REPORT)
    }

    private fun moveToGoals(payload: Payload) = with(payload) {
        pitchGoalDeg?.let { if (gimbal.tiltTo(it, STEP_MS)) pitchGoalDeg = null }
        yawGoalDeg?.let { if (gimbal.turnTo(it, STEP_MS)) yawGoalDeg = null }

        if (zoom != zoomGoal) {
            val most = ZOOM_PER_SEC.pow(STEP_MS / 1000.0)
            zoom = zoomGoal.coerceIn(zoom / most, zoom * most)
            report(CameraKey.KeyCameraZoomRatios, (zoom * 10).roundToInt() / 10.0)
        }
    }

    private var steps = 0
    private var speedReported = MoveCommand.HOVER

    private fun report(elapsedMs: Long) {
        val state = state
        val before = speedReported
        val speed = flight.velocity
        speedReported = speed
        val flying = flight.phase != Phase.ON_GROUND

        publish(FlightControllerKey.KeyAircraftLocation, LocationCoordinate2D(state.latitude, state.longitude))
        publish(
            FlightControllerKey.KeyAircraftLocation3D,
            LocationCoordinate3D(state.latitude, state.longitude, state.heightM),
        )
        publish(FlightControllerKey.KeyAltitude, state.heightM)

        // DJI reports speed as north, east and down, and headings from -180 to 180.
        val heading = Math.toRadians(state.headingDeg)
        publish(
            FlightControllerKey.KeyAircraftVelocity,
            Velocity3D(
                speed.forwardMps * cos(heading) - speed.rightMps * sin(heading),
                speed.forwardMps * sin(heading) + speed.rightMps * cos(heading),
                -speed.upMps,
            ),
        )
        val yaw = state.headingDeg.toDjiAngle()
        publish(FlightControllerKey.KeyCompassHeading, yaw)
        val perSecond = 1000.0 / elapsedMs
        publish(
            FlightControllerKey.KeyAircraftAttitude,
            Attitude(
                -(speed.forwardMps + (speed.forwardMps - before.forwardMps) * perSecond),
                speed.rightMps + (speed.rightMps - before.rightMps) * perSecond,
                yaw,
            ),
        )

        publish(FlightControllerKey.KeyAreMotorsOn, flying)
        publish(FlightControllerKey.KeyIsFlying, flying)
        publish(FlightControllerKey.KeyIsInLandingMode, flight.phase == Phase.LANDING)
        publish(FlightControllerKey.KeyFCFlightMode, flight.phase.toDjiMode())
        publish(FlightControllerKey.KeyFlightModeString, flight.phase.toText())

        for (payload in payloads) report(payload, state.headingDeg, elapsedMs)
        reportBattery(flying, elapsedMs)
    }

    private fun report(payload: Payload, headingDeg: Double, elapsedMs: Long) = with(payload) {
        report(GimbalKey.KeyYawRelativeToAircraftHeading, gimbal.yawDeg)
        report(
            GimbalKey.KeyGimbalAttitude,
            Attitude(gimbal.pitchDeg, 0.0, (headingDeg + gimbal.yawDeg).toDjiAngle()),
        )
        reportLaser(payload)
        if (read(CameraKey.KeyIsRecording) == true) {
            recordingMs += elapsedMs
            report(CameraKey.KeyRecordingTime, (recordingMs / 1000).toInt())
        }
    }

    private fun Double.toDjiAngle() = (this + 180.0).mod(360.0) - 180.0

    private fun reportLaser(payload: Payload) {
        val laserM = measure(payload)
        val measured = LaserMeasureInformation()
        measured.distance = laserM ?: 0.0
        measured.laserMeasureState = if (laserM == null) LaserMeasureState.NO_SIGNAL else LaserMeasureState.NORMAL
        payload.report(CameraKey.KeyLaserMeasureInformation, measured)
    }

    private var batteryReported = -1

    private fun reportBattery(flying: Boolean, elapsedMs: Long) {
        if (flying) {
            flightTimeMs += elapsedMs
            battery = (battery - elapsedMs / BATTERY_MS_PER_PERCENT).coerceAtLeast(0.0)
        }
        val percent = battery.roundToInt()
        val cells = ArrayList(List(12) { 3600 + 7 * percent })
        for (side in listOf(ComponentIndexType.LEFT_OR_MAIN, ComponentIndexType.RIGHT)) {
            publish(BatteryKey.KeyConnection, true, side)
            publish(BatteryKey.KeyChargeRemainingInPercent, percent, side)
            publish(BatteryKey.KeyCellVoltages, cells, side)
        }
        publish(BatteryKey.KeyChargeRemainingInPercent, percent, ComponentIndexType.AGGREGATION)
        publish(BatteryKey.KeyNumberOfConnectedBatteries, 2, ComponentIndexType.AGGREGATION)
        if (batteryReported != percent) {
            batteryReported = percent
            publish(
                BatteryKey.KeyBatteryOverviews,
                ArrayList(List(2) { BatteryOverviewValue(it, true, percent, cells.sum(), 0) }),
                ComponentIndexType.AGGREGATION,
            )
        }

        val secondsHome = (flight.distanceHomeM / limits.maxHorizontalMps + flight.heightM).toInt()
        val percentHome = 10 + secondsHome / 20
        publish(FlightControllerKey.KeyBatteryPercentNeededToGoHome, percentHome)
        publish(FlightControllerKey.KeyFlightTimeInSeconds, (flightTimeMs / 1000).toInt())
        publish(
            FlightControllerKey.KeyLowBatteryRTHInfo,
            LowBatteryRTHInfo(
                percentHome, 8, 5000.0, 0, (battery * BATTERY_MS_PER_PERCENT / 1000).toInt(),
                secondsHome, flight.heightM.toInt(), LowBatteryRTHState.IDLE,
            ),
        )
    }

    /** What the laser measures right now, or null when it is off or hits nothing. */
    private fun measure(payload: Payload): Double? {
        if (payload.read(CameraKey.KeyLaserMeasureEnabled) != true) return null
        val view = payload.view
        val eye = Point(view.northM, view.eastM, view.heightM)
        return scene.laserDistance(eye, view.headingDeg + view.yawDeg, view.pitchDeg)
    }

    private fun updateView(payload: Payload) = with(payload) {
        val lens = read(CameraKey.KeyCameraVideoStreamSource) ?: CameraVideoStreamSourceType.WIDE_CAMERA
        view = DemoCamera(
            northM = flight.northM,
            eastM = flight.eastM,
            heightM = flight.heightM + CAMERA_HEIGHT_M,
            headingDeg = flight.headingDeg,
            yawDeg = gimbal.yawDeg,
            pitchDeg = gimbal.pitchDeg,
            lens = lens,
            zoom = when (lens) {
                CameraVideoStreamSourceType.ZOOM_CAMERA -> read(CameraKey.KeyCameraZoomRatios)
                CameraVideoStreamSourceType.INFRARED_CAMERA -> read(CameraKey.KeyThermalZoomRatios)
                else -> null
            } ?: 1.0,
            shape = if (read(CameraKey.KeyCameraMode)?.isPhotoMode == true) PHOTO_SHAPE else VIDEO_SHAPE,
        )
    }

    private fun Phase.toDjiMode(): FCFlightMode = when (this) {
        Phase.ON_GROUND, Phase.FLYING -> FCFlightMode.GPS_ATTI
        Phase.TAKING_OFF -> FCFlightMode.AUTO_TAKE_OFF
        Phase.RETURNING_HOME -> FCFlightMode.GO_HOME
        Phase.LANDING -> FCFlightMode.AUTO_LANDING
    }

    private fun Phase.toText(): String = when (this) {
        Phase.ON_GROUND, Phase.FLYING -> "GPS"
        Phase.TAKING_OFF -> "Takeoff"
        Phase.RETURNING_HOME -> "RTH"
        Phase.LANDING -> "Landing"
    }

    //endregion

    private fun <T : Any> publish(info: DJIKeyInfo<T>, value: T, component: ComponentIndexType = ComponentIndexType.LEFT_OR_MAIN) =
        publish(KeyTools.createKey(info, component), value)

    private fun publish(key: DJIKey<*>, value: Any) {
        val target = valueOf(key)
        if (target.value != value) target.onNext(value)
    }

    private fun <T : Any> read(info: DJIKeyInfo<T>): T? = getCacheValue(KeyTools.createKey(info))

    private fun valueOf(key: DJIKey<*>): BehaviorProcessor<Any> =
        values.getOrPut(nameOf(key)) { BehaviorProcessor.create() }

    /** [run] gets the value sent with the action, if it has one. */
    @Suppress("UNCHECKED_CAST")
    private fun <P : Any> action(
        info: DJIActionKeyInfo<P, *>,
        component: ComponentIndexType = ComponentIndexType.LEFT_OR_MAIN,
        run: (P?) -> Unit,
    ): Pair<String, (Any?) -> Unit> = nameOf(KeyTools.createKey(info, component)) to { value -> run(value as P?) }

    /** DJI's keys also carry a lens, which this drone ignores. */
    private fun nameOf(key: DJIKey<*>) = "${key.componentType}/${key.componentIndex}/${key.keyIdentifier}"

    private fun onThread(run: () -> Unit): Completable = Completable.create { result ->
        try {
            thread.execute {
                run()
                result.onComplete()
            }
        } catch (e: RejectedExecutionException) {
            result.tryOnError(e)
        }
    }

    private class NotInDemo(key: DJIKey<*>) : Exception("${key.keyIdentifier} does not exist in demo mode")

    /** DJI's own class has no way to set its values. */
    private class ZoomRange(private vararg val gears: Int) : ZoomRatiosRange() {
        override fun isContinuous() = true
        override fun getGears() = gears
    }

    companion object {
        private val LENSES = listOf(
            CameraVideoStreamSourceType.WIDE_CAMERA,
            CameraVideoStreamSourceType.ZOOM_CAMERA,
            CameraVideoStreamSourceType.INFRARED_CAMERA,
        )

        /** What DJI's widgets show for scenes without a limit. */
        private const val USUAL_LIMIT_M = 120.0

        private const val TAG = "DemoDrone"
        private const val STEP_MS = 50L
        private const val STEPS_PER_REPORT = 2
        private const val PHOTO_MS = 700L
        private const val GIMBAL_DEG_PER_SEC = 40.0
        private const val START_ZOOM = 5.0

        /** How many times larger the zoom gets in a second. */
        private const val ZOOM_PER_SEC = 1.8

        /** Above the ground when the drone stands on it. */
        private const val CAMERA_HEIGHT_M = 0.5
        private const val BATTERY_MS_PER_PERCENT = 25_000.0
    }
}
