package com.nob.flymacro.standalone.flight

import android.util.Log
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.core.inspection.Shot
import dji.sdk.keyvalue.key.CameraKey
import dji.sdk.keyvalue.key.DJIKeyInfo
import dji.sdk.keyvalue.key.FlightControllerKey
import dji.sdk.keyvalue.key.GimbalKey
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.value.camera.GeneratedMediaFileInfo
import dji.sdk.keyvalue.value.camera.MediaFileType
import dji.sdk.keyvalue.value.common.Attitude
import dji.sdk.keyvalue.value.common.ComponentIndexType
import dji.sdk.keyvalue.value.common.LocationCoordinate3D
import dji.v5.ux.core.base.DJISDKModel
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable

/**
 * Tells where the drone was every time one of its cameras saves a photo, whoever asked for it: the app or the controller's
 * own button. Use it from the main thread, and call [stop] at the end.
 *
 * @param onPhoto gets null if the drone did not know where it was
 */
class PhotoWatcher(private val onPhoto: (Shot?) -> Unit) {
    private val drone = DJISDKModel.getInstance()
    private val listening = CompositeDisposable()
    private var location: LocationCoordinate3D? = null

    init {
        listen(FlightControllerKey.KeyAircraftLocation3D, ComponentIndexType.LEFT_OR_MAIN) { location = it }
        for (camera in CAMERAS) watch(camera)
    }

    private fun watch(camera: ComponentIndexType) {
        val counter = PhotoCounter()
        var attitude: Attitude? = null
        listen(GimbalKey.KeyGimbalAttitude, camera) { attitude = it }
        listen(CameraKey.KeyIsShootingPhoto, camera) { if (it) counter.onStarted(shotNow(attitude)) }
        listen(CameraKey.KeyNewlyGeneratedMediaFile, camera) { file ->
            val now = shotNow(attitude).copy(fileNumber = file.file_no)
            counter.onSaved(file.identity, file.type in PHOTOS, now)?.let { photo ->
                Log.i(TAG, "Photo ${file.file_no} of $camera")
                onPhoto(photo.takeIf { it.position.latitude.isFinite() })
            }
        }
    }

    /** DJI's class cannot tell whether two files are the same. */
    private val GeneratedMediaFileInfo.identity get() = listOf(type, index, dir_no, file_no, fileSize)

    private fun shotNow(attitude: Attitude?): Shot {
        val place = location?.takeIf { isReal(it.latitude) && isReal(it.longitude) }
        return Shot(
            timeMs = System.currentTimeMillis(),
            position = GeoPoint(place?.latitude ?: Double.NaN, place?.longitude ?: Double.NaN, place?.altitude ?: 0.0),
            cameraDeg = attitude?.yaw?.mod(360.0),
            tiltDeg = attitude?.pitch,
        )
    }

    /** Without satellites, DJI says zero or nothing. */
    private fun isReal(degrees: Double?) = degrees != null && degrees.isFinite() && degrees != 0.0

    fun stop() {
        listening.dispose()
        drone.removeListener(this)
    }

    private fun <T : Any> listen(info: DJIKeyInfo<T>, component: ComponentIndexType, onChange: (T) -> Unit) {
        listening.add(
            drone.addListener(KeyTools.createKey(info, component), this)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ onChange(it) }, { Log.w(TAG, "No photo data: $it") }),
        )
    }

    private companion object {
        const val TAG = "PhotoWatcher"

        /** The places where a drone can carry a camera that takes photos. */
        val CAMERAS = listOf(ComponentIndexType.LEFT_OR_MAIN, ComponentIndexType.RIGHT, ComponentIndexType.UP)
        val PHOTOS = setOf(MediaFileType.JPEG, MediaFileType.DNG, MediaFileType.TIFF, MediaFileType.PANORAMA)
    }
}
