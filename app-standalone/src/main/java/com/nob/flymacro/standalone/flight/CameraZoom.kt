package com.nob.flymacro.standalone.flight

import android.os.Handler
import android.os.Looper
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
    private val main = Handler(Looper.getMainLooper())
    private val repeat = Runnable { step() }
    private var active = CompositeDisposable()

    private var camera: Camera? = null
    private var range = DEFAULT_RANGE
    private var goal = ZoomGoal()
    private var zoomIn: Boolean? = null

    /** DJI gets one zoom at a time. The newest one waits here until it answers. */
    private var waiting: Double? = null
    private var isSending = false

    /** Where the zoom is going, or where it is. Null when not known. */
    val ratio: Double? get() = goal.ratio

    val isMoving: Boolean get() = goal.isMoving

    /** Changes to the zoom lens of another camera. */
    fun use(camera: Camera?) {
        if (camera == this.camera) return
        stop()
        this.camera = camera
        if (camera != null) {
            listen(camera, CameraKey.KeyCameraZoomRatiosRange) { new ->
                val gears = new.gears?.takeIf { it.isNotEmpty() } ?: return@listen
                range = gears.min().toDouble()..gears.max().toDouble()
            }
            listen(camera, CameraKey.KeyCameraZoomRatios) {
                goal.onZoom(it, SystemClock.elapsedRealtime())
                onChange()
            }
        }
        onChange()
    }

    /** Zooms in (true) or out (false) until this is called with null. */
    fun hold(zoomIn: Boolean?) {
        if (zoomIn == this.zoomIn) return
        this.zoomIn = zoomIn
        main.removeCallbacks(repeat)
        if (zoomIn != null) step()
    }

    fun refresh() {
        if (!goal.isMoving || isSending || zoomIn != null) return
        goal.settle(SystemClock.elapsedRealtime())
        if (!goal.isMoving) onChange()
    }

    fun stop() {
        hold(null)
        active.dispose()
        drone.removeListener(this)
        active = CompositeDisposable()
        camera = null
        range = DEFAULT_RANGE
        goal = ZoomGoal()
        waiting = null
        isSending = false
    }

    private fun step() {
        val zoomIn = zoomIn ?: return
        if (camera == null) return
        goal.step(zoomIn, range, SystemClock.elapsedRealtime())?.let {
            waiting = it
            send()
            onChange()
        }
        main.postDelayed(repeat, REPEAT_MS)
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
                    hold(null)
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
        const val REPEAT_MS = 100L

        /** What DJI's zoom bar assumes until the camera tells its own. */
        val DEFAULT_RANGE = 2.0..200.0
    }
}
