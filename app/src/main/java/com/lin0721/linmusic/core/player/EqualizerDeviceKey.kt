package com.lin0721.linmusic.core.player

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.player.usb.UsbAudioDeviceManager

internal const val DEVICE_KEY_SPEAKER = "speaker"
internal const val DEVICE_KEY_WIRED = "wired"

internal fun buildUsbExclusiveDeviceKey(vendorId: Int, productId: Int): String =
    "usbx:$vendorId:$productId"

// 根据系统音频设备类型与属性生成跨重连稳定的 deviceKey
internal fun buildSystemDeviceKey(
    type: Int,
    address: String?,
    productName: String?
): String = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> DEVICE_KEY_SPEAKER
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> DEVICE_KEY_WIRED
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> {
        val cleanAddr = address?.trim()?.takeIf { it.isNotEmpty() && it != "00:00:00:00:00:00" }
        if (cleanAddr != null) {
            "bt:$cleanAddr"
        } else {
            val cleanName = productName?.trim()?.takeIf { it.isNotEmpty() && it != "?" }
            "bt:${cleanName ?: "bluetooth"}"
        }
    }
    AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_DEVICE -> {
        val cleanName = productName?.trim()?.takeIf { it.isNotEmpty() && it != "?" }
        "usb:${cleanName ?: "usb"}"
    }
    else -> "other:$type"
}

internal fun resolveCurrentEqualizerDevice(
    audioManager: AudioManager?,
    usbAudio: UsbAudioDeviceManager?,
    preferredDeviceId: Int?
): Pair<String?, String?> {
    val usbDesc = usbAudio?.activeUsbDeviceDescriptor()
    if (usbDesc != null) {
        val (vendorId, productId, productName) = usbDesc
        val key = buildUsbExclusiveDeviceKey(vendorId, productId)
        val name = productName?.trim()?.takeIf { it.isNotEmpty() && it != "?" }
            ?: AppI18n.current.player.audio.outputDeviceUsbAudio
        return key to name
    }

    val device = resolveCurrentMediaOutputDevice(audioManager, preferredDeviceId) ?: return null to null
    val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) device.address else null
    val productName = device.productName?.toString()
    val key = buildSystemDeviceKey(device.type, address, productName)
    val displayName = formatOutputDeviceLabel(device)
    return key to displayName
}
