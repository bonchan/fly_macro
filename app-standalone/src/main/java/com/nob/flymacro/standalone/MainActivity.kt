package com.nob.flymacro.standalone

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nob.flymacro.standalone.dji.DjiConnection
import com.nob.flymacro.standalone.dji.DjiStatus
import com.nob.flymacro.standalone.dji.Registration
import kotlinx.coroutines.launch

/** Shows whether DJI's SDK is registered and what is connected. */
class MainActivity : AppCompatActivity() {

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            show(DjiConnection.status.value)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        if (savedInstanceState == null && !hasPermissions()) {
            requestPermissions.launch(neededPermissions)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                DjiConnection.status.collect(::show)
            }
        }
    }

    private fun show(status: DjiStatus) {
        val registration = when (val state = status.registration) {
            Registration.Starting -> getString(R.string.registration_starting)
            Registration.Registered -> getString(R.string.registration_done)
            is Registration.Failed -> getString(R.string.registration_failed, state.reason)
        }
        findViewById<TextView>(R.id.status).text = listOf(
            getString(R.string.status_registration, registration),
            getString(R.string.status_controller, connectionText(status.controllerConnected)),
            getString(R.string.status_drone, connectionText(status.droneConnected)),
            getString(R.string.status_model, status.droneModel ?: getString(R.string.unknown)),
            getString(
                R.string.status_permissions,
                getString(if (hasPermissions()) R.string.permissions_granted else R.string.permissions_missing),
            ),
        ).joinToString("\n")
    }

    private fun connectionText(connected: Boolean): String =
        getString(if (connected) R.string.connected else R.string.not_connected)

    private fun hasPermissions(): Boolean = neededPermissions.all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private companion object {
        val neededPermissions: Array<String> = buildList {
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            // Android 13 replaced these two, and no longer grants them.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }.toTypedArray()
    }
}
