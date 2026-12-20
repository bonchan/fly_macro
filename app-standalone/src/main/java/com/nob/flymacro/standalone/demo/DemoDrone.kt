package com.nob.flymacro.standalone.demo

import android.util.Log
import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.MoveCommand
import com.nob.flymacro.core.drone.SimulatedDrone
import com.nob.flymacro.core.drone.SimulatedDrone.Phase
import com.nob.flymacro.core.macro.Macro
import com.nob.flymacro.core.macro.MacroRunner
import com.nob.flymacro.core.macro.MacroStatus
import com.nob.flymacro.standalone.dji.M300
import com.nob.flymacro.standalone.dji.limitsOf
import com.nob.flymacro.standalone.flight.Camera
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

/** What the demo video needs to draw. Metres from home, degrees, and [yawDeg] from the drone's nose. */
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
 * A pretend M300 with a Zenmuse H20T. DJI's widgets ask it instead of DJI's SDK while demo mode is on,
 * and nothing they send to it reaches a real drone.
 *
 * @property scene what it sees, and where it starts
 */
class DemoDrone(val scene: DemoScene) : DroneSource {
    val limits = limitsOf(M300)
    private val flight = SimulatedDrone(scene.home.latitude, scene.home.longitude, limits)
        .apply { heightLimitM = scene.heightLimitM }

    /** Every value the widgets can read, by [nameOf] its key. Only [thread] publishes to them. */
    private val values = ConcurrentHashMap<String, BehaviorProcessor<Any>>()
    private val thread = Executors.newSingleThreadScheduledExecutor { Thread(it, "demo-drone").apply { isDaemon = true } }

    private var sticks: StickSource? = null
    private var battery = 96.0
    private var flightTimeMs = 0L
    private var recordingMs = 0L

    /** Where the pilot sent the zoom and the camera's tilt. Like real ones, they take a moment. */
    private var zoomGoal = START_ZOOM
    private var zoom = START_ZOOM
    private var pitchGoalDeg: Double? = null

    @Volatile
    var camera = DemoCamera()
        private set

    /** What a macro knows about this drone. */
    @Volatile
    var state: DroneState = flight.state
        private set

    @Volatile
    var macroStatus: MacroStatus = MacroStatus.Idle
        private set

    private val macros = MacroRunner(limits) { macroStatus = it }

    fun startMacro(macro: Macro) = macros.start(macro)

