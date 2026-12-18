package com.nob.flymacro.standalone

import android.app.Application
import android.content.Context
import com.nob.flymacro.standalone.dji.DjiConnection

class FlyMacroApp : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // DJI's SDK is packed: this unpacks it, and must run before any other DJI class is used.
        com.cySdkyc.clx.Helper.install(this)
    }

    override fun onCreate() {
        super.onCreate()
        DjiConnection.start(this)
    }
}
