package com.abyss.plugin.phoneserver

import android.content.Context
import android.content.SharedPreferences
import android.net.NetworkInterface
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import com.abyss.plugin.phoneserver.runtime.ExecRequest
import com.abyss.plugin.phoneserver.runtime.GrantPolicy
import com.abyss.plugin.phoneserver.runtime.OutputSink
import com.abyss.plugin.phoneserver.runtime.ProcNetTcp
import com.abyss.plugin.phoneserver.runtime.RuntimeBinding
import com.abyss.plugin.phoneserver.runtime.RuntimeBrokerPort
import com.abyss.plugin.phoneserver.runtime.ServerCatalog
import com.abyss.plugin.phoneserver.runtime.ServerKind
import com.abyss.plugin.phoneserver.runtime.ServerSpec
import com.abyss.plugin.phoneserver.runtime.SessionPort
import com.abyss.plugin.phoneserver.runtime.LinuxBrokerAdapter
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * 进程级控制器：持有托管服务的配置与运行状态，把所有运行时调用挪到单线程后台执行器，
 * 结果写回字段后经主线程通知界面重组（Activity 重建后状态不丢）。
 *
 * 单向性：本插件 → 主壳中介 → Linux 插件，永不直连。会话由主壳签发 grant（≤300 秒），
 * 长驻服务靠心跳线程按有效期三分之一续签；会话丢失时所有服务标记为已退出并如实提示。
 */
object ServerController {

    enum class Status { STARTING, RUNNING, EXITED, FAILED }

    class Running(val spec: ServerSpec, val handle: String, val startedAt: Long) {
        @Volatile var status: Status = Status.STARTING
        @Volatile var exitCode: Int = -1
        @Volatile var listening: Boolean = false
        @Volatile var message: String = ""
        @Volatile var restarts: Int = 0
        val log = LogRing()
    }

    sealed interface RuntimeState {
        data object Checking : RuntimeState
        data class Missing(val message: String) : RuntimeState
        data class Ready(val pluginVersion: String) : RuntimeState
        data class Unavailable(val message: String) : RuntimeState
    }

    class SiteFile(val name: String, val isDirectory: Boolean)

    private const val PREFS = "phone_server"
    private const val KEY_SPECS = "specs"
    private const val KEY_KEEP_AWAKE = "keep_awake"
    private const val KEY_AUTO_BOOT = "auto_boot"
    private const val KEY_SSH_PASSWORD = "ssh_password"
    private const val HOST_PACKAGE = "com.abyss.tools"
    private const val LINUX_PLUGIN_PACKAGE = "com.abyss.plugin.linux"
    private const val MONITOR_INTERVAL_MS = 2_000L
    private const val MAX_RESTARTS = 3

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = ConcurrentHashMap<Int, () -> Unit>()
    private val monitorRunning = AtomicBoolean(false)
    private var appContext: Context? = null
    private var broker: RuntimeBrokerPort? = null
    @Volatile private var binding: RuntimeBinding.Authorized? = null
    @Volatile private var grant: GrantPolicy.GrantToken? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val lock = Any()

    @Volatile var specs: List<ServerSpec> = emptyList()
        private set

    val running: ConcurrentHashMap<String, Running> = ConcurrentHashMap()

    @Volatile var runtime: RuntimeState = RuntimeState.Checking
        private set

    @Volatile var busy: Boolean = false
        private set

    @Volatile var message: String = ""
        private set

    @Volatile var listeningPorts: Set<Int> = emptySet()
        private set

    @Volatile var lanAddresses: List<String> = emptyList()
        private set

    @Volatile var keepAwake: Boolean = false
        private set

    @Volatile var autoBoot: Boolean = false
        private set

    @Volatile var siteFiles: List<SiteFile> = emptyList()
        private set

    @Volatile var sshPassword: String = ""
        private set

