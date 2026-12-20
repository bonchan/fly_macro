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
 * @param onPress called on the main thread, once for every time the pilot pushes it up or down
 */
class ThumbButton(onPress: (up: Boolean) -> Unit) {
    private var last: Boolean? = null
    private val listening = RxUtil.addListener(KeyTools.createKey(RemoteControllerKey.KeyFiveDimensionPressedStatus), this)
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe({
            val up = if (it.upwards == true) true else if (it.downwards == true) false else null
            if (up != last && up != null) onPress(up)
            last = up
        }, { Log.w("ThumbButton", "No thumb button: $it") })

    fun stop() {
        listening.dispose()
        KeyManager.getInstance().cancelListen(this)
    }
}
