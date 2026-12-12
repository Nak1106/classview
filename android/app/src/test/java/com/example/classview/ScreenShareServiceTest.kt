package com.example.classview

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenShareServiceTest {
    @Test
    fun serviceManifestDeclaresMediaProjectionForegroundType() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getServiceInfo(
            ComponentName(context, ScreenShareService::class.java),
            0,
        )

        assertFalse(info.exported)
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            info.foregroundServiceType,
        )
    }

    @Test
    fun startWithoutConsentDataStopsServiceSafely() {
        val controller = Robolectric.buildService(ScreenShareService::class.java)
        val service = controller.create().startCommand(0, 0).get()

        assertTrue(shadowOf(service).isStoppedBySelf)
        assertFalse(ScreenShareService.isSharing.value)
    }

    @Test
    fun bitmapToJpegProducesValidJpegBytes() {
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
        }
        val bytes = bitmap.toJpeg(50)
        bitmap.recycle()

        assertTrue(bytes.size > 4)
        assertEquals(0xFF.toByte(), bytes[0])
        assertEquals(0xD8.toByte(), bytes[1])
    }
}
