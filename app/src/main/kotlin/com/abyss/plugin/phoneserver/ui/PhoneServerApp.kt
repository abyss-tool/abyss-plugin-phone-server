package com.abyss.plugin.phoneserver.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.abyss.plugin.phoneserver.ServerController

/** 面板页签；[extensionId] 对应 plugin.json.extensions[] 的声明。 */
enum class PanelTab(val index: Int, val label: String, val icon: ImageVector, val extensionId: String) {
    SERVERS(0, "服务器", Icons.Filled.Home, "abyss-plugin-phone-server.servers"),
    NETWORK(1, "网络", Icons.Filled.Build, "abyss-plugin-phone-server.network"),
    SITE(2, "站点文件", Icons.Filled.List, "abyss-plugin-phone-server.site"),
    LOGS(3, "日志", Icons.Filled.Info, "abyss-plugin-phone-server.logs"),
    ABOUT(4, "关于", Icons.Filled.Info, "abyss-plugin-phone-server.about");

    companion object {
        const val ACTION_EXTENSION_OPEN = "com.abyss.tools.plugin.action.EXTENSION_OPEN"
        /** 与主壳 PluginContract.EXTRA_EXTENSION_ID 逐字一致（此前多写了一段 .extension，扩展点路由永远落到首页）。 */
        const val EXTRA_EXTENSION_ID = "com.abyss.tools.plugin.EXTENSION_ID"

        fun fromIntent(intent: Intent?): Int {
            if (intent?.action != ACTION_EXTENSION_OPEN) return SERVERS.index
            val id = intent.getStringExtra(EXTRA_EXTENSION_ID)
            return entries.firstOrNull { it.extensionId == id }?.index ?: SERVERS.index
        }
    }
}

/**
 * 插件首页（Material 3 · Jetpack Compose）：服务器 / 网络 / 站点文件 / 日志 / 关于。
 * 状态来自进程级的 [ServerController]，本 Activity 只负责渲染与派发动作。
 */
class MainActivity : ComponentActivity() {

    private val frame = mutableIntStateOf(0)
    private val initialTab = mutableIntStateOf(PanelTab.SERVERS.index)
    private var subscription = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermission()
        ServerController.init(this)
        subscription = ServerController.subscribe { frame.intValue++ }
        initialTab.intValue = PanelTab.fromIntent(intent)
        setContent {
            PhoneServerTheme {
                Dashboard(frame.intValue, initialTab.intValue)
            }
        }
        ServerController.refreshSiteFiles()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        initialTab.intValue = PanelTab.fromIntent(intent)
    }

    /** Android 13+ 通知权限：不请求则前台服务的常驻通知（含「全部停止」）对用户不可见。 */
    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        runCatching { requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7401) }
    }

    override fun onDestroy() {
        ServerController.unsubscribe(subscription)
        super.onDestroy()
    }
}

@Composable
fun PhoneServerTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Color(0xFF8FD3C7))
        else -> lightColorScheme(primary = Color(0xFF00695C))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Dashboard(frame: Int, initialTab: Int) {
    val tab = remember { mutableIntStateOf(initialTab) }
    val snackbar = remember { SnackbarHostState() }
    val shownMessage = remember { mutableIntStateOf(0) }
    LaunchedEffect(initialTab) { tab.intValue = initialTab }
    LaunchedEffect(frame) {
        val text = ServerController.message
        if (text.isNotEmpty() && shownMessage.intValue != text.hashCode()) {
            shownMessage.intValue = text.hashCode()
            snackbar.showSnackbar(text)
        }
    }
    val current = PanelTab.entries.firstOrNull { it.index == tab.intValue } ?: PanelTab.SERVERS
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(current.label) },
                actions = {
                    IconButton(onClick = {
                        ServerController.refreshRuntime()
                        ServerController.refreshLanAddresses()
                    }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "重新检测")
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                PanelTab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab.intValue == item.index,
                        onClick = { tab.intValue = item.index },
                        icon = { Icon(item.icon, contentDescription = item.label) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (tab.intValue) {
                PanelTab.SERVERS.index -> ServersTab()
                PanelTab.NETWORK.index -> NetworkTab()
                PanelTab.SITE.index -> SiteTab()
                PanelTab.LOGS.index -> LogsTab()
                else -> AboutTab()
            }
        }
    }
}

/** 复制文本到剪贴板。 */
internal fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
