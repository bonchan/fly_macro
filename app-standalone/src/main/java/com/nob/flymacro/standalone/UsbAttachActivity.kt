package com.nob.flymacro.standalone

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Android starts this when the controller's link to the drone appears. It opens the app if it was closed,
 * and otherwise leaves the open screen alone: this can happen in the middle of a flight.
 */
class UsbAttachActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isTaskRoot) startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