    fun stopMacro(reason: String) = macros.stop(reason)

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
        if (nameOf(key) == nameOf(KeyTools.createKey(CameraKey.KeyCameraZoomRatios))) {
            zoomGoal = value as Double
        } else {
            publish(key, value)
        }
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
        action(GimbalKey.KeyRotateByAngle) { pitchGoalDeg = it?.pitch },
        action(CameraKey.KeyStartShootPhoto) { takePhoto() },
        action(CameraKey.KeyStopShootPhoto) { publish(CameraKey.KeyIsShootingPhoto, false) },
        action(CameraKey.KeyStartRecord) {
            recordingMs = 0
            publish(CameraKey.KeyRecordingTime, 0)
            publish(CameraKey.KeyIsRecording, true)
        },
        action(CameraKey.KeyStopRecord) { publish(CameraKey.KeyIsRecording, false) },
    )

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

        publish(GimbalKey.KeyConnection, true)
        publish(
            GimbalKey.KeyGimbalAttitudeRange,
            GimbalAttitudeRange(DoubleMinMax(0.0, 0.0), DoubleMinMax(-90.0, 30.0), DoubleMinMax(-170.0, 170.0)),
        )

        publish(CameraKey.KeyConnection, true)
        publish(CameraKey.KeyCameraType, CameraType.ZENMUSE_H20T)
        publish(CameraKey.KeyCameraVideoStreamSourceRange, ArrayList(LENSES))
        publish(CameraKey.KeyCameraVideoStreamSource, CameraVideoStreamSourceType.WIDE_CAMERA)
        publish(CameraKey.KeyCameraMode, CameraMode.PHOTO_NORMAL)
        publish(CameraKey.KeyShootPhotoMode, CameraShootPhotoMode.NORMAL)
        publish(CameraKey.KeyIsShootingPhoto, false)
        // DJI's photo button does nothing until the camera says this.
        publish(CameraKey.KeyShootPhotoNotAllowed, false)
        publish(CameraKey.KeyIsRecording, false)
        publish(CameraKey.KeyRecordingTime, 0)
        publish(CameraKey.KeyCameraZoomRatiosRange, ZoomRange(2, 5, 10, 20, 40, 80, 160, 200))
        publish(CameraKey.KeyCameraZoomRatios, START_ZOOM)
        publish(CameraKey.KeyThermalZoomRatiosRange, ZoomRange(1, 2, 4, 8))
        publish(CameraKey.KeyThermalZoomRatios, 1.0)
        publish(CameraKey.KeyLaserMeasureEnabled, false)
        publish(CameraKey.KeySDCardAvailablePhotoCount, 999)
        publish(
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
        flight.turnCamera(sticks.turnDial * GIMBAL_DEG_PER_SEC, sticks.tiltDial * GIMBAL_DEG_PER_SEC, STEP_MS)
        if (macro?.centreCamera == true) flight.centreCamera(STEP_MS)
        moveToGoals(sticks)
        updateCamera()
        state = flight.state.run { copy(camera = camera.copy(laserM = measure())) }
        steps++
        if (steps % STEPS_PER_REPORT == 0) report(STEP_MS * STEPS_PER_REPORT)
    }

    private fun moveToGoals(sticks: StickSource) {
        // The dial wins, so the pilot can always stop the camera.
        if (sticks.tiltDial != 0.0) pitchGoalDeg = null
        pitchGoalDeg?.let { if (flight.tiltCamera(it, STEP_MS)) pitchGoalDeg = null }

        if (zoom != zoomGoal) {
            val most = ZOOM_PER_SEC.pow(STEP_MS / 1000.0)
            zoom = zoomGoal.coerceIn(zoom / most, zoom * most)
            publish(CameraKey.KeyCameraZoomRatios, (zoom * 10).roundToInt() / 10.0)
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

        publish(GimbalKey.KeyYawRelativeToAircraftHeading, state.camera.yawDeg)
        publish(
            GimbalKey.KeyGimbalAttitude,
            Attitude(state.camera.pitchDeg, 0.0, (state.headingDeg + state.camera.yawDeg).toDjiAngle()),
        )
        reportLaser()
        if (read(CameraKey.KeyIsRecording) == true) {
            recordingMs += elapsedMs
            publish(CameraKey.KeyRecordingTime, (recordingMs / 1000).toInt())
        }
        reportBattery(flying, elapsedMs)
    }

    private fun Double.toDjiAngle() = (this + 180.0).mod(360.0) - 180.0

    private fun reportLaser() {
        val laserM = state.camera.laserM
        val measured = LaserMeasureInformation()
        measured.distance = laserM ?: 0.0
        measured.laserMeasureState = if (laserM == null) LaserMeasureState.NO_SIGNAL else LaserMeasureState.NORMAL
        publish(CameraKey.KeyLaserMeasureInformation, measured)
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
    private fun measure(): Double? {
        if (read(CameraKey.KeyLaserMeasureEnabled) != true) return null
        val eye = Point(camera.northM, camera.eastM, camera.heightM)
        return scene.laserDistance(eye, camera.headingDeg + camera.yawDeg, camera.pitchDeg)
    }

    private fun updateCamera() {
        val lens = read(CameraKey.KeyCameraVideoStreamSource) ?: CameraVideoStreamSourceType.WIDE_CAMERA
        camera = DemoCamera(
            northM = flight.northM,
            eastM = flight.eastM,
            heightM = flight.heightM + CAMERA_HEIGHT_M,
            headingDeg = flight.headingDeg,
            yawDeg = flight.cameraYawDeg,
            pitchDeg = flight.cameraPitchDeg,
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
    private fun <P : Any> action(info: DJIActionKeyInfo<P, *>, run: (P?) -> Unit): Pair<String, (Any?) -> Unit> =
        nameOf(KeyTools.createKey(info)) to { value -> run(value as P?) }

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
        /** The cameras the demo drone announces. */
        val CAMERAS = listOf(Camera.MAIN, Camera.FPV)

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
