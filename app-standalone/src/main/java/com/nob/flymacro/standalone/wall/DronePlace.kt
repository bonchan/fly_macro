package com.nob.flymacro.standalone.wall

import android.util.Log
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.standalone.dji.toGeoPoint
import dji.sdk.keyvalue.key.DJIKeyInfo
import dji.sdk.keyvalue.key.FlightControllerKey
import dji.sdk.keyvalue.key.KeyTools
import dji.v5.ux.core.base.DJISDKModel
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable

/**
 * Where the drone is and where its nose points, also for a real drone, which cannot fly macros yet. Use it from the main
 * thread, and call [stop] at the end.
 */
class DronePlace {
    private val drone = DJISDKModel.getInstance()
    private val listening = CompositeDisposable()

    /** Null if the drone does not know where it is. */
    var position: GeoPoint? = null
        private set

    /** 0 is north and 90 is east. */
    var headingDeg: Double? = null
        private set
    var isFlying = false
        private set

    init {
        listen(FlightControllerKey.KeyAircraftLocation3D) { position = it.toGeoPoint() }
        listen(FlightControllerKey.KeyCompassHeading) { headingDeg = it.mod(360.0) }
        listen(FlightControllerKey.KeyIsFlying) { isFlying = it }
    }

    fun stop() {
        listening.dispose()
        drone.removeListener(this)
    }

    private fun <T : Any> listen(info: DJIKeyInfo<T>, onChange: (T) -> Unit) {
        listening.add(
            drone.addListener(KeyTools.createKey(info), this)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ onChange(it) }, { Log.w("DronePlace", "No data from the drone: $it") }),
        )
    }
}
