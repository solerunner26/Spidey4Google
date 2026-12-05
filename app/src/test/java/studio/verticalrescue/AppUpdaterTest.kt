package studio.verticalrescue

import org.junit.Assert.*
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun parseFinalVersionRejectsPrereleasesAndComparesSemVer() {
        assertNull(AppUpdater.parseFinalVersion("v2.0-beta"))
        assertNull(AppUpdater.parseFinalVersion("3.1.0-rc1"))
        assertNull(AppUpdater.parseFinalVersion("invalid"))
        assertNull(AppUpdater.parseFinalVersion(""))

        val v30 = AppUpdater.parseFinalVersion("v3.0")
        val v310 = AppUpdater.parseFinalVersion("v3.1.0")
        val v320 = AppUpdater.parseFinalVersion("3.2.0")
        assertNotNull(v30)
        assertNotNull(v310)
        assertNotNull(v320)
        assertEquals("3.0.0", v30.toString())
        assertEquals("3.1.0", v310.toString())
        assertTrue(v310!! > v30!!)
        assertTrue(v320!! > v310)
    }

    @Test
    fun parseLatestFinalReleaseIgnoresDraftsPrereleasesAndPrefersReleaseApk() {
        val sampleJson = """
        [
          {
            "tag_name": "v4.0.0-beta1",
            "name": "Beta 4",
            "draft": false,
            "prerelease": true,
            "assets": [
              {"name": "VerticalRescue-v4.0.0-beta1-release.apk", "browser_download_url": "https://example.com/b4.apk", "size": 10000000}
            ]
          },
          {
            "tag_name": "v3.5.0",
            "name": "Draft 3.5",
            "draft": true,
            "prerelease": false,
            "assets": [
              {"name": "VerticalRescue-v3.5.0-release.apk", "browser_download_url": "https://example.com/d35.apk", "size": 10000000}
            ]
          },
          {
            "tag_name": "v3.1.0",
            "name": "Vertical Rescue 3.1.0",
            "body": "Final release notes",
            "draft": false,
            "prerelease": false,
            "assets": [
              {"name": "app-debug.apk", "browser_download_url": "https://example.com/debug.apk", "size": 9500000},
              {"name": "VerticalRescue-v3.1.0-Pixel10Pro-release.apk", "browser_download_url": "https://example.com/release.apk", "size": 9600000}
            ]
          },
          {
            "tag_name": "v3.0",
            "name": "v3.0",
            "draft": false,
            "prerelease": false,
            "assets": [
              {"name": "app-debug.apk", "browser_download_url": "https://example.com/v30.apk", "size": 9000000}
            ]
          }
        ]
        """.trimIndent()

        val latest = AppUpdater.parseLatestFinalRelease(sampleJson)
        assertNotNull(latest)
        assertEquals("v3.1.0", latest!!.tagName)
        assertEquals(AppUpdater.SemVer(3, 1, 0), latest.version)
        assertEquals("VerticalRescue-v3.1.0-Pixel10Pro-release.apk", latest.apkName)
        assertEquals("https://example.com/release.apk", latest.apkUrl)
    }
}
