package com.lin0721.linmusic.core.player

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class EqualizerDeviceKeyTest {

    @Test
    fun `扬声器与有线耳机生成固定 deviceKey`() {
        assertEquals("speaker", buildSystemDeviceKey(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, null, "Phone"))
        assertEquals("wired", buildSystemDeviceKey(AudioDeviceInfo.TYPE_WIRED_HEADSET, null, "Headset"))
        assertEquals("wired", buildSystemDeviceKey(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, null, "Headphones"))
    }

    @Test
    fun `蓝牙设备优先使用地址，缺失时回退产品名`() {
        assertEquals(
            "bt:AA:BB:CC:DD:EE:FF",
            buildSystemDeviceKey(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "AA:BB:CC:DD:EE:FF", "AirPods")
        )
        assertEquals(
            "bt:Sony WH-1000XM5",
            buildSystemDeviceKey(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, null, "Sony WH-1000XM5")
        )
        assertEquals(
            "bt:Sony WH-1000XM5",
            buildSystemDeviceKey(AudioDeviceInfo.TYPE_BLE_HEADSET, "00:00:00:00:00:00", "Sony WH-1000XM5")
        )
        assertEquals(
            "bt:bluetooth",
            buildSystemDeviceKey(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "", "?")
        )
    }

    @Test
    fun `USB 系统输出与 USB 独占生成对应 deviceKey`() {
        assertEquals(
            "usb:FiiO KA13",
            buildSystemDeviceKey(AudioDeviceInfo.TYPE_USB_HEADSET, null, "FiiO KA13")
        )
        assertEquals(
            "usb:usb",
            buildSystemDeviceKey(AudioDeviceInfo.TYPE_USB_DEVICE, null, "")
        )
        assertEquals("usbx:10618:45", buildUsbExclusiveDeviceKey(10618, 45))
    }
}
