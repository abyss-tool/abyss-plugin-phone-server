package com.abyss.plugin.phoneserver.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 服务器目录：启动参数 / 配置文件 / 口令 / 自定义命令校验。 */
class ServerCatalogTest {

    @Test
    fun `每种服务的启动参数都是 argv 数组且含配置或端口`() {
        val nginx = ServerSpec("web", ServerKind.NGINX, port = 8080)
        assertEquals(listOf("nginx", "-c", "/workspace/servers/web/nginx.conf", "-g", "daemon off;"), ServerCatalog.argv(nginx))
        val python = ServerSpec("py", ServerKind.PYTHON_HTTP, port = 8000)
        assertEquals(listOf("python3", "-m", "http.server", "8000", "--bind", "0.0.0.0", "--directory", "/workspace/www"), ServerCatalog.argv(python))
        val node = ServerSpec("nd", ServerKind.NODE_HTTP)
        assertEquals(listOf("node", "/workspace/servers/nd/server.js", "3000", "/workspace/www"), ServerCatalog.argv(node))
        val php = ServerSpec("ph", ServerKind.PHP, port = 8081)
        assertEquals(listOf("php", "-S", "0.0.0.0:8081", "-t", "/workspace/www"), ServerCatalog.argv(php))
        val httpd = ServerSpec("bb", ServerKind.BUSYBOX_HTTPD)
        assertEquals(listOf("httpd", "-f", "-p", "0.0.0.0:8082", "-h", "/workspace/www"), ServerCatalog.argv(httpd))
        val sshd = ServerSpec("ssh", ServerKind.SSHD)
        assertEquals(listOf("/usr/sbin/sshd", "-D", "-e", "-f", "/workspace/servers/ssh/sshd_config"), ServerCatalog.argv(sshd))
        ServerKind.entries.forEach { kind ->
            val spec = ServerSpec("x", kind, customCommand = if (kind == ServerKind.CUSTOM) "python3 -m http.server 9000" else "")
            ServerCatalog.argv(spec).forEach { assertTrue(it.isNotBlank()) }
        }
    }

    @Test
    fun `配置文件落在服务目录且含端口与站点根目录`() {
        val nginx = ServerCatalog.configFiles(ServerSpec("web", ServerKind.NGINX, port = 8080))
        assertEquals(setOf("servers/web/nginx.conf"), nginx.keys)
        assertTrue(nginx.getValue("servers/web/nginx.conf").contains("listen 0.0.0.0:8080;"))
        assertTrue(nginx.getValue("servers/web/nginx.conf").contains("root /workspace/www;"))
        val ssh = ServerCatalog.configFiles(ServerSpec("ssh", ServerKind.SSHD, port = 2222))
        assertEquals(setOf("servers/ssh/sshd_config"), ssh.keys)
        assertTrue(ssh.getValue("servers/ssh/sshd_config").contains("Port 2222"))
        assertTrue(ssh.getValue("servers/ssh/sshd_config").contains("PasswordAuthentication yes"))
        assertTrue(ServerCatalog.configFiles(ServerSpec("bb", ServerKind.BUSYBOX_HTTPD)).isEmpty())
    }

    @Test
    fun `自定义命令校验`() {
        val ok = ServerSpec("c", ServerKind.CUSTOM, port = 9000, customCommand = "python3 -m http.server 9000")
        assertEquals(listOf("/bin/sh", "-c", "python3 -m http.server 9000"), ServerCatalog.argv(ok))
        try {
            ServerCatalog.argv(ServerSpec("c2", ServerKind.CUSTOM, customCommand = "   "))
            fail("空命令应被拒绝")
        } catch (expected: IllegalArgumentException) {
        }
        try {
            ServerCatalog.argv(ServerSpec("c3", ServerKind.CUSTOM, customCommand = "a\nb"))
            fail("含换行的命令应被拒绝")
        } catch (expected: IllegalArgumentException) {
        }
    }

    @Test
    fun `端口与路径约束`() {
        try {
            ServerSpec("low", ServerKind.NGINX, port = 80)
            fail("低位端口应被拒绝")
        } catch (expected: IllegalArgumentException) {
        }
        try {
            ServerSpec("esc", ServerKind.NGINX, webRootRelative = "../etc")
            fail("穿越路径应被拒绝")
        } catch (expected: IllegalArgumentException) {
        }
        assertEquals("nginx", ServerKind.fromId("nginx")?.id)
        assertNull(ServerKind.fromId("nope"))
    }

    @Test
    fun `口令生成只含字母数字且口令校验拒绝特殊字符`() {
        var seed = 7
        val password = ServerCatalog.generatePassword { seed = seed * 31 + 17; seed }
        assertEquals(ServerCatalog.SSH_PASSWORD_LENGTH, password.length)
        assertTrue(password.matches(Regex("[A-Za-z0-9]+")))
        assertEquals(password, ServerCatalog.requireSafePassword(password))
        try {
            ServerCatalog.requireSafePassword("abc;rm -rf /")
            fail("含特殊字符的口令应被拒绝")
        } catch (expected: IllegalArgumentException) {
        }
        assertFalse(ServerCatalog.generatePassword { 0 } == ServerCatalog.generatePassword { 1 })
    }
}
