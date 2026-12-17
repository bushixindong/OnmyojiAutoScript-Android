package com.oas.android.ui

import java.io.File

internal data class JadeHit(val account: String, val server: String, val name: String, val count: Int)

internal data class JadeReport(
    val started: String,
    val state: String,
    val accounts: Int,
    val roles: Int,
    val total: Int,
    val hits: List<JadeHit>,
    val notes: List<String>,
    val raw: String
) {
    val complete get() = state == "扫描结束"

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

        fun parse(raw: String): JadeReport {
            val lines = raw.trimEnd().lines()
            val header = lines.first().split(" · ", limit = 2)
            require(header.size == 2 && lines.size >= 3)
            val (accounts, roles) = requireNotNull(coverage.matchEntire(lines[1])).destructured
            val (size, total) = requireNotNull(summary.matchEntire(lines[2])).destructured
            val hits = lines.drop(3).take(size.toInt()).map {
                val (count, account, server, name) = requireNotNull(row.matchEntire(it)).destructured
                JadeHit(account, server, name, count.toInt())
            }.sortedByDescending { it.count }
            require(hits.size == size.toInt() && hits.sumOf { it.count } == total.toInt())
            return JadeReport(header[0], header[1], accounts.toInt(), roles.toInt(), total.toInt(),
                hits, lines.drop(3 + hits.size), raw)
        }
    }
}
