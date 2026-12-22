package com.nob.flymacro.standalone

import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.materialswitch.MaterialSwitch
import com.nob.flymacro.standalone.controller.SideButton
import com.nob.flymacro.standalone.demo.DemoMode
import com.nob.flymacro.standalone.dji.DjiConnection
import kotlinx.coroutines.flow.combine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/** Demo mode and checks for development. Opened with ten taps on the title of the first screen. */
class HiddenSettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_hidden_settings)
        padForSystemBars(findViewById(R.id.hidden_settings))
        findViewById<TextView>(R.id.build_time).text = getString(
            R.string.built_at,
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(BuildConfig.BUILD_TIME)),
        )

        val hasSideButtons = SideButton.existOn(Build.MODEL)
        findViewById<TextView>(R.id.controller_model).text = getString(
            R.string.controller_model,
            Build.MODEL,
            getString(if (hasSideButtons) R.string.side_buttons_yes else R.string.side_buttons_no),
        )

        val demoSwitch = findViewById<MaterialSwitch>(R.id.demo_switch)
        demoSwitch.setOnClickListener {
            if (demoSwitch.isChecked) demoSwitch.isChecked = DemoMode.enter() else DemoMode.exit()
        }
        findViewById<MaterialSwitch>(R.id.right_camera_fails).apply {
            isChecked = DemoMode.rightCameraFails
            setOnCheckedChangeListener { _, fails -> DemoMode.rightCameraFails = fails }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                DjiConnection.status.combine(DemoMode.drone) { status, demo -> status.droneConnected to (demo != null) }
                    .collect { (droneConnected, demoIsOn) ->
                        demoSwitch.isChecked = demoIsOn
                        demoSwitch.isEnabled = !droneConnected
                        findViewById<TextView>(R.id.demo_explanation)
                            .setText(if (droneConnected) R.string.demo_not_available else R.string.demo_explanation)
                    }
            }
        }
    }

    /** Shows which button was pressed, to check the L and R buttons of a controller. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val name = SideButton.of(event.keyCode)?.name ?: getString(R.string.other_button)
            findViewById<TextView>(R.id.last_button).text =
                getString(R.string.last_button, name, KeyEvent.keyCodeToString(event.keyCode))
        }
        return super.dispatchKeyEvent(event)
    }
}
