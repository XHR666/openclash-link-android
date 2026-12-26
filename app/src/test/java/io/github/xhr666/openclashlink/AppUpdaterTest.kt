package io.github.xhr666.openclashlink

import io.github.xhr666.openclashlink.data.AppUpdater
import io.github.xhr666.openclashlink.data.ModeSwitchTask
import io.github.xhr666.openclashlink.data.UpdateChannel
import org.junit.Assert.*
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun semverCompareHandlesAlphaBetaAndStable() {
        assertTrue(AppUpdater.isNewer("v3.0.0-alpha4", "3.0.0-alpha3"))
        assertTrue(AppUpdater.isNewer("v3.0.0-beta1", "3.0.0-alpha9"))
        assertTrue(AppUpdater.isNewer("v3.0.0", "3.0.0-alpha5"))
        assertTrue(AppUpdater.isNewer("v2.0.1-beta10", "2.0.1-beta9"))
        assertFalse(AppUpdater.isNewer("v3.0.0-alpha4", "3.0.0-alpha5"))
        assertFalse(AppUpdater.isNewer("v3.0.0-alpha5", "3.0.0-alpha5"))
        assertEquals(0, AppUpdater.compareVersions("v3.0.0", "3.0.0"))
    }

    @Test
    fun selectLatestRespectsStableVsPreReleaseChannel() {
        val preOnlyJson = """
            [
              {
                "tag_name": "v3.0.0-alpha4",
                "name": "3.0.0 Alpha 4",
                "body": "FEC support",
                "prerelease": true,
                "draft": false,
                "published_at": "2026-12-24T00:00:00Z",
                "html_url": "https://github.com/XHR666/openclash-link-android/releases/tag/v3.0.0-alpha4",
                "assets": [
                  {"name": "OpenClashLink-3.0.0-alpha4-release.apk", "browser_download_url": "https://example.com/a4.apk", "size": 7000000},
                  {"name": "OpenClashLink-3.0.0-alpha4-SHA256SUMS.txt", "browser_download_url": "https://example.com/a4.sha256", "size": 100}
                ]
              },
              {
                "tag_name": "v3.0.0-alpha3",
                "name": "3.0.0 Alpha 3",
                "prerelease": true,
                "draft": false,
                "assets": [
                  {"name": "OpenClashLink-3.0.0-alpha3-release.apk", "browser_download_url": "https://example.com/a3.apk", "size": 6900000}
                ]
              }
            ]
        """.trimIndent()

        assertNull(AppUpdater.selectLatestRelease(preOnlyJson, UpdateChannel.STABLE))
        val pre = AppUpdater.selectLatestRelease(preOnlyJson, UpdateChannel.PRE_RELEASE)
        assertNotNull(pre)
        assertEquals("v3.0.0-alpha4", pre!!.tagName)
        assertEquals("https://example.com/a4.sha256", pre.sha256Url)
        assertTrue(pre.preRelease)

        val mixedJson = """
            [
              {
                "tag_name": "v3.0.1-alpha1",
                "name": "3.0.1 Alpha 1",
                "prerelease": true,
                "draft": false,
                "assets": [{"name": "app-release.apk", "browser_download_url": "https://example.com/301a1.apk", "size": 7200000}]
              },
              {
                "tag_name": "v3.0.0",
                "name": "3.0.0 Stable",
                "prerelease": false,
                "draft": false,
                "assets": [
                  {"name": "app-debug.apk", "browser_download_url": "https://example.com/dbg.apk", "size": 9000000},
                  {"name": "OpenClashLink-3.0.0-release.apk", "browser_download_url": "https://example.com/rel.apk", "size": 7100000}
                ]
              },
              {
                "tag_name": "v4.0.0",
                "name": "Draft",
                "prerelease": false,
                "draft": true,
                "assets": [{"name": "draft.apk", "browser_download_url": "https://example.com/d.apk", "size": 100}]
              }
            ]
        """.trimIndent()

        val stable = AppUpdater.selectLatestRelease(mixedJson, UpdateChannel.STABLE)
        assertNotNull(stable)
        assertEquals("v3.0.0", stable!!.tagName)
        assertEquals("OpenClashLink-3.0.0-release.apk", stable.apkName)
        assertFalse(stable.preRelease)

        val latestPre = AppUpdater.selectLatestRelease(mixedJson, UpdateChannel.PRE_RELEASE)
        assertEquals("v3.0.1-alpha1", latestPre!!.tagName)
    }

    @Test
    fun parseExpectedSha256MatchesTargetFile() {
        val h1 = "a".repeat(64)
        val h2 = "b".repeat(64)
        val txt = "$h1  evil-OpenClashLink-3.0.0-alpha5-release.apk\n$h2  OpenClashLink-3.0.0-alpha5-release.apk\n"
        assertEquals(h2, AppUpdater.parseExpectedSha256(txt, "OpenClashLink-3.0.0-alpha5-release.apk"))
        assertEquals("", AppUpdater.parseExpectedSha256(txt, "nonexistent.apk"))
        // Bare single-line 64-hex .sha256 file also supported
        assertEquals(h2, AppUpdater.parseExpectedSha256("  $h2\n", "OpenClashLink-3.0.0-alpha5-release.apk"))
        assertTrue(AppUpdater.isAllowedHttpsUrl("https://github.com/XHR666/openclash-link-android/releases/download/v1/app.apk"))
        assertTrue(AppUpdater.isAllowedHttpsUrl("https://release-assets.githubusercontent.com/github-production-release-asset/123"))
        assertFalse(AppUpdater.isAllowedHttpsUrl("http://github.com/XHR666/openclash-link-android/releases/download/v1/app.apk"))
        assertFalse(AppUpdater.isAllowedHttpsUrl("https://evil.example.com/app.apk"))
        assertFalse(AppUpdater.isAllowedHttpsUrl("https://user@github.com/app.apk"))
    }

    @Test
    fun defaultUpdateChannelMatchesVersionType() {
        assertEquals("prerelease", io.github.xhr666.openclashlink.ui.theme.AppPrefs.defaultUpdateChannelForVersion("3.0.0-alpha8"))
        assertEquals("prerelease", io.github.xhr666.openclashlink.ui.theme.AppPrefs.defaultUpdateChannelForVersion("3.0.0-beta1"))
        assertEquals("prerelease", io.github.xhr666.openclashlink.ui.theme.AppPrefs.defaultUpdateChannelForVersion("3.0.0-rc2"))
        assertEquals("stable", io.github.xhr666.openclashlink.ui.theme.AppPrefs.defaultUpdateChannelForVersion("3.0.0"))
        assertEquals("stable", io.github.xhr666.openclashlink.ui.theme.AppPrefs.defaultUpdateChannelForVersion(""))
    }

    @Test
    fun modeSwitchTaskAwaitingRollbackIsDoneAndFlagged() {
        val t = ModeSwitchTask(state = "blocked_awaiting_rollback", from = "awg", to = "hy2", progress = 100)
        assertTrue(t.awaitingRollback)
        assertTrue(t.isDone)
        assertFalse(t.isRunning)
    }
}
