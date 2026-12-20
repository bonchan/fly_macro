package com.nob.flymacro.standalone.odometer

import android.util.Log
import com.nob.flymacro.core.drone.CameraState
import com.nob.flymacro.core.odometer.Recorder
import com.nob.flymacro.core.odometer.Recorder.Order
import com.nob.flymacro.standalone.dji.djiType
import com.nob.flymacro.standalone.dji.pointCamera
import com.nob.flymacro.standalone.flight.Camera
import com.nob.flymacro.standalone.flight.Laser
import dji.sdk.keyvalue.key.CameraKey
import dji.sdk.keyvalue.key.DJIKeyInfo
import dji.sdk.keyvalue.key.GimbalKey
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.value.camera.CameraMode
import dji.v5.ux.core.base.DJISDKModel
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.disposables.CompositeDisposable

/**
 * One of the two cameras of the odometer: where it points, its laser and its recording.
 * Use it from the main thread, and call [refresh] a few times a second.
 *
 * @param onConnected called every time the camera appears
 */
class OdometerCamera(private val camera: Camera, private val onConnected: () -> Unit) {
    private val drone = DJISDKModel.getInstance()
    private val active = CompositeDisposable()
    private val laser = Laser().also { it.use(camera) }
    private var pitchDeg: Double? = null
    private var yawDeg: Double? = null

    /** Knows what the camera says. Pass its orders to [carryOut]. */
    val recorder = Recorder()

    /** How long the video is so far. */
    var recordedSeconds = 0
        private set

    val isLaserOn get() = laser.isOn

    /** Where it points and what its laser measures. Null if it is not there or does not say. */
    val now: CameraState?
        get() {
            if (!recorder.isConnected) return null
            return CameraState(yawDeg = yawDeg ?: return null, pitchDeg = pitchDeg ?: return null, laserM = laser.distanceM)
        }

    init {
        listen(CameraKey.KeyConnection) { connected ->
            val isNew = connected && !recorder.isConnected
            recorder.isConnected = connected
            if (isNew) onConnected()
        }
        listen(CameraKey.KeyCameraMode) { recorder.isInVideoMode = it.isVideoMode }
        listen(CameraKey.KeyIsRecording) { recorder.isRecording = it }
        listen(CameraKey.KeyRecordingTime) { recordedSeconds = it }
        listen(GimbalKey.KeyGimbalAttitude) { pitchDeg = it.pitch }
        listen(GimbalKey.KeyYawRelativeToAircraftHeading) { yawDeg = it }
    }

    fun refresh() = laser.refresh()

    fun carryOut(order: Order) {
        val asked = when (order) {
            Order.VIDEO_MODE -> drone.setValue(KeyTools.createKey(CameraKey.KeyCameraMode, camera.djiType), CameraMode.VIDEO_NORMAL)
            Order.START -> drone.performActionWithOutResult(KeyTools.createKey(CameraKey.KeyStartRecord, camera.djiType))
            Order.STOP -> drone.performActionWithOutResult(KeyTools.createKey(CameraKey.KeyStopRecord, camera.djiType))
        }
        send(asked, "$order") { recorder.onRefused(order) }
    }

    /** Turns it to the angles of [wanted]. */
    fun pointTo(wanted: CameraState, onFailure: () -> Unit) =
        send(drone.pointCamera(camera, wanted.pitchDeg, wanted.yawDeg, POINT_SECONDS), "point to $wanted", onFailure)

    fun stop() {
        active.dispose()
        laser.stop()
        drone.removeListener(this)
    }

    private fun send(asked: Completable, what: String, onFailure: () -> Unit) {
        active.add(
            asked.observeOn(AndroidSchedulers.mainThread()).subscribe({}, {
                Log.w(TAG, "The $camera camera refused to $what: $it")
                onFailure()
            }),
        )
    }

    private fun <T : Any> listen(info: DJIKeyInfo<T>, onChange: (T) -> Unit) {
        active.add(
            drone.addListener(KeyTools.createKey(info, camera.djiType), this)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ onChange(it) }, { Log.w(TAG, "No data of the $camera camera: $it") }),
        )
    }

    private companion object {
        const val TAG = "OdometerCamera"

        /** It may have to turn far to the side. */
        const val POINT_SECONDS = 2.0
    }
}
