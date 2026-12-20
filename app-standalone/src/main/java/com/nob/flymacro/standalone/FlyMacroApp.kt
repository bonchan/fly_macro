package com.nob.flymacro.standalone

import android.app.Application
import android.content.Context
import android.util.Log
import com.nob.flymacro.standalone.demo.DemoMode
import com.nob.flymacro.standalone.dji.DjiConnection
import com.nob.flymacro.standalone.lines.InspectionStore
import com.nob.flymacro.standalone.lines.LineStore
import com.nob.flymacro.standalone.wall.WallStore
import io.reactivex.rxjava3.plugins.RxJavaPlugins

class FlyMacroApp : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // DJI's SDK is packed: this unpacks it, and must run before any other DJI class is used.
        com.cySdkyc.clx.Helper.install(this)
    }

    override fun onCreate() {
        super.onCreate()
        // DJI's widgets do not handle every error, and by default one of those closes the app, even in mid-flight.
        RxJavaPlugins.setErrorHandler { Log.w("FlyMacroApp", "Error nobody handled", it) }
        DjiConnection.start(this)
        DemoMode.start()
        LineStore.start(this)
        InspectionStore.start(this)
        WallStore.start(this)
    }
}
