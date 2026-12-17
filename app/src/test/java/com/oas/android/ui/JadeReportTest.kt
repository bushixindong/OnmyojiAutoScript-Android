package com.oas.android.ui

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class JadeReportTest {
    private val empty = "2026-12-16 11:00 · 扫描结束\n已查 1 个账号、2 个角色\n0 个角色有勾协，共 0 个\n"

    @Test fun resultsKeepServerAndAccountTogether() {
        val result = JadeReport.parse("""2026-12-16 11:00 · 扫描结束，部分未完成
已查 2 个账号、6 个角色
2 个角色有勾协，共 4 个
1 个  123****4321  全球国际区 · 甲
3 个  aa***abc  网易-同心一意 · 甲
区服名请核对""")
        assertFalse(result.complete)
        assertEquals(4, result.total)
        assertEquals(6, result.roles)
        assertEquals(2, result.accounts)
        assertEquals(JadeHit("aa***abc", "网易-同心一意", "甲", 3), result.hits.first())
        assertEquals(listOf("区服名请核对"), result.notes)
    }

    @Test fun readsOnlyCurrentPresetAndPicksUpChanges() {
        val dir = Files.createTempDirectory("jade").toFile()
        try {
            val file = dir.resolve("oas-engine/log/jade-scan/配置A.txt")
            file.parentFile.mkdirs()
            file.writeText(empty.replace("扫描结束", "扫描中，结果未完整"))
            assertNull(JadeReport.read(dir, "配置B"))
            assertFalse(JadeReport.read(dir, "配置A")!!.complete)
            file.writeText(empty)
            val report = JadeReport.read(dir, "配置A")!!
            assertTrue(report.complete)
            assertTrue(report.hits.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun incompleteFileIsNotReportedAsZero() {
        JadeReport.parse(empty.replace("0 个角色有勾协，共 0 个", "1 个角色有勾协，共 1 个"))
    }
}
