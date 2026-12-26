package com.abyss.plugin.phoneserver.runtime

/**
 * /proc/net/tcp（与 tcp6）解析（纯 JVM）：找出处于 LISTEN（状态 0A）的本地端口。
 * 容器与手机共享网络栈，所以在容器里读到的监听端口就是手机上真正在监听的端口 ——
 * 据此判断「服务是否真的起来了」，而不是只看进程还活着。
 */
object ProcNetTcp {

    class ListenPort(val port: Int, val ipv6: Boolean)

    fun parse(text: String, ipv6: Boolean = false): List<ListenPort> =
        text.lineSequence()
            .drop(1) // 表头：sl local_address rem_address st ...
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val columns = line.split(Regex("\\s+"))
                if (columns.size < 4) return@mapNotNull null
                if (columns[3] != "0A") return@mapNotNull null
                val port = columns[1].substringAfter(':', "").toIntOrNull(16) ?: return@mapNotNull null
                ListenPort(port, ipv6)
            }
            .toList()

    /** 合并 v4 / v6 两张表（同一端口只保留一条）。 */
    fun listeningPorts(tcp4: String, tcp6: String): Set<Int> =
        (parse(tcp4) + parse(tcp6, ipv6 = true)).map { it.port }.toSet()
}
