package dev.folia.domain.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 契约 22 号纯规则层单测：对齐 sonnet `androidPhoneLayout.ts` 的每个断点与常量。
 * 解析/算法层要求 JVM 单测 100% 覆盖（契约 22 号 §七）。
 */
class AndroidLayoutTest {

    @Test
    fun inferDeviceType_phoneAtOrBelow520() {
        assertEquals(DeviceType.PHONE, AndroidLayout.inferDeviceType(320f))
        assertEquals(DeviceType.PHONE, AndroidLayout.inferDeviceType(520f))
    }

    @Test
    fun inferDeviceType_tabletAbove520() {
        assertEquals(DeviceType.TABLET, AndroidLayout.inferDeviceType(520.1f))
        assertEquals(DeviceType.TABLET, AndroidLayout.inferDeviceType(800f))
    }

    @Test
    fun clampUiScale_clampsToRange() {
        assertEquals(AndroidLayout.UI_SCALE_MIN, AndroidLayout.clampUiScale(0))
        assertEquals(AndroidLayout.UI_SCALE_MAX, AndroidLayout.clampUiScale(999))
    }

    @Test
    fun clampUiScale_snapsToStep() {
        assertEquals(86, AndroidLayout.clampUiScale(86))
        // 步进 2（以 60 为基准），半档向上取整：87→88、89→90。
        assertEquals(88, AndroidLayout.clampUiScale(87))
        assertEquals(90, AndroidLayout.clampUiScale(89))
    }

    @Test
    fun resolveUiScale_defaultsByDevice() {
        assertEquals(86, AndroidLayout.resolveUiScale(null, DeviceType.PHONE))
        assertEquals(100, AndroidLayout.resolveUiScale(null, DeviceType.TABLET))
    }

    @Test
    fun resolveUiScale_usesPersistedWhenPresent() {
        assertEquals(72, AndroidLayout.resolveUiScale(72, DeviceType.TABLET))
        assertEquals(AndroidLayout.UI_SCALE_MAX, AndroidLayout.resolveUiScale(500, DeviceType.PHONE))
    }

    @Test
    fun isCompact_onlyPhoneLandscape() {
        assertTrue(AndroidLayout.isCompact(DeviceType.PHONE, landscape = true))
        assertFalse(AndroidLayout.isCompact(DeviceType.PHONE, landscape = false))
        assertFalse(AndroidLayout.isCompact(DeviceType.TABLET, landscape = true))
    }

    @Test
    fun compactScale_offsetsTenWithFloor55() {
        assertEquals(76, AndroidLayout.compactScale(86))
        assertEquals(55, AndroidLayout.compactScale(60))
    }

    @Test
    fun effectiveUiScale_compactForPhoneLandscape() {
        val profile = DeviceProfile(deviceType = DeviceType.PHONE, uiScale = null)
        // phone 默认 86，横屏 compact → 76；竖屏维持 86。
        assertEquals(76, AndroidLayout.effectiveUiScale(profile, 400f, landscape = true))
        assertEquals(86, AndroidLayout.effectiveUiScale(profile, 400f, landscape = false))
    }

    @Test
    fun isRoomy_tabletOrPhoneLandscape() {
        assertTrue(AndroidLayout.isRoomy(DeviceType.TABLET, landscape = false))
        assertTrue(AndroidLayout.isRoomy(DeviceType.PHONE, landscape = true))
        assertFalse(AndroidLayout.isRoomy(DeviceType.PHONE, landscape = false))
    }

    @Test
    fun clampInset_dropsAbnormalValues() {
        assertEquals(0, AndroidLayout.clampInset(-3))
        assertEquals(0, AndroidLayout.clampInset(201))
        assertEquals(48, AndroidLayout.clampInset(48))
    }

    @Test
    fun orientation_storageRoundTrip() {
        // 空值 = 跟随系统（不能回落到竖屏锁定，否则系统自动旋转会被应用压掉）。
        assertEquals(Orientation.AUTO, Orientation.fromStorage(null))
        assertEquals(Orientation.AUTO, Orientation.fromStorage("auto"))
        assertEquals(Orientation.PORTRAIT, Orientation.fromStorage("portrait"))
        assertEquals(Orientation.LANDSCAPE, Orientation.fromStorage("landscape"))
        assertEquals(null, DeviceType.fromStorage(null))
        assertEquals(DeviceType.TABLET, DeviceType.fromStorage("tablet"))
    }
}
