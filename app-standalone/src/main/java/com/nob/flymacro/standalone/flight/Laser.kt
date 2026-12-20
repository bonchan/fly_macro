package com.nob.flymacro.standalone.flight

import android.os.SystemClock
import android.util.Log
import com.nob.flymacro.standalone.dji.djiType
import com.nob.flymacro.standalone.dji.hasLaser
import dji.sdk.keyvalue.key.CameraKey
import dji.sdk.keyvalue.key.DJIKeyInfo
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.value.camera.LaserMeasureState
import dji.v5.ux.core.base.DJISDKModel
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.disposables.Disposable

/**
 * The laser rangefinder of a camera, if it has one. Always on: it turns it on, and back on if it goes off.
 * Use it from the main thread, and call [refresh] a few times a second.
 */
class Laser {
    private val drone = DJISDKModel.getInstance()
    private var listening = CompositeDisposable()
    private var asking: Disposable? = null

    private var camera: Camera? = null
    private var keeper = LaserKeeper()
    private var modelHasLaser = false
    private var isConnected = true

    /** Whether there is a camera connected that has a laser. */
    val isPresent get() = keeper.isPresent

    val isOn get() = keeper.isPresent && keeper.isOn

    /** Null when the laser is off or measures nothing. */
    var distanceM: Double? = null
        private set

    /** Changes to the laser of another camera. */
    fun use(camera: Camera?) {
        if (camera == this.camera) return
        stop()
        this.camera = camera
        if (camera == null) return

        listen(camera, CameraKey.KeyCameraType) {
            modelHasLaser = it.hasLaser
            updatePresent()
        }
        listen(camera, CameraKey.KeyConnection) {
            isConnected = it
            updatePresent()
        }
        listen(camera, CameraKey.KeyLaserMeasureEnabled) {
            keeper.isOn = it
            if (!isOn) distanceM = null
        }
        listen(camera, CameraKey.KeyLaserMeasureInformation) { measured ->
            val isValid = isOn && measured.laserMeasureState == LaserMeasureState.NORMAL
            distanceM = if (isValid) measured.distance else null
        }
    }

    fun refresh() {
        val camera = camera ?: return
        if (keeper.shouldAsk(SystemClock.elapsedRealtime())) turnOn(camera)
    }

    fun stop() {
        listening.dispose()
        asking?.dispose()
        drone.removeListener(this)
        listening = CompositeDisposable()
        camera = null
        keeper = LaserKeeper()
        modelHasLaser = false
        isConnected = true
        distanceM = null
    }

    private fun updatePresent() {
        keeper.isPresent = modelHasLaser && isConnected
        if (!isOn) distanceM = null
    }

    private fun turnOn(camera: Camera) {
        asking?.dispose()
        asking = drone.setValue(KeyTools.createKey(CameraKey.KeyLaserMeasureEnabled, camera.djiType), true)
            .subscribe({}, { Log.w(TAG, "Could not turn the laser on: $it") })
    }

    private fun <T : Any> listen(camera: Camera, info: DJIKeyInfo<T>, onChange: (T) -> Unit) {
        listening.add(
            drone.addListener(KeyTools.createKey(info, camera.djiType), this)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ onChange(it) }, { Log.w(TAG, "No laser data: $it") }),
        )
    }

    private companion object {
        const val TAG = "Laser"
    }
}
