package com.oas.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun JadeReportCard(controller: OasController, fallback: String = "") {
    val preset = controller.activePreset
    val context = LocalContext.current
    val dir = context.filesDir
    val active = controller.active
    val running = controller.tasks.any { it.id == "JadeScan" && it.running }
    var report by remember(preset) { mutableStateOf<JadeReport?>(null) }
    var failed by remember(preset) { mutableStateOf(false) }
    var loaded by remember(preset) { mutableStateOf(false) }
    var details by rememberSaveable(preset) { mutableStateOf(false) }
    LaunchedEffect(preset, active, running, fallback) {
        do {
            val result = withContext(Dispatchers.IO) { runCatching { JadeReport.read(dir, preset) } }
            report = result.getOrNull()
            failed = result.isFailure
            loaded = true
            if (!active && !running) break
            delay(2500)
        } while (true)
    }
    val data = report
    if (data == null) {
        if (loaded && (failed || fallback.isNotBlank())) {
            Text(fallback.ifBlank { "勾协报告读取失败" },
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
        }
        return
    }
    val marks = remember(context) { context.getSharedPreferences("jade_sent", 0) }
    var sent by remember(marks, preset, data.scanId) {
        mutableStateOf(
            if (marks.getString("scan:$preset", null) == data.scanId)
                marks.getStringSet("sent:$preset", emptySet()).orEmpty().toSet()
            else emptySet()
        )
    }
    val state = if (data.state.startsWith("扫描中") && !active && !running) "扫描未完成" else data.state
    Card(onClick = { details = true }, modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("勾协统计", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(state, style = MaterialTheme.typography.labelMedium,
                    color = if (data.complete || running) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                JadeMetric("勾协总数", data.total, true)
                JadeMetric("有勾协角色", data.hits.size)
                JadeMetric("已查角色", data.roles)
                JadeMetric("已查账号", data.accounts)
            }
            if (data.total > 0) {
                val counts = data.items.groupingBy { it.kind }.eachCount()
                val sentCount = data.items.count { it.id in sent }
                val summary = JadeKind.entries.mapNotNull { kind ->
                    counts[kind]?.let { "${kind.label} $it" }
                } + "已送出 $sentCount/${data.total}"
                Text(summary.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("最近扫描 · ${data.started}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text("查看明细  ›", color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    if (details) {
        JadeDetails(data, state, preset, sent, onSentChange = { item, checked ->
            sent = if (checked) sent + item.id else sent - item.id
            marks.edit().putString("scan:$preset", data.scanId)
                .putStringSet("sent:$preset", sent).apply()
        }, close = { details = false })
    }
}

@Composable
private fun RowScope.JadeMetric(label: String, value: Int, highlight: Boolean = false) {
    Column(Modifier.weight(1f)) {
        Text(value.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            color = if (highlight) MaterialTheme.colorScheme.primary else LocalContentColor.current)
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun JadeDetails(
    data: JadeReport, state: String, preset: String, sent: Set<String>,
    onSentChange: (JadeItem, Boolean) -> Unit, close: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var expanded by rememberSaveable(data.started) { mutableStateOf(false) }
    var copied by remember(data, sent) { mutableStateOf(false) }
    Dialog(onDismissRequest = close) {
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                Text("勾协明细 · 共 ${data.total} 个", style = MaterialTheme.typography.titleLarge)
                Text("$preset · ${data.started}", style = MaterialTheme.typography.bodySmall)
                Text(state, style = MaterialTheme.typography.labelLarge,
                    color = if (data.complete) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary)
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                    if (data.hits.isEmpty()) item {
                        Text(if (data.complete) "已查角色中没有未发出的勾协" else "当前已查角色中暂未发现勾协",
                            Modifier.padding(vertical = 16.dp))
                    }
                    items(data.hits) { hit ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(hit.server, fontWeight = FontWeight.SemiBold)
                                Text("${hit.name} · ${hit.account}", style = MaterialTheme.typography.bodySmall)
                            }
                            Text("${hit.count} 个", style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary)
                        }
                        hit.items.forEach { item ->
                            val checked = item.id in sent
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .toggleable(checked, role = Role.Checkbox) { onSentChange(item, it) },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Text(item.label, Modifier.weight(1f).padding(horizontal = 8.dp),
                                    style = MaterialTheme.typography.bodyMedium)
                                Text("已送出", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        HorizontalDivider()
                    }
                    if (data.notes.isNotEmpty()) {
                        item {
                            TextButton(onClick = { expanded = !expanded }) {
                                Text(if (expanded) "收起扫描记录" else "查看扫描记录与提示（${data.notes.size}）")
                            }
                        }
                        if (expanded) items(data.notes) { note ->
                            Text(note, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(data.copyText(sent)))
                        copied = true
                    }) { Text(if (copied) "已复制" else "复制报告") }
                    TextButton(onClick = close) { Text("关闭") }
                }
            }
        }
    }
}
