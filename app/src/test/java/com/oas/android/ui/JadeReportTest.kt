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
        val hit = result.hits.first()
        assertEquals("aa***abc", hit.account)
        assertEquals("网易-同心一意", hit.server)
        assertEquals("甲", hit.name)
        assertEquals(3, hit.items.size)
        assertTrue(hit.items.all { it.kind == JadeKind.UNKNOWN })
        assertEquals(listOf("区服名请核对"), result.notes)
    }

    @Test fun readsOnlyCurrentPresetAndPicksUpChanges() {
        val dir = Files.createTempDirectory("jade").toFile()
        try {
            val file = dir.resolve("oas-engine/log/jade-scan/配置A.txt")
            checkNotNull(file.parentFile).mkdirs()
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

    @Test fun typedItemsHaveIndependentMarksAndKeepTheirIdsWhenRowsMove() {
        val scan = "a".repeat(32)
        val identity = "b".repeat(64)
        val other = "c".repeat(64)
        val header = "2026-12-16 11:00 · 扫描结束\n已查 1 个账号、2 个角色\n2 个角色有勾协，共 3 个\n"
        val first = "2 个  aa***abc  网易-同心一意 · 甲\n"
        val second = "1 个  aa***abc  天籁和音 · 乙\n"
        val original = JadeReport.parse(header + first + second +
            "@jade-v1 $scan\n@jade-row 0 $identity 1:normal,3:realworld\n@jade-row 1 $other 2:unknown\n提示")
        val reordered = JadeReport.parse(header + second + first +
            "@jade-v1 $scan\n@jade-row 0 $other 2:unknown\n@jade-row 1 $identity 1:normal,3:realworld\n提示")
        assertEquals(scan, reordered.scanId)
        assertEquals(original.items, reordered.items)
        assertEquals(listOf("提示"), reordered.notes)
        val copied = reordered.copyText(setOf("$identity:3"))
        assertTrue(copied.contains("普通勾协 · 第 1 张卡 · 待送出"))
        assertTrue(copied.contains("现世勾协 · 第 3 张卡 · 已送出"))
        assertTrue(copied.contains("类型未辨认 · 第 2 张卡 · 待送出"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun incompleteFileIsNotReportedAsZero() {
        JadeReport.parse(empty.replace("0 个角色有勾协，共 0 个", "1 个角色有勾协，共 1 个"))
    }
}
