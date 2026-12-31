package com.abyss.plugin.phoneserver.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.abyss.plugin.phoneserver.ServerController
import com.abyss.plugin.phoneserver.runtime.ServerKind
import com.abyss.plugin.phoneserver.runtime.ServerSpec

/**
 * 服务器页：每个托管服务一张卡（状态 / 端口 / 访问地址 / 二维码 / 启动停止），
 * 顶部可新增服务（内置类型或自定义命令）。
 */
@Composable
internal fun ServersTab() {
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ServerSpec?>(null) }
    var qrFor by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { RuntimeBanner() }
        if (ServerController.specs.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        text = "还没有任何服务器配置。点击「添加服务器」选择一个内置类型，或填一条自定义命令。",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        items(ServerController.specs, key = { it.id }) { spec ->
            ServerCard(
                spec = spec,
                onEdit = { editing = spec },
                onQr = { url -> qrFor = url },
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { showAdd = true }) { Text("添加服务器") }
                if (ServerController.running.isNotEmpty()) {
                    OutlinedButton(onClick = { ServerController.stopAll() }) { Text("全部停止") }
                }
            }
        }
        item {
            Text(
                text = "服务运行在 Linux 运行环境（用户态容器）里，与手机共享网络：同一 Wi-Fi / 热点下的设备用下面的地址即可访问。" +
                    "免 Root 下无法使用 80 / 443 等低位端口，请使用 1024 以上的端口。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showAdd) {
        ServerEditDialog(
            initial = null,
            onDismiss = { showAdd = false },
            onSave = { spec ->
                ServerController.saveSpec(spec)
                showAdd = false
            },
        )
    }
    editing?.let { spec ->
        ServerEditDialog(
            initial = spec,
            onDismiss = { editing = null },
            onSave = { updated ->
                ServerController.saveSpec(updated)
                editing = null
            },
            onDelete = {
                ServerController.removeSpec(spec.id)
                editing = null
            },
        )
    }
    qrFor?.let { url ->
        AlertDialog(
            onDismissRequest = { qrFor = null },
            title = { Text("扫码访问") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    QrCode(text = url, modifier = Modifier.size(240.dp))
                    Text(url, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    copyToClipboard(context, "server url", url)
                    qrFor = null
                }) { Text("复制地址") }
            },
            dismissButton = { TextButton(onClick = { qrFor = null }) { Text("关闭") } },
        )
    }
}

