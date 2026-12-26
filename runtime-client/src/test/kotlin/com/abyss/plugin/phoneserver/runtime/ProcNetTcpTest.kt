package com.abyss.plugin.phoneserver.runtime

import org.junit.Assert.assertEquals
import org.junit.Test

/** /proc/net/tcp 解析：只认 LISTEN（0A）状态的本地端口。 */
class ProcNetTcpTest {

    private val sample = """
        sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode
        0: 0100007F:1F90 00000000:0000 0A 00000000:00000000 00:00000000 00000000  1000        0 12345 1 0000000000000000 100 0 0 10 0
        1: 00000000:1F90 00000000:0000 0A 00000000:00000000 00:00000000 00000000     0        0 12346 1 0000000000000000 100 0 0 10 0
        2: 0100007F:0BB8 0100007F:CB30 01 00000000:00000000 00:00000000 00000000  1001        0 12347 1 0000000000000000 20 4 30 10 -1
   """.trimIndent()

    @Test
    fun `只解析监听端口并区分 v4 与 v6`() {
        val ports = ProcNetTcp.parse(sample)
        assertEquals(listOf(8080, 8080), ports.map { it.port })
        assertEquals(false, ports[0].ipv6)
        val v6 = ProcNetTcp.parse("  sl  local_address                         remote_address                        st\n" +
            "   0: 00000000000000000000000000000000:1F90 00000000000000000000000000000000:0000 0A 0:0 0 0 0 1", ipv6 = true)
        assertEquals(listOf(8080), v6.map { it.port })
        assertEquals(true, v6[0].ipv6)
    }

    @Test
    fun `合并后去重且空表返回空集`() {
        assertEquals(setOf(8080), ProcNetTcp.listeningPorts(sample, ""))
        assertEquals(emptySet<Int>(), ProcNetTcp.listeningPorts("", ""))
    }
}
