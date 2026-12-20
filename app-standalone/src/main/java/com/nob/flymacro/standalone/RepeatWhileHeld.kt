package com.nob.flymacro.standalone

import android.view.View

private const val REPEAT_MS = 80L

/** For − and + buttons: calls [change] on every tap, and again and again while the pilot holds the button. */
fun View.repeatWhileHeld(change: () -> Unit) {
    setOnClickListener { change() }
    setOnLongClickListener {
        post(object : Runnable {
            override fun run() {
                if (!isPressed || !isEnabled) return
                change()
                postDelayed(this, REPEAT_MS)
            }
        })
    }
}
