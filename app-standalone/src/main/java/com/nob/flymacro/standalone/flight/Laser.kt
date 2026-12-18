package com.nob.flymacro.standalone.flight

import android.util.Log
import com.nob.flymacro.standalone.dji.djiType
import dji.sdk.keyvalue.key.CameraKey
import dji.sdk.keyvalue.key.DJIKeyInfo
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.value.camera.LaserMeasureState
import dji.v5.ux.core.base.DJISDKModel
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable

/** The laser rangefinder of a camera. Use it from the main thread. */
class Laser(private val onFailure: () -> Unit) {
    private val drone = DJISDKModel.getInstance()
    private var listening = CompositeDisposable()
    private val switching = CompositeDisposable()

    var camera: Camera? = null
        private set

    var isOn = false
        private set

    /** Null when the laser is off or measures nothing. */
    var distanceM: Double? = null
        private set

    /** Changes to the laser of another camera. */
    fun use(camera: Camera?) {
        if (camera == this.camera) return
        stopListening()
        this.camera = camera
        if (camera == null) return

        listen(camera, CameraKey.KeyLaserMeasureEnabled) {
            isOn = it
            if (!isOn) distanceM = null
        }
        listen(camera, CameraKey.KeyLaserMeasureInformation) { measured ->
            val isValid = isOn && measured.laserMeasureState == LaserMeasureState.NORMAL
            distanceM = if (isValid) measured.distance else null
        }
    }

    fun toggle() {
        val camera = camera ?: return
        val key = KeyTools.createKey(CameraKey.KeyLaserMeasureEnabled, camera.djiType)
        switching.add(
            drone.setValue(key, !isOn).observeOn(AndroidSchedulers.mainThread()).subscribe({}, {
                Log.w(TAG, "Could not switch the laser: $it")
                onFailure()
            }),
        )
    }

    fun stop() {
        stopListening()
        switching.dispose()
    }

    private fun stopListening() {
        listening.dispose()
        drone.removeListener(this)
        listening = CompositeDisposable()
        isOn = false
        distanceM = null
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
