package com.kkubunge.planlog

import com.kkubunge.planlog.update.AppUpdater
import com.kkubunge.planlog.update.RemoteVersionInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun newerVersionCodeIsDetected() {
        val remote = RemoteVersionInfo(
            versionCode = 105,
            versionName = "1.0.5",
            buildId = "abc1234",
            apkUrl = "https://example.com/app.apk",
        )
        assertTrue(AppUpdater.isNewerVersion(104, "def5678", remote))
        assertFalse(AppUpdater.isNewerVersion(105, "abc1234", remote))
        assertTrue(AppUpdater.isNewerVersion(105, "oldsha1", remote))
        assertFalse(AppUpdater.isNewerVersion(105, "local", remote))
    }
}
