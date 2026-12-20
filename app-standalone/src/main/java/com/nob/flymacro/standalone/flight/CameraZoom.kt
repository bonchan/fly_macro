package com.nob.flymacro.standalone.flight

import android.os.SystemClock
import android.util.Log
import com.nob.flymacro.standalone.dji.djiType
import dji.sdk.keyvalue.key.CameraKey
import dji.sdk.keyvalue.key.DJIKey
import dji.sdk.keyvalue.key.DJIKeyInfo
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.value.common.CameraLensType
import dji.v5.ux.core.base.DJISDKModel
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable

/**
 * The zoom of a camera's zoom lens, which can also change while the video shows the wide one.
 * Use it from the main thread, and call [refresh] a few times a second.
 */
class CameraZoom(private val onChange: () -> Unit, private val onFailure: () -> Unit) {
    private val drone = DJISDKModel.getInstance()
    private var active = CompositeDisposable()

    private var camera: Camera? = null
    private var gears = DEFAULT_GEARS
    private var goal = ZoomGoal()

    /** DJI gets one zoom at a time. The newest one waits here until it answers. */
    private var waiting: Double? = null
    private var isSending = false

    /** Where the zoom is going, or where it is. Null when not known. */
    val ratio: Double? get() = goal.ratio

    val isMoving: Boolean get() = goal.isMoving

    /** Width divided by height of what the camera takes now, a photo or a video. */
    var shotShape = PHOTO_SHAPE
        private set

    /** Changes to the zoom lens of another camera. */
    fun use(camera: Camera?) {
        if (camera == this.camera) return
        stop()
        this.camera = camera
        if (camera != null) {
            listen(camera, CameraKey.KeyCameraZoomRatiosRange) { new ->
                new.gears?.takeIf { it.isNotEmpty() }?.let { gears = it.map(Int::toDouble).sorted() }
            }
            listen(camera, CameraKey.KeyCameraMode) {
                shotShape = if (it.isPhotoMode) PHOTO_SHAPE else VIDEO_SHAPE
                onChange()
            }
            listen(camera, CameraKey.KeyCameraZoomRatios) {
                goal.onZoom(it, SystemClock.elapsedRealtime())
                onChange()
            }
        }
        onChange()
    }

    /** Jumps to the next zoom, like the buttons of DJI's zoom bar. */
    fun step(zoomIn: Boolean) {
        waiting = goal.step(zoomIn, gears, SystemClock.elapsedRealtime()) ?: return
        send()
        onChange()
    }

    fun refresh() {
        if (!goal.isMoving || isSending) return
        goal.settle(SystemClock.elapsedRealtime())
        if (!goal.isMoving) onChange()
    }

    fun stop() {
        active.dispose()
        drone.removeListener(this)
        active = CompositeDisposable()
        camera = null
        gears = DEFAULT_GEARS
        shotShape = PHOTO_SHAPE
        goal = ZoomGoal()
        waiting = null
        isSending = false
    }

    private fun send() {
        val camera = camera ?: return
        if (isSending) return
        val ratio = waiting ?: return
        waiting = null
        isSending = true
        active.add(
            drone.setValue(keyOf(camera, CameraKey.KeyCameraZoomRatios), ratio)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({
                    isSending = false
                    send()
                }, {
                    Log.w(TAG, "Could not zoom to $ratio: $it")
                    isSending = false
                    waiting = null
                    goal.forget()
                    onChange()
                    onFailure()
                }),
        )
    }

    private fun <T : Any> listen(camera: Camera, info: DJIKeyInfo<T>, onValue: (T) -> Unit) {
        active.add(
            drone.addListener(keyOf(camera, info), this)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ onValue(it) }, { Log.w(TAG, "No zoom data: $it") }),
        )
    }

    private fun <T : Any> keyOf(camera: Camera, info: DJIKeyInfo<T>): DJIKey<T> =
        KeyTools.createCameraKey(info, camera.djiType, CameraLensType.CAMERA_LENS_ZOOM)

    private companion object {
        const val TAG = "CameraZoom"

        /** What DJI's zoom bar assumes until the camera tells its own. */
        val DEFAULT_GEARS = listOf(2.0, 5.0, 10.0, 20.0, 40.0, 80.0, 160.0, 200.0)
    }
}
