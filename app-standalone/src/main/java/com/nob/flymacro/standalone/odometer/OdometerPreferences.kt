package com.nob.flymacro.standalone.odometer

import android.content.Context
import androidx.core.content.edit
import com.nob.flymacro.core.odometer.OdometerConfig

/** Keeps the odometer's only config when the app closes. Demo mode and a real drone share it. */
class OdometerPreferences(context: Context) {
    private val saved = context.applicationContext.getSharedPreferences("odometer", Context.MODE_PRIVATE)

    var config: OdometerConfig = OdometerConfig.of(saved.getString(CONFIG, null))
        set(config) {
            field = config
            saved.edit { putString(CONFIG, config.toText()) }
        }

    private companion object {
        const val CONFIG = "config"
    }
}
