package com.example.classview

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceControlsTest {
    @Test
    fun manifestRegistersAdminReceiverWithBindDeviceAdminPermission() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val admin = ComponentName(context, AdminReceiver::class.java)
        val info = pm.getReceiverInfo(admin, 0)

        assertTrue(info.exported)
        assertTrue(info.permission == android.Manifest.permission.BIND_DEVICE_ADMIN)

        val resolved = pm.queryBroadcastReceivers(
            Intent("android.app.action.DEVICE_ADMIN_ENABLED").setPackage(context.packageName),
            0,
        )
        assertTrue(resolved.any { it.activityInfo.name == AdminReceiver::class.java.name })
    }

    @Test
    fun nonDeviceOwnerFailsSafelyWithoutCrashing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controls = DeviceControls(context)

        assertFalse(controls.isDeviceOwner())
        assertFalse(controls.allowLockTask())
        assertFalse(controls.setFocusMode(true))
    }

    @Test
    fun deviceOwnerAllowsLockTaskAndSuspendsDistractingPackages() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        val admin = ComponentName(context, AdminReceiver::class.java)
        shadowOf(dpm).setDeviceOwner(admin)

        val controls = DeviceControls(context)
        assertTrue(controls.isDeviceOwner())
        assertTrue(controls.allowLockTask())
        assertArrayEquals(arrayOf(context.packageName), dpm.getLockTaskPackages(admin))

        assertTrue(controls.setFocusMode(true))
        assertTrue(controls.setFocusMode(false))
    }
}