@Composable
private fun RuntimeBanner() {
    val state = ServerController.runtime
    val (title, ok) = when (state) {
        is ServerController.RuntimeState.Checking -> "正在检测运行环境……" to false
        is ServerController.RuntimeState.Missing -> state.message to false
        is ServerController.RuntimeState.Ready -> "运行环境 ${state.pluginVersion} 已就绪" to true
        is ServerController.RuntimeState.Unavailable -> state.message to false
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (ok) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state is ServerController.RuntimeState.Checking) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                // 出错态用警告图标：此前无论成败都画对勾，红色卡片配对勾自相矛盾。
                Icon(if (ok) Icons.Filled.Check else Icons.Filled.Warning, contentDescription = null)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (!ok && state !is ServerController.RuntimeState.Checking) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { ServerController.openLinuxPanel() }) { Text("打开 Linux 运行环境") }
                        TextButton(onClick = { ServerController.openHost() }) { Text("打开主壳") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerCard(spec: ServerSpec, onEdit: () -> Unit, onQr: (String) -> Unit) {
    val entry = ServerController.running[spec.id]
    val active = entry != null && (entry.status == ServerController.Status.RUNNING || entry.status == ServerController.Status.STARTING)
    val context = LocalContext.current
    val address = ServerController.lanAddresses.firstOrNull()
    val url = when {
        spec.kind.http && address != null -> "http://$address:${spec.port}/"
        spec.kind == ServerKind.SSHD && address != null -> "ssh root@$address -p ${spec.port}"
        else -> null
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(spec.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${spec.kind.title} · 端口 ${spec.port}" + if (spec.kind == ServerKind.SSHD) " · 用户 root · 口令在「网络」页" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AssistChip(
                    onClick = onEdit,
                    label = {
                        Text(
                            when {
                                entry == null -> "未运行"
                                entry.status == ServerController.Status.STARTING -> "启动中"
                                entry.status == ServerController.Status.RUNNING -> if (entry.listening) "运行中 · 已监听" else "运行中"
                                entry.status == ServerController.Status.EXITED -> "已退出"
                                else -> "失败"
                            },
                        )
                    },
                )
            }
            if (entry != null && entry.status != ServerController.Status.RUNNING && entry.message.isNotBlank()) {
                Text(entry.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (url != null && active) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = url,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { copyToClipboard(context, "server url", url) }) { Text("复制") }
                    TextButton(onClick = { onQr(url) }) { Text("二维码") }
                }
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (active) {
                    FilledTonalButton(onClick = { ServerController.stop(spec.id) }) { Text("停止") }
                    OutlinedButton(onClick = { ServerController.restart(spec.id) }) { Text("重启") }
                } else {
                    Button(onClick = { ServerController.start(spec.id) }, enabled = ServerController.runtime is ServerController.RuntimeState.Ready) {
                        Text("启动")
                    }
                    OutlinedButton(onClick = onEdit) { Text("编辑") }
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ServerEditDialog(
    initial: ServerSpec?,
    onDismiss: () -> Unit,
    onSave: (ServerSpec) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(initial?.kind ?: ServerKind.NGINX) }
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var portText by remember { mutableStateOf(initial?.port?.toString() ?: "") }
    var custom by remember { mutableStateOf(initial?.customCommand ?: "") }
    var webRoot by remember { mutableStateOf(initial?.webRootRelative ?: "www") }
    var autoStart by remember { mutableStateOf(initial?.autoStart ?: false) }
    var error by remember { mutableStateOf<String?>(null) }
    val port = portText.toIntOrNull() ?: kind.defaultPort

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加服务器" else "编辑服务器") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (initial == null || initial.kind == ServerKind.CUSTOM) {
                    Text("类型", style = MaterialTheme.typography.labelLarge)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    ) {
                        ServerKind.entries.forEach { option ->
                            androidx.compose.material3.FilterChip(
                                selected = kind == option,
                                onClick = {
                                    kind = option
                                    if (title.isBlank()) title = option.title
                                },
                                label = { Text(option.title.take(6)) },
                            )
                        }
                    }
                }
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { c -> c.isDigit() }.take(5) },
                    label = { Text("端口（1024–65535）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (kind == ServerKind.CUSTOM) {
                    OutlinedTextField(
                        value = custom,
                        onValueChange = { custom = it },
                        label = { Text("命令（在容器内运行，需常驻前台）") },
                        supportingText = { Text("例如：python3 -m http.server 9000") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (kind.http) {
                    OutlinedTextField(value = webRoot, onValueChange = { webRoot = it }, label = { Text("站点目录（相对工作区）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("异常退出时自动重启（最多 3 次）", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = autoStart, onCheckedChange = { autoStart = it })
                }
                if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    val id = initial?.id ?: "srv-${System.currentTimeMillis()}"
                    val spec = ServerSpec(
                        id = id,
                        kind = kind,
                        port = port,
                        title = title.ifBlank { kind.title }.take(40),
                        webRootRelative = webRoot.ifBlank { "www" },
                        customCommand = custom,
                        autoStart = autoStart,
                    )
                    if (kind == ServerKind.CUSTOM) com.abyss.plugin.phoneserver.runtime.ServerCatalog.requireCustomCommand(spec)
                    onSave(spec)
                } catch (e: IllegalArgumentException) {
                    error = e.message
                }
            }) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("删除") }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}
