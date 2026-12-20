package com.nob.flymacro.standalone.controller

import android.util.Log
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.key.RemoteControllerKey
import dji.v5.common.utils.RxUtil
import dji.v5.manager.KeyManager
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers

/**
 * The small stick for the thumb that DJI calls the 5D button. It always reads the real controller, in demo mode too,
 * and sends nothing.
 *
 * @param onMove called on the main thread: true is up, false is down, and null is neither
 */
class ThumbButton(onMove: (up: Boolean?) -> Unit) {
    private val listening = RxUtil.addListener(KeyTools.createKey(RemoteControllerKey.KeyFiveDimensionPressedStatus), this)
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe({
            onMove(if (it.upwards == true) true else if (it.downwards == true) false else null)
        }, { Log.w("ThumbButton", "No thumb button: $it") })

    fun stop() {
        listening.dispose()
        KeyManager.getInstance().cancelListen(this)
    }
}
