package com.nob.flymacro.standalone.dji

import android.os.SystemClock
import android.util.Log
import com.nob.flymacro.core.drone.CameraState
import com.nob.flymacro.core.drone.DroneLimits
import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.MoveCommand
import com.nob.flymacro.core.macro.Macro
import com.nob.flymacro.core.macro.MacroRunner
import com.nob.flymacro.core.macro.MacroStatus
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.standalone.demo.DemoScene
import com.nob.flymacro.standalone.demo.RemoteSticks
import com.nob.flymacro.standalone.demo.SimulatedWorld
import com.nob.flymacro.standalone.flight.Camera
import com.nob.flymacro.standalone.flight.MacroDrone
import dji.sdk.keyvalue.key.CameraKey
import dji.sdk.keyvalue.key.DJIKey
import dji.sdk.keyvalue.key.DJIKeyInfo
import dji.sdk.keyvalue.key.FlightControllerKey
import dji.sdk.keyvalue.key.GimbalKey
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.value.camera.LaserMeasureInformation
import dji.sdk.keyvalue.value.camera.LaserMeasureState
import dji.sdk.keyvalue.value.common.LocationCoordinate3D
import dji.sdk.keyvalue.value.common.Velocity3D
import dji.sdk.keyvalue.value.flightcontroller.FlightControlAuthorityChangeReason
import dji.sdk.keyvalue.value.flightcontroller.FlightCoordinateSystem
import dji.sdk.keyvalue.value.flightcontroller.FlightMode
import dji.sdk.keyvalue.value.flightcontroller.RollPitchControlMode
import dji.sdk.keyvalue.value.flightcontroller.VerticalControlMode
import dji.sdk.keyvalue.value.flightcontroller.VirtualStickFlightControlParam
import dji.sdk.keyvalue.value.flightcontroller.YawControlMode
import dji.v5.common.callback.CommonCallbacks
import dji.v5.common.error.IDJIError
import dji.v5.manager.aircraft.simulator.SimulatorManager
import dji.v5.manager.aircraft.virtualstick.VirtualStickManager
import dji.v5.manager.aircraft.virtualstick.VirtualStickState
import dji.v5.manager.aircraft.virtualstick.VirtualStickStateListener
import dji.v5.ux.core.base.DJISDKModel
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.disposables.Disposable
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * Flies macros on the real drone, but only while DJI's simulator runs on it. It takes DJI's stick control (virtual stick)
 * when a macro starts and gives it back as soon as the macro ends, the pilot moves a stick or presses pause, the simulator
 * stops, the drone disconnects or DJI takes control back. Everything with DJI happens on its own thread, 10 times a second.
 *
 * While the simulator runs, the video shows the [world] in place of the bench, and the laser measures it.
 *
 * Call [start] once, and [stop] when the flight screen closes.
 *
 * @param sceneAround the scene of the type of flight, around where the simulated drone is when the simulator starts
 */
class SimulatorFlight(limits: DroneLimits, private val sceneAround: (GeoPoint) -> DemoScene) : MacroDrone {
    private val drone = DJISDKModel.getInstance()
    private val listening = CompositeDisposable()
    private val sticks = RemoteSticks()
    private val thread = Executors.newSingleThreadScheduledExecutor { Thread(it, "simulator-flight").apply { isDaemon = true } }
    private val runner = MacroRunner(limits) { macroStatus = it }

    /** DJI gave stick control, and it has not been given back yet. Only [thread] changes it. */
    @Volatile
    private var hasControl = false

    /** Waiting for DJI to answer whether it gives stick control. */
    @Volatile
    private var asking = false

    /** Why DJI took stick control back while a macro had it, or null. */
    @Volatile
    private var lostControl: String? = null
    private var lastCentringMs = 0L
    private var centring: Disposable? = null

    // What DJI last reported, kept as it comes: its cache is not always up to date.
    @Volatile private var connected = false
    @Volatile private var simulatorStarted = false
    @Volatile private var place: LocationCoordinate3D? = null
    @Volatile private var velocity: Velocity3D? = null
    @Volatile private var headingDeg = 0.0
    @Volatile private var isFlying = false
    @Volatile private var mode: FlightMode? = null
    @Volatile private var heightLimitM: Double? = null
    @Volatile private var laser: LaserMeasureInformation? = null
    @Volatile private var cameraYawDeg = 0.0
    @Volatile private var cameraPitchDeg = 0.0

    @Volatile
    override var state: DroneState = read()
        private set

    @Volatile
    override var macroStatus: MacroStatus = MacroStatus.Idle
        private set

    /** The drone answers, and DJI's simulator runs on it. */
    val isSimulatorOn: Boolean get() = isConnected && isSimulatorRunning

    override val canFlyMacros: Boolean get() = isSimulatorOn