    fun init(context: Context) {
        synchronized(lock) {
            if (appContext != null) return
            val app = context.applicationContext
            appContext = app
            val prefs = prefs(app)
            keepAwake = prefs.getBoolean(KEY_KEEP_AWAKE, false)
            autoBoot = prefs.getBoolean(KEY_AUTO_BOOT, false)
            sshPassword = prefs.getString(KEY_SSH_PASSWORD, null) ?: ServerCatalog.generatePassword { java.security.SecureRandom().nextInt() }
                .also { prefs.edit().putString(KEY_SSH_PASSWORD, it).apply() }
            specs = decodeSpecs(prefs.getString(KEY_SPECS, null))
            broker = takeBroker(app)
        }
        refreshLanAddresses()
        refreshRuntime()
    }

    // ── 订阅 ───────────────────────────────────────────────────────────

    fun subscribe(listener: () -> Unit): Int {
        val id = System.identityHashCode(listener)
        listeners[id] = listener
        return id
    }

    fun unsubscribe(id: Int) {
        listeners.remove(id)
    }

    private fun notifyChanged() {
        main.post { listeners.values.forEach { runCatching { it() } } }
    }

    private fun postMessage(text: String) {
        message = text
        notifyChanged()
    }

    // ── 运行环境 ───────────────────────────────────────────────────────

    private fun takeBroker(app: Context): RuntimeBrokerPort? {
        val installed = runCatching { app.packageManager.getPackageInfo(HOST_PACKAGE, 0); true }.getOrDefault(false)
        if (!installed) return null
        return LinuxBrokerAdapter(app)
    }

    /** 检测运行环境：主壳与 Linux 插件是否安装、运行环境是否就绪。 */
    fun refreshRuntime() {
        val app = appContext ?: return
        val bridge = broker
        runtime = if (bridge == null) {
            RuntimeState.Missing("尚未安装「深渊工具」主壳 —— 请先安装主壳，再在插件中心安装「Linux 运行环境」")
        } else if (installedVersion(app, LINUX_PLUGIN_PACKAGE) == null) {
            RuntimeState.Missing("尚未安装「Linux 运行环境」插件 —— 请先在插件中心安装它，再回到这里重新检测")
        } else {
            RuntimeState.Checking
        }
        if (runtime != RuntimeState.Checking) {
            notifyChanged()
            return
        }
        executor.execute {
            val snapshot = runCatching { bridge?.snapshot() }.getOrNull()
            runtime = when {
                snapshot == null -> RuntimeState.Unavailable("主壳中介暂不可用：请先打开一次主壳的插件中心，再回到这里重新检测")
                snapshot.probeBlocked -> RuntimeState.Unavailable("运行环境受系统限制（沙箱内无法运行且 Shizuku 未就绪）：请在「Linux 运行环境」面板完成 Shizuku 授权")
                !snapshot.assetsReady -> RuntimeState.Unavailable("运行环境组件正在安装：请稍候，或在「Linux 运行环境」面板查看进度")
                else -> RuntimeState.Ready(snapshot.pluginVersion)
            }
            notifyChanged()
        }
    }

    private fun installedVersion(app: Context, packageName: String): String? =
        runCatching { app.packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()

    fun openLinuxPanel(): Boolean = launchPackage(LINUX_PLUGIN_PACKAGE, "未检测到「Linux 运行环境」插件")
    fun openHost(): Boolean = launchPackage(HOST_PACKAGE, "未检测到「深渊工具」主壳")

    private fun launchPackage(packageName: String, missing: String): Boolean {
        val app = appContext ?: return false
        val intent = runCatching { app.packageManager.getLaunchIntentForPackage(packageName) }.getOrNull()
        if (intent == null) {
            postMessage(missing)
            return false
        }
        return runCatching {
            app.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrElse {
            postMessage("无法打开：${it.message}")
            false
        }
    }

    /** 局域网地址（IPv4 站点本地地址；热点 / Wi-Fi 各一张）。 */
    fun refreshLanAddresses() {
        val addresses = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses?.toList().orEmpty() }
                .filterIsInstance<Inet4Address>()
                .filter { it.isSiteLocalAddress && !it.isLoopbackAddress }
                .map { it.hostAddress.orEmpty() }
                .distinct()
        }.getOrDefault(emptyList())
        lanAddresses = addresses
        notifyChanged()
    }

