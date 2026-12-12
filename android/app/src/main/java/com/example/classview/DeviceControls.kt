package com.example.classview

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.util.Log

class DeviceControls(private val context: Context) {
    private val dpm: DevicePolicyManager =
        context.getSystemService(DevicePolicyManager::class.java)
    private val admin = ComponentName(context, AdminReceiver::class.java)

    fun isDeviceOwner(): Boolean = dpm.isDeviceOwnerApp(context.packageName)

    fun allowLockTask(): Boolean {
        if (!isDeviceOwner()) return false
        dpm.setLockTaskPackages(admin, arrayOf(context.packageName))
        return true
    }

    fun setFocusMode(enabled: Boolean): Boolean {
        if (!isDeviceOwner()) {
            Log.w(TAG, "Ignoring Focus mode=$enabled: app is not device owner")
            return false
        }
        val unchained = dpm.setPackagesSuspended(admin, DISTRACTING_PACKAGES, enabled)
        Log.i(TAG, "Focus mode=$enabled applied; unsuspended=${unchained.contentToString()}")
        return true
    }

    fun apply(activity: Activity, cmd: Command) {
        when (cmd) {
            Command.LOCK -> {
                allowLockTask()
                runCatching { activity.startLockTask() }
                    .onFailure { Log.w(TAG, "startLockTask failed: ${it.message}") }
            }
            Command.UNLOCK -> {
                runCatching { activity.stopLockTask() }
                    .onFailure { Log.w(TAG, "stopLockTask failed: ${it.message}") }
            }
            Command.FOCUS_ON -> setFocusMode(true)
            Command.FOCUS_OFF -> setFocusMode(false)
        }
    }

    companion object {
        private const val TAG = "DeviceControls"
        val DISTRACTING_PACKAGES = arrayOf(
            "com.android.chrome",
            "com.google.android.youtube",
        )
    }
}
