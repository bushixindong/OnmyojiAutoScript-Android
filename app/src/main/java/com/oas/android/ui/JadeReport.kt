package com.oas.android.ui

import java.io.File
import java.util.UUID

internal enum class JadeKind(val label: String) {
    NORMAL("普通勾协"), REALWORLD("现世勾协"), UNKNOWN("类型未辨认")
}

internal data class JadeItem(val id: String, val slot: Int?, val kind: JadeKind) {
    val label get() = slot?.let { "${kind.label} · 第 ${it} 张卡" } ?: kind.label
}

internal data class JadeHit(
    val account: String, val server: String, val name: String, val count: Int,
    val items: List<JadeItem>
)

internal data class JadeReport(
    val started: String,
    val state: String,
    val accounts: Int,
    val roles: Int,
    val total: Int,
    val hits: List<JadeHit>,
    val notes: List<String>,
    val scanId: String
) {
    val complete get() = state == "扫描结束"
    val items get() = hits.flatMap { it.items }

    fun copyText(sent: Set<String>) = buildString {
        appendLine("$started · $state")
        appendLine("已查 $accounts 个账号、$roles 个角色")
        appendLine("${hits.size} 个角色有勾协，共 $total 个")
        for (hit in hits) {
            appendLine("${hit.account}  ${hit.server} · ${hit.name}")
            for (item in hit.items) {
                val status = if (item.id in sent) "已送出" else "待送出"
                appendLine("  ${item.label} · $status")
            }
        }
        notes.forEach { appendLine(it) }
    }.trimEnd()

    companion object {
        // The engine replaces this UTF-8 file atomically after each scanned role.
        fun read(filesDir: File, preset: String): JadeReport? {
            if (preset.isBlank() || File(preset).name != preset) return null
            val file = File(filesDir, "oas-engine/log/jade-scan/$preset.txt")
            return if (file.isFile) parse(file.readText()) else null
        }

        private val coverage = Regex("""已查 (\d+) 个账号、(\d+) 个角色""")
        private val summary = Regex("""(\d+) 个角色有勾协，共 (\d+) 个""")
        private val row = Regex("""(\d+) 个  (.+?)  (.+?) · (.+)""")
        private val scan = Regex("""@jade-v1 ([0-9a-f]{32})""")
        private val detail = Regex("""@jade-row (\d+) ([0-9a-f]{64}) ((?:\d+:[a-z]+,?)+)""")

        fun parse(raw: String): JadeReport {
            val lines = raw.trimEnd().lines()
            val header = lines.first().split(" · ", limit = 2)
            require(header.size == 2 && lines.size >= 3)
            val (accounts, roles) = requireNotNull(coverage.matchEntire(lines[1])).destructured
            val (size, total) = requireNotNull(summary.matchEntire(lines[2])).destructured
            val rowCount = size.toInt()
            val tail = lines.drop(3 + rowCount)
            val run = scan.matchEntire(tail.firstOrNull().orEmpty())
            val scanId = run?.groupValues?.get(1) ?: UUID.nameUUIDFromBytes(raw.toByteArray()).toString()
            val details = if (run != null) tail.drop(1).takeWhile { detail.matches(it) } else emptyList()
            val itemsByRow = details.associate { line ->
                val (index, identity, entries) = requireNotNull(detail.matchEntire(line)).destructured
                val items = entries.split(',').mapNotNull {
                    val (slot, type) = it.split(':', limit = 2).takeIf { parts -> parts.size == 2 }
                        ?: return@mapNotNull null
                    val number = slot.toIntOrNull() ?: return@mapNotNull null
                    val kind = when (type) {
                        "normal" -> JadeKind.NORMAL
                        "realworld" -> JadeKind.REALWORLD
                        else -> JadeKind.UNKNOWN
                    }
                    JadeItem("$identity:$slot", number, kind)
                }
                index.toInt() to items
            }
            val hits = lines.drop(3).take(rowCount).mapIndexed { index, line ->
                val (count, account, server, name) = requireNotNull(row.matchEntire(line)).destructured
                val quantity = count.toInt()
                val items = itemsByRow[index]?.takeIf { it.size == quantity && it.distinctBy(JadeItem::id).size == quantity }
                    ?: List(quantity) { JadeItem("legacy:$index:$it", null, JadeKind.UNKNOWN) }
                JadeHit(account, server, name, quantity, items)
            }.sortedByDescending { it.count }
            require(hits.size == rowCount && hits.sumOf { it.count } == total.toInt())
            return JadeReport(header[0], header[1], accounts.toInt(), roles.toInt(), total.toInt(),
                hits, tail.drop(if (run == null) 0 else 1 + details.size), scanId)
        }
    }
}