    // ── 会话 ───────────────────────────────────────────────────────────

    /** 当前可用会话（过期自动续签；未打开时经主壳中介申请）。只能在后台线程调用。 */
    private fun session(): Pair<SessionPort, GrantPolicy.GrantToken> {
        val bridge = broker ?: throw IllegalStateException("[E_HOST_MISSING] 主壳尚未安装")
        val current = binding
        if (current != null && grant != null) return current.session to freshGrant(current, bridge)
        return when (val opened = bridge.openSession()) {
            is RuntimeBinding.Denied -> throw IllegalStateException("[${opened.code}] ${opened.humanReason}")
            is RuntimeBinding.Authorized -> {
                binding = opened
                grant = opened.grant
                startHeartbeat(opened.sessionId, bridge)
                opened.session to opened.grant
            }
        }
    }

    private fun freshGrant(current: RuntimeBinding.Authorized, bridge: RuntimeBrokerPort): GrantPolicy.GrantToken {
        val token = grant ?: current.grant
        val now = System.currentTimeMillis()
        if (!GrantPolicy.shouldRefresh(token, now)) return token
        val renewed = runCatching { bridge.renewGrant(current.sessionId) }.getOrElse { token }
        grant = renewed
        return renewed
    }

    private fun startHeartbeat(sessionId: String, bridge: RuntimeBrokerPort) {
        thread(name = "phone-server-heartbeat", isDaemon = true) {
            while (true) {
                val token = grant ?: break
                if (binding?.sessionId != sessionId) break
                try {
                    Thread.sleep(GrantPolicy.heartbeatIntervalMs(token))
                } catch (e: InterruptedException) {
                    break
                }
                if (binding?.sessionId != sessionId) break
                try {
                    grant = bridge.renewGrant(sessionId)
                } catch (error: Exception) {
                    onSessionLost("会话授权续签失败：${humanize(error)}")
                    break
                }
            }
        }
    }

    private fun onSessionLost(reason: String) {
        binding = null
        grant = null
        running.values.forEach { entry ->
            if (entry.status == Status.STARTING || entry.status == Status.RUNNING) {
                entry.status = Status.EXITED
                entry.message = reason
            }
        }
        runtime = RuntimeState.Unavailable(reason)
        notifyChanged()
    }

    private fun humanize(error: Throwable): String = error.message?.replace(Regex("^\\[[A-Z_]+]\\s*"), "") ?: error.javaClass.simpleName

    // ── 服务配置 ───────────────────────────────────────────────────────

    fun saveSpec(spec: ServerSpec) {
        specs = specs.filter { it.id != spec.id } + spec
        persistSpecs()
        notifyChanged()
    }

    fun removeSpec(id: String) {
        specs = specs.filter { it.id != id }
        persistSpecs()
        executor.execute { stopInternal(id) }
        notifyChanged()
    }

    private fun persistSpecs() {
        val app = appContext ?: return
        prefs(app).edit().putString(KEY_SPECS, encodeSpecs(specs)).apply()
    }

    private fun prefs(app: Context): SharedPreferences = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun encodeSpecs(list: List<ServerSpec>): String {
        val array = JSONArray()
        list.forEach { spec ->
            array.put(
                JSONObject()
                    .put("id", spec.id)
                    .put("kind", spec.kind.id)
                    .put("port", spec.port)
                    .put("title", spec.title)
                    .put("webRoot", spec.webRootRelative)
                    .put("custom", spec.customCommand)
                    .put("autoStart", spec.autoStart),
            )
        }
        return array.toString()
    }

