package com.abyss.plugin.phoneserver.runtime

/** 一次 exec 的请求：只有 argv 数组，没有「字符串命令」字段（自定义服务除外，由用户显式填写）。 */
data class ExecRequest(
    val argv: List<String>,
    val cwd: String = "",
    val env: Map<String, String> = emptyMap(),
    val timeoutSec: Int = 120,
    val stage: String = "",
) {
    init {
        require(argv.isNotEmpty()) { "argv 不得为空" }
        require(argv.none { it.isBlank() }) { "argv 元素不得为空白 → $argv" }
        require(argv.size <= 256) { "argv 元素数量不得超过 256" }
        require(cwd.isBlank() || (!cwd.startsWith("/") && ".." !in cwd.split('/', '\\'))) { "cwd 必须是工作区内相对路径 → $cwd" }
        require(timeoutSec in 1..1800) { "timeoutSec 必须在 1..1800 → $timeoutSec" }
    }
}

data class ExecOutcome(val exitCode: Int, val durationMs: Long = 0, val truncated: Boolean = false) {
    val succeeded: Boolean get() = exitCode == 0
}

fun interface OutputSink {
    fun onChunk(chunk: ByteArray, isError: Boolean)
}

/** 常驻进程状态（镜像运行时契约）。 */
data class ProcessStatus(
    val handle: String,
    val running: Boolean,
    val exitCode: Int,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val logTail: String,
)

/**
 * 受限会话句柄（主壳中介下发）。任何方法失败都抛异常：契约错误以「[E_XXX] 人话」回传。
 */
interface SessionPort {
    fun exec(command: ExecRequest, grant: GrantPolicy.GrantToken, sink: OutputSink): ExecOutcome
    fun writeFile(relativePath: String, bytes: ByteArray, grant: GrantPolicy.GrantToken)
    fun readFile(relativePath: String, grant: GrantPolicy.GrantToken): ByteArray
    fun startProcess(command: ExecRequest, grant: GrantPolicy.GrantToken): String
    fun getProcess(handle: String, grant: GrantPolicy.GrantToken): ProcessStatus?
    fun stopProcess(handle: String, grant: GrantPolicy.GrantToken)
    fun close(reason: String, grant: GrantPolicy.GrantToken)
}

sealed interface RuntimeBinding {
    data class Authorized(val sessionId: String, val grant: GrantPolicy.GrantToken, val session: SessionPort) : RuntimeBinding
    data class Denied(val code: String, val humanReason: String) : RuntimeBinding
}

/** 运行环境快照（握手引导用）。 */
data class RuntimeSnapshot(
    val pluginVersion: String,
    val assetsReady: Boolean,
    val shizukuState: String,
    val probeBlocked: Boolean,
)

/** 主壳能力中介端口 —— 本插件期望主壳提供的全部能力。 */
interface RuntimeBrokerPort {
    fun snapshot(): RuntimeSnapshot
    fun openSession(): RuntimeBinding
    fun renewGrant(sessionId: String): GrantPolicy.GrantToken
}

/** 会话授权令牌视图（有效期 ≤ 300 秒；长驻服务靠心跳续签）。 */
object GrantPolicy {
    const val GRANT_TTL_MAX_SEC: Int = 300
    const val REFRESH_LEAD_MS: Long = 30_000L

    data class GrantToken(val sessionId: String, val nonce: String, val issuedAtEpochMs: Long, val expiryEpochMs: Long) {
        fun isExpired(nowEpochMs: Long): Boolean = nowEpochMs >= expiryEpochMs
    }

    fun shouldRefresh(token: GrantToken, nowEpochMs: Long): Boolean = nowEpochMs >= token.expiryEpochMs - REFRESH_LEAD_MS

    /** 心跳间隔：有效期的三分之一（至少 20 秒）。 */
    fun heartbeatIntervalMs(token: GrantToken): Long =
        ((token.expiryEpochMs - token.issuedAtEpochMs) / 3).coerceAtLeast(20_000L)
}
