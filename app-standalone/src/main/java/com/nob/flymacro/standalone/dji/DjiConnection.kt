package com.nob.flymacro.standalone.dji

import android.content.Context
import android.util.Log
import dji.sdk.keyvalue.key.DJIKeyInfo
import dji.sdk.keyvalue.key.FlightControllerKey
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.key.ProductKey
import dji.sdk.keyvalue.key.RemoteControllerKey
import dji.sdk.keyvalue.value.product.ProductType
import dji.v5.common.error.IDJIError
import dji.v5.common.register.DJISDKInitEvent
import dji.v5.manager.KeyManager
import dji.v5.manager.SDKManager
import dji.v5.manager.interfaces.SDKManagerCallback
import dji.v5.network.DJINetworkManager
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Starts DJI's SDK, registers the app with DJI and reports what is connected. */
object DjiConnection {
    private const val TAG = "DjiConnection"

    private val _status = MutableStateFlow(DjiStatus())
    val status: StateFlow<DjiStatus> = _status.asStateFlow()

    private val listening = AtomicBoolean(false)

    @Volatile
    private var initialized = false

    /** Call once, when the app starts. */
    fun start(context: Context) {
        SDKManager.getInstance().init(context, sdkCallback)

        // DJI needs internet the first time an app registers, so try again when it comes back.
        DJINetworkManager.getInstance().addNetworkStatusListener { available ->
            if (available && initialized && !SDKManager.getInstance().isRegistered) {
                SDKManager.getInstance().registerApp()
            }
        }
    }

    private val sdkCallback = object : SDKManagerCallback {
        override fun onInitProcess(event: DJISDKInitEvent, totalProcess: Int) {
            Log.i(TAG, "SDK start-up: $event")
            if (event == DJISDKInitEvent.INITIALIZE_COMPLETE) {
                initialized = true
                SDKManager.getInstance().registerApp()
            }
        }

        override fun onRegisterSuccess() {
            Log.i(TAG, "Registered with DJI")
            _status.update { it.copy(registration = Registration.Registered) }
            listenForDevices()
        }

        override fun onRegisterFailure(error: IDJIError) {
            Log.e(TAG, "DJI registration failed: $error")
            val reason = error.description()?.takeIf { it.isNotBlank() } ?: error.errorCode()
            _status.update { it.copy(registration = Registration.Failed(reason)) }
        }

        override fun onProductConnect(productId: Int) {
            Log.i(TAG, "Product connected: $productId")
        }

        override fun onProductDisconnect(productId: Int) {
            Log.i(TAG, "Product disconnected: $productId")
        }

        override fun onProductChanged(productId: Int) {
            Log.i(TAG, "Product changed: $productId")
        }

        override fun onDatabaseDownloadProgress(current: Long, total: Long) = Unit
    }

    private fun listenForDevices() {
        if (listening.getAndSet(true)) return

        listen(RemoteControllerKey.KeyConnection) { connected ->
            _status.update { it.copy(controllerConnected = connected == true) }
        }
        listen(FlightControllerKey.KeyConnection) { connected ->
            _status.update { it.copy(droneConnected = connected == true) }
        }
        listen(FlightControllerKey.KeyIsFlying) { flying ->
            _status.update { it.copy(flying = flying == true) }
        }
        listen(ProductKey.KeyProductType) { type ->
            val model = type?.takeIf { it != ProductType.UNRECOGNIZED }?.name
            _status.update { it.copy(droneModel = model) }
        }
    }

    private fun <T> listen(key: DJIKeyInfo<T>, onChange: (T?) -> Unit) {
        // "true" also reports the current value, for devices that were connected before this call.
        KeyManager.getInstance().listen(KeyTools.createKey(key), this, true) { _, newValue -> onChange(newValue) }
    }
}