    /** What the video shows while the simulator runs, or null. */
    @Volatile
    var world: SimulatedWorld? = null
        private set

    /** In DJI's simulator the real laser only sees the bench, so macros get what it measures in the [world] instead. */
    override val simulatesLaser: Boolean get() = isSimulatorOn

    private val isConnected get() = connected

    /** Both of DJI's ways of telling must agree. */
    private val isSimulatorRunning get() = simulatorStarted && SimulatorManager.getInstance().isSimulatorEnabled

    private val controlListener = object : VirtualStickStateListener {
        override fun onVirtualStickStateUpdate(stickState: VirtualStickState) {
            if (hasControl && !stickState.isVirtualStickEnable) lostControl = "DJI gave control back to the controller"
        }

        override fun onChangeReasonUpdate(reason: FlightControlAuthorityChangeReason) {
            if (hasControl && reason != FlightControlAuthorityChangeReason.MSDK_REQUEST) {
                lostControl = "DJI gave control back to the controller ($reason)"
            }
        }
    }

    fun start() {
        sticks.onPause = { stopMacro("you pressed pause") }
        listen(key(FlightControllerKey.KeyConnection)) { connected = it }
        listen(key(FlightControllerKey.KeyIsSimulatorStarted)) { simulatorStarted = it }
        listen(key(FlightControllerKey.KeyAircraftLocation3D)) { place = it }
        listen(key(FlightControllerKey.KeyAircraftVelocity)) { velocity = it }
        listen(key(FlightControllerKey.KeyCompassHeading)) { headingDeg = it }
        listen(key(FlightControllerKey.KeyIsFlying)) { isFlying = it }
        listen(key(FlightControllerKey.KeyFlightMode)) { mode = it }
        listen(key(FlightControllerKey.KeyHeightLimit)) { heightLimitM = it.toDouble() }
        listen(key(CameraKey.KeyLaserMeasureInformation, Camera.MAIN)) { laser = it }
        listen(key(GimbalKey.KeyYawRelativeToAircraftHeading, Camera.MAIN)) { cameraYawDeg = it }
        listen(key(GimbalKey.KeyGimbalAttitude, Camera.MAIN)) { cameraPitchDeg = it.pitch ?: 0.0 }
        VirtualStickManager.getInstance().setVirtualStickStateListener(controlListener)
        thread.scheduleWithFixedDelay({ logErrors(::step) }, 0, STEP_MS, TimeUnit.MILLISECONDS)
    }

    /** Ends any macro and gives control back. */
    fun stop() {
        stopMacro("you left the flight screen")
        thread.execute { logErrors(::giveControlBack) }
        thread.shutdown()
        sticks.stop()
        listening.dispose()
        drone.removeListener(this)
        centring?.dispose()
        world?.stop()
        VirtualStickManager.getInstance().removeVirtualStickStateListener(controlListener)
    }

    override fun startMacro(macro: Macro) {
        thread.execute { logErrors { begin(macro) } }
    }

    override fun stopMacro(reason: String) = runner.stop(reason)

    private fun begin(macro: Macro) {
        if (macroStatus is MacroStatus.Running || hasControl || asking) return
        runner.start(macro)
        whyStopOnRealDrone(isConnected, isSimulatorRunning, lostControl = null)?.let { return runner.stop(it) }
        lostControl = null
        asking = true
        VirtualStickManager.getInstance().enableVirtualStick(object : CommonCallbacks.CompletionCallback {
            override fun onSuccess() = onThread(
                run = {
                    asking = false
                    hasControl = true
                    VirtualStickManager.getInstance().setVirtualStickAdvancedModeEnabled(true)
                },
                // The screen closed while DJI was answering.
                ifStopped = { VirtualStickManager.getInstance().disableVirtualStick(logFailure("give stick control back")) },
            )

            override fun onFailure(error: IDJIError) = onThread(
                run = {
                    asking = false
                    runner.stop("DJI did not give stick control: ${error.description() ?: error.errorCode()}")
                },
            )
        })
    }

    /** DJI answers on its own threads, which must never see an exception from here. */
    private fun onThread(run: () -> Unit, ifStopped: () -> Unit = {}) {
        try {
            thread.execute { logErrors(run) }
        } catch (_: RejectedExecutionException) {
            ifStopped()
        }
    }

    /** Only on [thread]. Gives control back after anything that ends the macro, whoever ended it. */
    private fun step() {
        updateWorld()
        state = read()
        whyStopOnRealDrone(isConnected, isSimulatorRunning, lostControl)?.let(runner::stop)
        when {
            macroStatus !is MacroStatus.Running -> giveControlBack()
            asking -> if (sticks.sticks.areMoved) runner.stop("you moved a stick")
            hasControl -> {
                val move = runner.next(state, sticks.sticks) ?: return giveControlBack()
                send(move.command)
                if (move.centreCamera) centreCamera()
            }
        }
    }

