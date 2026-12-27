package com.ziadev.wikwok

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.ziadev.wikwok.media.CacheManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WikwokManifestAndPolicyTest {

    @Test
    fun `manifest contains zero network permissions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertFalse("INTERNET permission must NOT be present!", perms.contains("android.permission.INTERNET"))
        assertFalse("ACCESS_NETWORK_STATE permission must NOT be present!", perms.contains("android.permission.ACCESS_NETWORK_STATE"))
        assertFalse("ACCESS_WIFI_STATE permission must NOT be present!", perms.contains("android.permission.ACCESS_WIFI_STATE"))
    }

    @Test
    fun `app name matches wikwok in english and arabic locales`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("wikwok", context.getString(R.string.app_name))

        val arConfig = Configuration(context.resources.configuration).apply {
            setLocale(Locale("ar"))
        }
        val arCtx = context.createConfigurationContext(arConfig)
        assertEquals("wikwok", arCtx.getString(R.string.app_name))
        assertTrue(arCtx.getString(R.string.home_hero_title).isNotBlank())
        assertTrue(arCtx.getString(R.string.packs_export_to_wa).isNotBlank())
    }

    @Test
    fun `cache sweeper deletes temporary encode files`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tmpDir = CacheManager.tempDir(context)
        val dummy = File(tmpDir, "temp_encode.webp").apply { writeBytes(ByteArray(4096) { 7 }) }
        assertTrue(dummy.exists())

        val freed = CacheManager.sweepTempCache(context)
        assertTrue("Expected freed bytes >= 4096, got $freed", freed >= 4096L)
        assertFalse(dummy.exists())
    }
}