    private fun decodeSpecs(raw: String?): List<ServerSpec> {
        if (raw.isNullOrBlank()) return defaultSpecs()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.getJSONObject(index)
                val kind = ServerKind.fromId(item.optString("kind")) ?: return@mapNotNull null
                ServerSpec(
                    id = item.optString("id"),
                    kind = kind,
                    port = item.optInt("port", kind.defaultPort),
                    title = item.optString("title", kind.title),
                    webRootRelative = item.optString("webRoot", ServerCatalog.DEFAULT_WEB_ROOT),
                    customCommand = item.optString("custom"),
                    autoStart = item.optBoolean("autoStart", false),
                )
            }
        }.getOrElse { defaultSpecs() }
    }

    /** 首次使用预置的常用服务（不自动启动）。 */
    private fun defaultSpecs(): List<ServerSpec> = listOf(
        ServerSpec("web", ServerKind.NGINX),
        ServerSpec("files", ServerKind.PYTHON_HTTP),
        ServerSpec("ssh", ServerKind.SSHD),
    )

    // ── 启动 / 停止 ────────────────────────────────────────────────────

    fun start(id: String) {
        val spec = specs.firstOrNull { it.id == id } ?: return
        if (running[id]?.status == Status.RUNNING || running[id]?.status == Status.STARTING) return
        launch {
            startInternal(spec)
        }
    }

    private fun startInternal(spec: ServerSpec) {
        val (session, token) = session()
        running[spec.id] = Running(spec, "", System.currentTimeMillis()).also { it.log.append("正在准备 ${spec.title}……\n") }
        notifyChanged()
        try {
            ensurePackages(spec, session, token)
            writeSiteFiles(spec, session, token)
            ServerCatalog.prepareCommands(spec, sshPassword).forEach { command ->
                execOrThrow(session, token, command, spec)
            }
            val handle = session.startProcess(ExecRequest(argv = ServerCatalog.argv(spec), stage = spec.id), token)
            val entry = running[spec.id] ?: return
            val started = Running(spec, handle, System.currentTimeMillis())
            started.log.append(entry.log.text())
            running[spec.id] = started
            ServerService.start(appContext)
            applyWakeLock()
            startMonitor()
            postMessage("已启动 ${spec.title}")
        } catch (error: Exception) {
            running[spec.id]?.let {
                it.status = Status.FAILED
                it.message = humanize(error)
            }
            running[spec.id]?.log?.append("启动失败：${humanize(error)}\n")
        }
        notifyChanged()
    }

    private fun ensurePackages(spec: ServerSpec, session: SessionPort, token: GrantPolicy.GrantToken) {
        val missing = spec.kind.packages.filter { pkg ->
            val outcome = session.exec(ExecRequest(argv = listOf("apk", "info", "-e", pkg), timeoutSec = 30, stage = spec.id), token, OutputSink { _, _ -> })
            !outcome.succeeded
        }
        if (missing.isEmpty()) return
        running[spec.id]?.log?.append("安装软件包：${missing.joinToString(" ")}\n")
        val outcome = session.exec(
            ExecRequest(argv = listOf("apk", "add", "--no-progress") + missing, timeoutSec = 1200, stage = spec.id),
            token,
            OutputSink { chunk, _ -> running[spec.id]?.log?.append(String(chunk, Charsets.UTF_8)) },
        )
        if (!outcome.succeeded) throw IllegalStateException("安装 ${missing.joinToString("、")} 失败（退出码 ${outcome.exitCode}），详见日志")
    }

    private fun writeSiteFiles(spec: ServerSpec, session: SessionPort, token: GrantPolicy.GrantToken) {
        val files = LinkedHashMap<String, String>()
        files.putAll(ServerCatalog.configFiles(spec, sshPassword))
        val hasIndex = session.exec(
            ExecRequest(argv = listOf("/bin/test", "-f", "${ServerCatalog.webRootRelative(spec)}/index.html"), timeoutSec = 15, stage = spec.id),
            token,
            OutputSink { _, _ -> },
        ).succeeded
        if (spec.kind.http && !hasIndex) {
            files["${ServerCatalog.webRootRelative(spec)}/index.html"] = ServerCatalog.placeholderIndex(spec.title)
        }
        files.forEach { (path, content) -> session.writeFile(path, content.toByteArray(Charsets.UTF_8), token) }
    }

    private fun execOrThrow(session: SessionPort, token: GrantPolicy.GrantToken, argv: List<String>, spec: ServerSpec) {
        val outcome = session.exec(ExecRequest(argv = argv, timeoutSec = 60, stage = spec.id), token, OutputSink { chunk, _ ->
            running[spec.id]?.log?.append(String(chunk, Charsets.UTF_8))
        })
        if (!outcome.succeeded) throw IllegalStateException("准备步骤失败（${argv.first()}，退出码 ${outcome.exitCode}），详见日志")
    }

    fun stop(id: String) = launch { stopInternal(id) }

    private fun stopInternal(id: String) {
        val entry = running.remove(id)
        if (entry != null && entry.handle.isNotEmpty()) {
            runCatching {
                val (session, token) = session()
                session.stopProcess(entry.handle, token)
            }
        }
        notifyChanged()
        if (running.values.none { it.status == Status.RUNNING || it.status == Status.STARTING }) {
            ServerService.stop(appContext)
            releaseWakeLock()
        }
    }

    fun stopAll() {
        specs.forEach { stop(it.id) }
    }

    fun restart(id: String) = launch {
        stopInternal(id)
        specs.firstOrNull { it.id == id }?.let { startInternal(it) }
    }

    fun startAutoStart() {
        specs.filter { it.autoStart }.forEach { start(it.id) }
    }

    private fun launch(block: () -> Unit) {
        if (busy) {
            executor.execute(block)
            return
        }
        busy = true
        notifyChanged()
        executor.execute {
            try {
                block()
            } catch (error: Exception) {
                postMessage(humanize(error))
            } finally {
                busy = false
                notifyChanged()
            }
        }
    }

    // ── 监控 ───────────────────────────────────────────────────────────

    private fun startMonitor() {
        if (!monitorRunning.compareAndSet(false, true)) return
        thread(name = "phone-server-monitor", isDaemon = true) {
            var ticks = 0
            while (true) {
                if (!monitorRunning.get()) break
                val active = running.values.filter { it.status == Status.STARTING || it.status == Status.RUNNING }
                if (active.isEmpty()) {
                    monitorRunning.set(false)
                    break
                }
                try {
                    val (session, token) = session()
                    active.forEach { entry -> poll(entry, session, token) }
                    if (ticks % 3 == 0) pollListening(session, token)
                } catch (error: Exception) {
                    onSessionLost("与运行环境的连接已断开：${humanize(error)}")
                    monitorRunning.set(false)
                    break
                }
                ticks++
                try {
                    Thread.sleep(MONITOR_INTERVAL_MS)
                } catch (e: InterruptedException) {
                    break
                }
            }
            monitorRunning.set(false)
        }
    }

    private fun poll(entry: Running, session: SessionPort, token: GrantPolicy.GrantToken) {
        val status = session.getProcess(entry.handle, token) ?: return
        entry.log.set(status.logTail)
        if (status.running) {
            entry.status = Status.RUNNING
            entry.listening = specListening(entry.spec)
        } else {
            entry.status = Status.EXITED
            entry.exitCode = status.exitCode
            entry.listening = false
            entry.message = "进程已退出（退出码 ${status.exitCode}）"
            // 自动重启（有界）：崩溃后最多连续重启 MAX_RESTARTS 次，避免无限拉起。
            if (entry.restarts < MAX_RESTARTS && entry.spec.autoStart) {
                entry.restarts++
                running.remove(entry.spec.id)
                runCatching { startInternal(entry.spec) }
            }
        }
        notifyChanged()
    }

    private fun specListening(spec: ServerSpec): Boolean = spec.port in listeningPorts

    private fun pollListening(session: SessionPort, token: GrantPolicy.GrantToken) {
        val ports = mutableSetOf<Int>()
        ServerCatalog.listenPortsArgv().forEach { argv ->
            val text = StringBuilder()
            val outcome = session.exec(ExecRequest(argv = argv, timeoutSec = 15, stage = "ports"), token, OutputSink { chunk, _ -> text.append(String(chunk, Charsets.UTF_8)) })
            if (outcome.succeeded) ports += ProcNetTcp.parse(text.toString(), argv.last().endsWith("6")).map { it.port }
        }
        listeningPorts = ports
    }

    // ── 站点文件 ───────────────────────────────────────────────────────

    fun refreshSiteFiles() = launch {
        val (session, token) = session()
        val text = StringBuilder()
        val outcome = session.exec(
            ExecRequest(argv = listOf("/bin/ls", "-1Ap", "--color=never", ServerCatalog.DEFAULT_WEB_ROOT), timeoutSec = 30, stage = "files"),
            token,
            OutputSink { chunk, _ -> text.append(String(chunk, Charsets.UTF_8)) },
        )
        siteFiles = if (outcome.succeeded) {
            text.lines().filter { it.isNotBlank() }.map { SiteFile(it.removeSuffix("/"), it.endsWith("/")) }
        } else {
            emptyList()
        }
    }

    fun importSiteFiles(items: List<Pair<String, ByteArray>>) = launch {
        val (session, token) = session()
        var written = 0
        items.forEach { (name, bytes) ->
            val target = "${ServerCatalog.DEFAULT_WEB_ROOT}/${sanitizeName(name)}"
            session.writeFile(target, bytes, token)
            written++
        }
        postMessage("已导入 $written 个文件到站点目录 www")
        refreshSiteFiles()
    }

    fun deleteSiteFile(name: String) = launch {
        val (session, token) = session()
        session.exec(
            ExecRequest(argv = listOf("/bin/rm", "-rf", "--", "${ServerCatalog.DEFAULT_WEB_ROOT}/${sanitizeName(name)}"), timeoutSec = 30, stage = "files"),
            token,
            OutputSink { _, _ -> },
        )
        refreshSiteFiles()
    }

    private fun sanitizeName(name: String): String =
        name.substringAfterLast('/').replace(Regex("[\\r\\n\\t]"), "").trim().take(120).ifBlank { "file" }

    // ── 设置 ───────────────────────────────────────────────────────────

    fun setKeepAwake(value: Boolean) {
        keepAwake = value
        appContext?.let { prefs(it).edit().putBoolean(KEY_KEEP_AWAKE, value).apply() }
        if (value) applyWakeLock() else releaseWakeLock()
        notifyChanged()
    }

    fun setAutoBoot(value: Boolean) {
        autoBoot = value
        appContext?.let { prefs(it).edit().putBoolean(KEY_AUTO_BOOT, value).apply() }
        notifyChanged()
    }

    private fun applyWakeLock() {
        val app = appContext ?: return
        if (!keepAwake) return
        if (wakeLock?.isHeld == true) return
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "abyss:phone-server").apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    /** 全部停止并释放会话（面板退出时调用）。 */
    fun shutdown() {
        running.keys.toList().forEach { id -> executor.execute { stopInternal(id) } }
    }

    /** 有界日志环（每个服务只保留最近 8KB）。 */
    class LogRing(private val maxChars: Int = 8_192) {
        private val buffer = StringBuilder()

        @Synchronized
        fun append(text: String) {
            if (text.isEmpty()) return
            buffer.append(text)
            val overflow = buffer.length - maxChars
            if (overflow > 0) buffer.delete(0, overflow)
        }

        /** 以最新内容整体替换（进程状态里的日志尾部是全量快照，不能追加）。 */
        @Synchronized
        fun set(text: String) {
            buffer.setLength(0)
            append(text)
        }

        @Synchronized
        fun text(): String = buffer.toString()
    }
}