    /** Only on [thread]. A new one each time the simulator starts, because it may start somewhere else. */
    private fun updateWorld() {
        val world = world
        val place = place?.toGeoPoint()
        if (isSimulatorOn && world == null && place != null) {
            this.world = SimulatedWorld(sceneAround(place.copy(heightM = 0.0))) { state }
        } else if (!isSimulatorOn && world != null) {
            this.world = null
            world.stop()
        }
    }

    private fun send(command: MoveCommand) {
        val velocity = command.toDjiVelocity()
        VirtualStickManager.getInstance().sendVirtualStickAdvancedParam(
            VirtualStickFlightControlParam().apply {
                roll = velocity.roll
                pitch = velocity.pitch
                verticalThrottle = velocity.throttle
                yaw = velocity.yaw
                // Velocity on every axis also keeps the M300's obstacle avoidance on. Never count on it to see wires.
                rollPitchControlMode = RollPitchControlMode.VELOCITY
                rollPitchCoordinateSystem = FlightCoordinateSystem.BODY
                verticalControlMode = VerticalControlMode.VELOCITY
                yawControlMode = YawControlMode.ANGULAR_VELOCITY
            },
        )
    }

    /** Only on [thread]. Stops the drone where it is, then gives the sticks back to the pilot. */
    private fun giveControlBack() {
        if (!hasControl) return
        hasControl = false
        send(MoveCommand.HOVER)
        val manager = VirtualStickManager.getInstance()
        manager.setVirtualStickAdvancedModeEnabled(false)
        manager.disableVirtualStick(logFailure("give stick control back"))
    }

    private fun logFailure(what: String) = object : CommonCallbacks.CompletionCallback {
        override fun onSuccess() = Unit

        override fun onFailure(error: IDJIError) {
            Log.e(TAG, "Could not $what: $error")
        }
    }

    /** Turns the camera back in line with the nose, without changing its tilt. At most every 2 seconds. */
    private fun centreCamera() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastCentringMs < CENTRING_MS) return
        lastCentringMs = now
        centring?.dispose()
        centring = drone.pointCamera(Camera.MAIN, state.camera.pitchDeg, yawDeg = 0.0)
            .subscribe({}, { Log.w(TAG, "Could not centre the camera: $it") })
    }

    /** What a macro knows about the drone, from what DJI last reported. */
    private fun read(): DroneState {
        val place = place?.toGeoPoint()
        val measured = laser?.takeIf { it.laserMeasureState == LaserMeasureState.NORMAL }?.distance
        val state = DroneState(
            timeMs = SystemClock.elapsedRealtime(),
            latitude = place?.latitude ?: 0.0,
            longitude = place?.longitude ?: 0.0,
            heightM = place?.heightM ?: 0.0,
            headingDeg = headingDeg.mod(360.0),
            speedMps = velocity?.let { sqrt(it.x.squared() + it.y.squared() + it.z.squared()) } ?: 0.0,
            acceptsCommands = place != null && isFlying && mode !in BUSY_MODES,
            camera = CameraState(
                yawDeg = cameraYawDeg,
                pitchDeg = cameraPitchDeg,
                laserM = measured,
            ),
            heightLimitM = heightLimitM,
        )
        if (!simulatesLaser) return state
        return state.copy(camera = state.camera.copy(laserM = world?.laserM(state)))
    }

    /** Values arrive on DJI's threads. */
    private fun <T : Any> listen(key: DJIKey<T>, onChange: (T) -> Unit) {
        listening.add(drone.addListener(key, this).subscribe({ onChange(it) }, { Log.w(TAG, "No data from the drone: $it") }))
    }

    private fun <T> key(info: DJIKeyInfo<T>): DJIKey<T> = KeyTools.createKey(info)

    private fun <T> key(info: DJIKeyInfo<T>, camera: Camera): DJIKey<T> =
        KeyTools.createKey(info, camera.djiType)

    private fun Double?.squared() = (this ?: 0.0).let { it * it }

    /** Without this, an error would stop the thread without a trace, and a macro would keep its last speed. */
    private fun logErrors(run: () -> Unit) {
        try {
            run()
        } catch (e: Exception) {
            Log.e(TAG, "Simulator flight failed", e)
            runner.stop("error in the app: $e")
        }
    }

    private companion object {
        const val TAG = "SimulatorFlight"
        const val STEP_MS = 100L
        const val CENTRING_MS = 2000L

        /** DJI is flying the drone itself. */
        val BUSY_MODES = setOf(
            FlightMode.GO_HOME,
            FlightMode.AUTO_LANDING,
            FlightMode.FORCE_LANDING,
            FlightMode.ATTI_LANDING,
            FlightMode.AUTO_TAKE_OFF,
            FlightMode.TAKE_OFF_READY,
            FlightMode.MOTOR_START,
        )
    }
}
