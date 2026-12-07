package com.oas.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class RuntimeUpdaterTest {
    private val shaA = "c6799df710856f5f375c87b9caf885965253812bc5ea9199428439136883e97f"
    private val shaB = "4767bf3dc3086f5f375c87b9caf885965253812bc5ea9199428439136883e97f"

    @Test
    fun manifestMustMatchArchiveShaAndContainNonEmptyTasks() {
        assertTrue(RuntimeUpdater.isManifestArchiveShaMatched(shaA, shaA))
        assertTrue(RuntimeUpdater.isManifestArchiveShaMatched(shaA.uppercase(), shaA))
        assertFalse(RuntimeUpdater.isManifestArchiveShaMatched(shaB, shaA))
        assertFalse(RuntimeUpdater.isManifestArchiveShaMatched("", shaA))
        assertFalse(RuntimeUpdater.isManifestArchiveShaMatched("not-a-sha", shaA))
        assertFalse(RuntimeUpdater.isManifestArchiveShaMatched(null, shaA))

        assertTrue(RuntimeUpdater.isValidManifestMeta(shaA, shaA, listOf("Orochi", "DailyTrifles")))
        assertFalse(RuntimeUpdater.isValidManifestMeta(shaA, shaA, emptyList()))
        assertFalse(RuntimeUpdater.isValidManifestMeta(shaA, shaA, listOf("  ", "")))
        assertFalse(RuntimeUpdater.isValidManifestMeta(shaA, shaA, listOf("Orochi", 42)))
        assertFalse(RuntimeUpdater.isValidManifestMeta(shaA, shaA, listOf("Orochi", null)))
        assertFalse(RuntimeUpdater.isValidManifestMeta(shaA, shaA, listOf("Orochi", " ")))
        assertFalse(RuntimeUpdater.isValidManifestMeta(shaB, shaA, listOf("Orochi")))
    }

    @Test
    fun downgradeProtectionAppliesToRemoteSourcesAndAllowsLanDebug() {
        assertTrue(RuntimeUpdater.shouldProtectAgainstDowngrade(RuntimeUpdater.FALLBACK_MANIFEST_URL, autoSwitchedToFallback = false))
        assertTrue(RuntimeUpdater.shouldProtectAgainstDowngrade("https://gitcode.com/kongdr418/oasa-releases/releases/download/latest/update.json", autoSwitchedToFallback = false))
        assertTrue(RuntimeUpdater.shouldProtectAgainstDowngrade("https://file-cdn.gitcode.com/11492580/releases/abc/update.json", autoSwitchedToFallback = false))
        assertTrue(RuntimeUpdater.shouldProtectAgainstDowngrade(RuntimeUpdater.DEFAULT_MANIFEST_URL, autoSwitchedToFallback = true))
        assertTrue(RuntimeUpdater.shouldProtectAgainstDowngrade(RuntimeUpdater.DEFAULT_MANIFEST_URL, autoSwitchedToFallback = false))
        assertFalse(RuntimeUpdater.shouldProtectAgainstDowngrade("http://192.168.1.10:8766/update/update.json", autoSwitchedToFallback = false))
        assertFalse(RuntimeUpdater.shouldProtectAgainstDowngrade("http://127.0.0.1:8766/update/update.json", autoSwitchedToFallback = false))
        assertFalse(RuntimeUpdater.isFallbackSiteUrl("https://gitcode.com.evil.com/kongdr418/oasa-releases/releases/download/latest/update.json"))
    }

    @Test
    fun versionComparisonPreventsDowngradeAndRejectsLegacyTimestampOverSemver() {
        // 语义版本正常递增与防降级
        assertTrue(RuntimeUpdater.isAcceptableRuntimeVersion("1.0.6.2", "1.0.6.3", protectDowngrade = true))
        assertFalse(RuntimeUpdater.isAcceptableRuntimeVersion("1.0.6.3", "1.0.6.3", protectDowngrade = true))
        assertFalse(RuntimeUpdater.isAcceptableRuntimeVersion("1.0.6.3", "1.0.6.2", protectDowngrade = true))
        assertFalse(RuntimeUpdater.isAcceptableRuntimeVersion("1.0.6.3 (内置)", "1.0.6.3", protectDowngrade = true))
        assertTrue(RuntimeUpdater.isAcceptableRuntimeVersion("1.0.6.3 (内置)", "1.0.6.4", protectDowngrade = true))
        assertTrue(RuntimeUpdater.isAcceptableRuntimeVersion("内置 (1.0.6.2)", "1.0.6.3", protectDowngrade = true))
        assertFalse(RuntimeUpdater.isAcceptableRuntimeVersion("1.0.6.3", "unknown", protectDowngrade = true))

        // 严禁旧时间戳版本 (2026.xx.xx.xxxx) 覆盖现代语义版本，但允许旧时间戳迁移到新语义版本
        assertFalse(RuntimeUpdater.isAcceptableRuntimeVersion("1.0.6.3", "2026.12.07.2301", protectDowngrade = true))
        assertFalse(RuntimeUpdater.isAcceptableRuntimeVersion("1.0.6.3", "2026.12.07.2301", protectDowngrade = false))
        assertTrue(RuntimeUpdater.isAcceptableRuntimeVersion("2026.12.07.2301", "1.0.6.3", protectDowngrade = true))

        // 局域网调试源允许同版本不同 SHA 覆盖，但仍禁止版本倒退
        assertTrue(RuntimeUpdater.isAcceptableRuntimeVersion("1.0.6.3", "1.0.6.3", protectDowngrade = false))
        assertFalse(RuntimeUpdater.isAcceptableRuntimeVersion("1.0.6.3", "1.0.6.2", protectDowngrade = false))
    }

    @Test
    fun slowPrimaryFallsBackThenRetriesPrimaryWithoutSlowAbortWhenFallbackFails() {
        val calls = mutableListOf<String>()
        var retryReason = ""
        val usedFallback = RuntimeUpdater.executeDownloadWithFallback(
            canFallback = true,
            tryPrimary = { abortOnSlow ->
                calls += "primary(abortOnSlow=$abortOnSlow)"
                if(abortOnSlow) throw RuntimeUpdater.SlowDownloadException("主源下载过慢（18 KB/s）")
            },
            tryFallback = {
                calls += "fallback"
                throw SecurityException("脚本包 SHA-256 校验失败")
            },
            onSwitchingToFallback = { calls += "switch" },
            onRetryingPrimary = { reason ->
                retryReason = reason
                calls += "retry"
            }
        )
        assertFalse(usedFallback)
        assertEquals(listOf("primary(abortOnSlow=true)", "switch", "fallback", "retry", "primary(abortOnSlow=false)"), calls)
        assertTrue(retryReason.contains("SHA-256"))
    }

    @Test
    fun primaryFailureAndFallbackFailurePreservesBothReasons() {
        try {
            RuntimeUpdater.executeDownloadWithFallback(
                canFallback = true,
                tryPrimary = { throw IOException("GitHub connect timed out") },
                tryFallback = { throw IOException("kongdr.bbs0.cc connection reset") },
                onSwitchingToFallback = {},
                onRetryingPrimary = { fail("Non-slow failure should not retry primary") }
            )
            fail("Expected exception")
        } catch(e: IllegalStateException) {
            val msg = e.message.orEmpty()
            assertTrue(msg.contains("GitHub connect timed out"))
            assertTrue(msg.contains("kongdr.bbs0.cc connection reset"))
        }
    }

    @Test
    fun slowPrimaryFallbackFailureAndRetryFailurePreservesBothReasons() {
        try {
            RuntimeUpdater.executeDownloadWithFallback(
                canFallback = true,
                tryPrimary = { abortOnSlow ->
                    if(abortOnSlow) throw RuntimeUpdater.SlowDownloadException("主源下载过慢（15 KB/s）")
                    else throw IOException("primary reset during retry")
                },
                tryFallback = { throw IOException("fallback 502") },
                onSwitchingToFallback = {},
                onRetryingPrimary = {}
            )
            fail("Expected exception")
        } catch(e: IllegalStateException) {
            val msg = e.message.orEmpty()
            assertTrue(msg.contains("fallback 502"))
            assertTrue(msg.contains("primary reset during retry"))
        }
    }
}
