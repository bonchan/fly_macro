package com.nob.flymacro.standalone.controller

import android.view.KeyEvent

/**
 * The buttons beside the screen of the RC Plus controllers. They reach the app as keyboard keys F1 to F6,
 * not through DJI's SDK. The Smart Controller Enterprise does not have them.
 */
enum class SideButton(val keyCode: Int) {
    L1(KeyEvent.KEYCODE_F1),
    L2(KeyEvent.KEYCODE_F2),
    L3(KeyEvent.KEYCODE_F3),
    R1(KeyEvent.KEYCODE_F4),
    R2(KeyEvent.KEYCODE_F5),
    R3(KeyEvent.KEYCODE_F6);

    companion object {
        /** The pilot chooses what these do, in the macros manager. The others change the view. */
        val FOR_MACROS = listOf(R1, R2, R3)

        fun of(keyCode: Int): SideButton? = entries.find { it.keyCode == keyCode }

        /** [model] is Android's `Build.MODEL`, for example "DJI RC PLUS 2". */
        fun existOn(model: String): Boolean = model.contains("RC PLUS", ignoreCase = true)
    }
}
