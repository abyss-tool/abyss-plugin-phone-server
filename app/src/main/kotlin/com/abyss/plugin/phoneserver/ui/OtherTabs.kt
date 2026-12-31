package com.abyss.plugin.phoneserver.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.abyss.plugin.phoneserver.ServerController
import com.abyss.plugin.phoneserver.runtime.ServerKind

/** 网络页：局域网地址（可复制 / 二维码）、各服务地址、监听端口、屏幕常亮与开机自启。 */
@Composable
internal fun NetworkTab() {
    val context = LocalContext.current
    var qrFor by remember { mutableStateOf<String?>(null) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("局域网地址", style = MaterialTheme.typography.titleMedium)
                    if (ServerController.lanAddresses.isEmpty()) {
                        Text("没有检测到局域网地址：请连接 Wi-Fi 或打开热点后点击右上角刷新。", style = MaterialTheme.typography.bodySmall)
                    }
                    ServerController.lanAddresses.forEach { address ->
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(address, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { copyToClipboard(context, "lan ip", address) }) { Text("复制") }
                        }
                    }
                    Text(
                        text = "让另一台设备连上同一个 Wi-Fi（或本机的热点），在浏览器里输入下面的地址即可访问。" +
                            "若无法访问，请检查手机防火墙 / 省电策略是否拦截了本应用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("访问地址", style = MaterialTheme.typography.titleMedium)
                    val address = ServerController.lanAddresses.firstOrNull()
                    if (address != null) {
                        ServerController.specs.forEach { spec ->
                            val active = ServerController.running[spec.id]?.status == ServerController.Status.RUNNING
                            val url = when {
                                spec.kind.http -> "http://$address:${spec.port}/"
                                spec.kind == ServerKind.SSHD -> "ssh root@$address -p ${spec.port}"
                                else -> return@forEach
                            }
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "${spec.title}：$url" + if (active) "" else "（未运行）",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                    color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                TextButton(onClick = { copyToClipboard(context, "url", url) }) { Text("复制") }
                                if (spec.kind.http) TextButton(onClick = { qrFor = url }) { Text("二维码") }
                            }
                        }
                    }
                    if (ServerController.specs.any { it.kind == ServerKind.SSHD }) {
                        Text(
                            text = "SSH：用户名 root，口令 ${ServerController.sshPassword}（在容器内生效，仅用于本插件托管的服务）",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("监听端口", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { ServerController.refreshListening() }) { Text("刷新") }
                    }
                    Text(
                        text = if (ServerController.listeningPorts.isEmpty()) "当前没有监听中的端口" else ServerController.listeningPorts.sorted().joinToString("  ") { "$it" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("设置", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("服务运行时保持唤醒")
                            Text("避免息屏后 Wi-Fi 断开导致服务不可达（更耗电）", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = ServerController.keepAwake, onCheckedChange = { ServerController.setKeepAwake(it) })
                    }
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("开机自启")
                            Text("开机后自动启动标记为「异常退出时自动重启」的服务", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = ServerController.autoBoot, onCheckedChange = { ServerController.setAutoBoot(it) })
                    }
                }
            }
        }
    }
    qrFor?.let { url ->
        AlertDialog(
            onDismissRequest = { qrFor = null },
            title = { Text("扫码访问") },
            text = {
                Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                    QrCode(text = url)
                    Text(url, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { qrFor = null }) { Text("关闭") } },
        )
    }
}

/** 站点文件页：把网页文件导入容器的 www 目录，浏览与删除。 */
@Composable
internal fun SiteTab() {
    val context = LocalContext.current
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNullOrEmpty()) return@rememberLauncherForActivityResult
        val items = uris.mapNotNull { uri ->
            val name = uri.lastPathSegment?.substringAfterLast('/').orEmpty().ifBlank { "file-${System.currentTimeMillis()}" }
            val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            if (bytes != null) name to bytes else null
        }
        ServerController.importSiteFiles(items)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("站点目录 www", style = MaterialTheme.typography.titleMedium)
                    Text("Nginx / Python / Node / PHP / httpd 默认从这里提供网页文件；导入后刷新浏览器即可看到。", style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = { importLauncher.launch(arrayOf("*/*")) }) { Text("导入文件") }
            }
        }
        if (ServerController.siteFiles.isEmpty()) {
            item { Text("目录为空（首次启动网站服务时会自动生成占位首页）。", style = MaterialTheme.typography.bodySmall) }
        }
        items(ServerController.siteFiles, key = { it.name }) { file ->
            ListItem(
                headlineContent = { Text(if (file.isDirectory) "📁 ${file.name}" else file.name) },
                supportingContent = { Text(if (file.isDirectory) "目录" else "文件") },
                trailingContent = {
                    IconButton(onClick = { pendingDelete = file.name }) { Icon(Icons.Filled.Delete, contentDescription = "删除") }
                },
            )
        }
        item {
            OutlinedButton(onClick = { ServerController.refreshSiteFiles() }) { Text("刷新") }
        }
    }
    pendingDelete?.let { name ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除 $name？") },
            text = { Text("文件将从站点目录中删除，且无法恢复。") },
            confirmButton = { TextButton(onClick = { ServerController.deleteSiteFile(name); pendingDelete = null }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }
}

/** 日志页：按服务查看最近的运行输出。 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun LogsTab() {
    var selected by remember { mutableStateOf<String?>(null) }
    val entries = ServerController.running.values.sortedBy { it.spec.title }
    val entry = entries.firstOrNull { it.spec.id == selected } ?: entries.firstOrNull()
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("日志（每个服务保留最近 8 KB）", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            entries.forEach { item ->
                androidx.compose.material3.FilterChip(
                    selected = entry?.spec?.id == item.spec.id,
                    onClick = { selected = item.spec.id },
                    label = { Text(item.spec.title) },
                )
            }
        }
        if (entry == null) {
            Text("还没有运行过服务器。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(
                text = entry.log.text().ifBlank { "（暂无输出）" },
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            )
        }
    }
}

@Composable
internal fun AboutTab() {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("手机变服务器", style = MaterialTheme.typography.headlineSmall)
        Text("把手机变成一台局域网服务器：Nginx / Python / Node.js / PHP / Busybox httpd / SSH 一键托管，或运行任意自定义常驻命令。")
        Text("运行环境由「Linux 运行环境」插件提供（经深渊工具主壳中介取得受限会话），本插件不持有引擎与授权。")
        Text("免 Root 的边界：无法使用 1024 以下端口；系统省电策略可能回收进程，建议开启「保持唤醒」并允许后台运行。", style = MaterialTheme.typography.bodySmall)
    }
}
