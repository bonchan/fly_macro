package com.nob.flymacro.standalone.demo

import android.util.Log
import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.drone.LocalFrame
import com.nob.flymacro.standalone.flight.PHOTO_SHAPE
import com.nob.flymacro.standalone.flight.VIDEO_SHAPE
import dji.sdk.keyvalue.key.CameraKey
import dji.sdk.keyvalue.key.DJIKeyInfo
import dji.sdk.keyvalue.key.GimbalKey
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.value.camera.CameraVideoStreamSourceType
import dji.sdk.keyvalue.value.common.ComponentIndexType
import dji.v5.ux.core.base.DJISDKModel
import io.reactivex.rxjava3.disposables.CompositeDisposable
import java.util.concurrent.ConcurrentHashMap

/**
 * What the video shows while DJI's simulator runs, because the real one only sees the bench: the demo scene of the type
 * of flight, seen from where the simulator puts the drone, with the angles, lens and zoom of its real cameras. The laser
 * measures that scene too, so it sees the towers and wires.
 *
 * @param scene around the place where the simulated drone was when the simulator was first seen running
 * @param drone where the simulator puts the drone now
 */
class SimulatedWorld(override val scene: DemoScene, private val drone: () -> DroneState) : SceneCameras {
    private val model = DJISDKModel.getInstance()
    private val listening = CompositeDisposable()
    private val frame = LocalFrame(scene.home.latitude, scene.home.longitude)
    private val cameras = ConcurrentHashMap<ComponentIndexType, RealCamera>()

    /** What DJI reports of one real camera, as it comes. */
    private inner class RealCamera(place: ComponentIndexType) {
        @Volatile var pitchDeg = 0.0
        @Volatile var yawDeg = 0.0
        @Volatile var lens = CameraVideoStreamSourceType.WIDE_CAMERA
        @Volatile var zoom = 1.0
        @Volatile var thermalZoom = 1.0
        @Volatile var isPhoto = false

        init {
            listen(GimbalKey.KeyGimbalAttitude, place) { pitchDeg = it.pitch ?: 0.0 }
            listen(GimbalKey.KeyYawRelativeToAircraftHeading, place) { yawDeg = it }
            listen(CameraKey.KeyCameraVideoStreamSource, place) { lens = it }
            listen(CameraKey.KeyCameraZoomRatios, place) { zoom = it }
            listen(CameraKey.KeyThermalZoomRatios, place) { thermalZoom = it }
            listen(CameraKey.KeyCameraMode, place) { isPhoto = it.isPhotoMode }
        }

        val shownZoom
            get() = when (lens) {
                CameraVideoStreamSourceType.ZOOM_CAMERA -> zoom
                CameraVideoStreamSourceType.INFRARED_CAMERA -> thermalZoom
                else -> 1.0
            }
    }

    /** The FPV camera gets the place of the main one: the video then looks straight ahead. */
    override fun cameraAt(place: ComponentIndexType): DemoCamera {
        val real = place.takeUnless { it == ComponentIndexType.FPV } ?: ComponentIndexType.LEFT_OR_MAIN
        val camera = cameras.getOrPut(real) { RealCamera(real) }
        return view(drone(), camera.yawDeg, camera.pitchDeg).copy(
            lens = camera.lens,
            zoom = camera.shownZoom,
            shape = if (camera.isPhoto) PHOTO_SHAPE else VIDEO_SHAPE,
        )
    }

    /** What the laser of the main camera measures in [scene], with the drone and that camera as in [state]. */
    fun laserM(state: DroneState): Double? {
        val view = view(state, state.camera.yawDeg, state.camera.pitchDeg)
        return scene.laserDistance(Point(view.northM, view.eastM, view.heightM), view.headingDeg + view.yawDeg, view.pitchDeg)
    }

    fun stop() {
        listening.dispose()
        model.removeListener(this)
    }

    private fun view(state: DroneState, yawDeg: Double, pitchDeg: Double): DemoCamera {
        val place = frame.toLocal(GeoPoint(state.latitude, state.longitude, state.heightM))
        scene.droneAt(Point(place.northM, place.eastM, state.heightM))
        return DemoCamera(
            northM = place.northM,
            eastM = place.eastM,
            heightM = state.heightM,
            headingDeg = state.headingDeg,
            yawDeg = yawDeg,
            pitchDeg = pitchDeg,
        )
    }

    /** Values arrive on DJI's threads. */
    private fun <T : Any> listen(info: DJIKeyInfo<T>, place: ComponentIndexType, onChange: (T) -> Unit) {
        listening.add(
            model.addListener(KeyTools.createKey(info, place), this)
                .subscribe({ onChange(it) }, { Log.w(TAG, "No camera data: $it") }),
        )
    }

    private companion object {
        const val TAG = "SimulatedWorld"
    }
}
