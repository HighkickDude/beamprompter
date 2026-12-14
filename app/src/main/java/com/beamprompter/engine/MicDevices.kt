package com.beamprompter.engine

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

data class MicOption(val id: Int, val label: String, val isBluetooth: Boolean)

/** Lists the microphones Android can record from, and follows them being plugged in or out. */
class MicDevices(context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun list(): List<MicOption> = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        .filter { it.isSource && it.type !in IGNORED }
        .map { MicOption(it.id, labelFor(it), it.isBluetooth()) }
        .distinctBy { it.label to it.id }

    /** Whether this device offers the Raw (unprocessed) capture path; not every device does. */
    val supportsUnprocessed: Boolean
        get() = audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"

    fun find(id: Int): AudioDeviceInfo? =
        if (id == 0) null else audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == id }

    fun watch(onChange: () -> Unit): AudioDeviceCallback {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = onChange()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = onChange()
        }
        audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        return callback
    }

    fun unwatch(callback: AudioDeviceCallback) = audioManager.unregisterAudioDeviceCallback(callback)

    private fun labelFor(d: AudioDeviceInfo): String {
        val product = d.productName?.toString()?.takeIf { it.isNotBlank() && it != Build.MODEL }
        val address = d.address?.takeIf { it.isNotBlank() && !it.contains(":") }
        return when (d.type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC ->
                "Built-in mic" + (address?.let { " ($it)" } ?: "")
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY ->
                "USB: ${product ?: "microphone"}"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Headset jack mic"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth: ${product ?: "headset"}"
            TYPE_BLE_HEADSET -> "Bluetooth LE: ${product ?: "headset"}"
            else -> product ?: "Input ${d.id}"
        }
    }

    companion object {
        // AudioDeviceInfo.TYPE_BLE_HEADSET (API 31), written out so older SDK checks stay simple.
        const val TYPE_BLE_HEADSET = 26

        private val IGNORED = setOf(
            AudioDeviceInfo.TYPE_TELEPHONY,
            AudioDeviceInfo.TYPE_REMOTE_SUBMIX,
            AudioDeviceInfo.TYPE_FM_TUNER,
            AudioDeviceInfo.TYPE_TV_TUNER,
            29 // TYPE_ECHO_REFERENCE
        )

        fun AudioDeviceInfo.isBluetooth() = type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || type == TYPE_BLE_HEADSET
    }
}
