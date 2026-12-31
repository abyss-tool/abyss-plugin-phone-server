package com.abyss.plugin.phoneserver.runtime

/**
 * 服务器目录（纯 JVM）：手机能一键托管的服务类型、启动参数、配置文件与所需软件包。
 *
 * 所有启动命令都是 argv 数组（不拼 shell 字符串）；配置文件由调用方经会话的文件写入
 * 接口放进容器工作区（容器内 /workspace），服务进程以常驻进程方式运行在 Linux 插件里。
 * Linux 插件的用户态域与手机共享网络栈：服务监听 0.0.0.0 即可被同一局域网内的设备访问。
 */
enum class ServerKind(
    val id: String,
    val title: String,
    val summary: String,
    /** 需要先安装的 Alpine 软件包（为空表示无需安装）。 */
    val packages: List<String>,
    val defaultPort: Int,
    /** 是否提供 HTTP 服务（用于生成访问地址与健康检查）。 */
    val http: Boolean,
) {
    NGINX("nginx", "Nginx 静态服务器", "高性能静态网页服务器，支持目录列表与大文件", listOf("nginx"), 8080, true),
    PYTHON_HTTP("python-http", "Python HTTP 服务器", "零配置静态文件服务器（python3 -m http.server）", listOf("python3"), 8000, true),
    NODE_HTTP("node-http", "Node.js 静态服务器", "无第三方依赖的 Node 静态文件服务器", listOf("nodejs"), 3000, true),
    PHP("php", "PHP 内置服务器", "PHP 内置 Web 服务器，可直接跑 PHP 站点", listOf("php84"), 8081, true),
    BUSYBOX_HTTPD("busybox-httpd", "Busybox httpd", "Alpine 自带，无需安装任何软件包", emptyList(), 8082, true),
    SSHD("sshd", "SSH 服务器", "OpenSSH，密码登录（免 Root 下只能用高位端口，默认 2222）", listOf("openssh"), 2222, false),
    CUSTOM("custom", "自定义命令", "在容器里运行任意长驻命令，自己指定端口", emptyList(), 9000, false);

    companion object {
        fun fromId(id: String?): ServerKind? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 一个托管服务的配置。[id] 为本地唯一标识；[port] 为容器内监听端口（也是局域网访问
 * 端口）；[webRootRelative] 为站点根目录（相对工作区）；[customCommand] 仅自定义服务使用。
 */
data class ServerSpec(
    val id: String,
    val kind: ServerKind,
    val port: Int = kind.defaultPort,
    val title: String = kind.title,
    val webRootRelative: String = ServerCatalog.DEFAULT_WEB_ROOT,
    val customCommand: String = "",
    val autoStart: Boolean = false,
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,40}"))) { "服务 id 形态非法 → $id" }
        require(port in 1024..65535) { "端口应在 1024..65535（免 Root 下低位端口不可用）→ $port" }
        require(!webRootRelative.startsWith("/") && ".." !in webRootRelative.split('/')) { "站点根目录必须是工作区内相对路径 → $webRootRelative" }
        require(title.length <= 40) { "标题过长 → $title" }
    }
}

/** 容器内的路径（工作区固定挂载在 /workspace）。 */
object ServerCatalog {

    const val WORKSPACE_GUEST = "/workspace"
    const val DEFAULT_WEB_ROOT = "www"
    const val SERVERS_DIR = "servers"

    /** 口令字符集（只含字母数字，避免进入 shell 时的转义问题）。 */
    private const val PASSWORD_ALPHABET = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    const val SSH_PASSWORD_LENGTH = 12

    fun webRootGuest(spec: ServerSpec): String = "$WORKSPACE_GUEST/${spec.webRootRelative}"

    /** 服务专属目录（配置 / 日志 / pid）在容器内的路径。 */
    fun serverDirGuest(spec: ServerSpec): String = "$WORKSPACE_GUEST/$SERVERS_DIR/${spec.id}"

    fun serverDirRelative(spec: ServerSpec): String = "$SERVERS_DIR/${spec.id}"

    /** 站点根目录在容器内的路径（相对工作区）。 */
    fun webRootRelative(spec: ServerSpec): String = spec.webRootRelative

    /** 启动命令（argv 数组；配置文件须先经 [configFiles] 写入）。 */
    fun argv(spec: ServerSpec): List<String> = when (spec.kind) {
        ServerKind.NGINX -> listOf("nginx", "-c", "${serverDirGuest(spec)}/nginx.conf", "-g", "daemon off;")
        ServerKind.PYTHON_HTTP -> listOf("python3", "-m", "http.server", spec.port.toString(), "--bind", "0.0.0.0", "--directory", webRootGuest(spec))
        ServerKind.NODE_HTTP -> listOf("node", "${serverDirGuest(spec)}/server.js", spec.port.toString(), webRootGuest(spec))
        ServerKind.PHP -> listOf("php", "-S", "0.0.0.0:${spec.port}", "-t", webRootGuest(spec))
        ServerKind.BUSYBOX_HTTPD -> listOf("httpd", "-f", "-p", "0.0.0.0:${spec.port}", "-h", webRootGuest(spec))
        ServerKind.SSHD -> listOf("/usr/sbin/sshd", "-D", "-e", "-f", "${serverDirGuest(spec)}/sshd_config")
        ServerKind.CUSTOM -> listOf("/bin/sh", "-c", requireCustomCommand(spec))
    }

    /** 自定义命令：长度与行数限制；禁止换行与控制字符（内容原样交给 sh，由用户自行负责）。 */
    fun requireCustomCommand(spec: ServerSpec): String {
        val command = spec.customCommand.trim()
        require(command.isNotEmpty()) { "自定义服务需要填写命令" }
        require(command.length <= 500) { "自定义命令过长（≤500 字符）" }
        require(command.none { it == '\n' || it == '\r' || it < ' ' }) { "自定义命令不得含换行或控制字符" }
        return command
    }

    /** 服务启动前需要写入工作区的文件（相对工作区路径 → 内容）。 */
    fun configFiles(spec: ServerSpec, sshPassword: String = ""): Map<String, String> {
        val dir = serverDirRelative(spec)
        val web = webRootGuest(spec)
        return when (spec.kind) {
            ServerKind.NGINX -> mapOf(
                "$dir/nginx.conf" to nginxConf(spec, web),
            )
            ServerKind.NODE_HTTP -> mapOf(
                "$dir/server.js" to NODE_SERVER_JS,
            )
            ServerKind.SSHD -> mapOf(
                "$dir/sshd_config" to sshdConfig(spec),
            )
            ServerKind.CUSTOM -> emptyMap()
            else -> emptyMap()
        }
    }

    /** 站点占位首页（站点根目录为空时写入，便于用户确认服务已跑通）。 */
    fun placeholderIndex(title: String): String = """
        <!doctype html>
        <html lang="zh-CN">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1">
          <title>$title</title>
          <style>
            body { font-family: system-ui, sans-serif; margin: 0; min-height: 100vh; display: grid; place-items: center; background: #f6f7fb; color: #1b1c1e; }
            main { max-width: 560px; padding: 32px; background: #fff; border-radius: 24px; box-shadow: 0 8px 32px rgba(0,0,0,.08); }
            h1 { margin: 0 0 8px; font-size: 28px; }
            p { margin: 4px 0; color: #44474e; line-height: 1.6; }
            code { background: #eef0f6; padding: 2px 6px; border-radius: 6px; }
          </style>
        </head>
        <body>
          <main>
            <h1>$title</h1>
            <p>这台手机现在是一台服务器。把网页文件放进站点目录 <code>www</code>，刷新即可看到你的内容。</p>
            <p>由「手机变服务器」插件 · 经 Linux 运行环境托管</p>
          </main>
        </body>
        </html>
    """.trimIndent()

    /** SSH 口令（随机，字母数字）。 */
    fun generatePassword(random: () -> Int): String =
        (0 until SSH_PASSWORD_LENGTH)
            .map { PASSWORD_ALPHABET[((random() % PASSWORD_ALPHABET.length) + PASSWORD_ALPHABET.length) % PASSWORD_ALPHABET.length] }
            .joinToString("")

    /** 启动前的一次性准备命令（argv 数组；例如给 SSH 设置 root 口令）。 */
    fun prepareCommands(spec: ServerSpec, sshPassword: String): List<List<String>> = when (spec.kind) {
        ServerKind.SSHD -> listOf(
            listOf("ssh-keygen", "-A"),
            listOf("/bin/sh", "-c", "echo 'root:${requireSafePassword(sshPassword)}' | chpasswd"),
        )
        else -> emptyList()
    }

    /** 口令只允许字母数字（构造时就已保证；再次校验防止持久化数据被篡改）。 */
    fun requireSafePassword(password: String): String {
        require(password.matches(Regex("[A-Za-z0-9]{8,64}"))) { "SSH 口令形态非法" }
        return password
    }

    fun listenPortsArgv(): List<List<String>> = listOf(
        listOf("cat", "/proc/net/tcp"),
        listOf("cat", "/proc/net/tcp6"),
    )

    private fun nginxConf(spec: ServerSpec, webRoot: String): String = """
        worker_processes 1;
        pid ${serverDirGuest(spec)}/nginx.pid;
        error_log ${serverDirGuest(spec)}/error.log warn;
        events { worker_connections 256; }
        http {
            include /etc/nginx/mime.types;
            default_type application/octet-stream;
            access_log off;
            sendfile on;
            server {
                listen 0.0.0.0:${spec.port};
                root ${webRoot};
                index index.html index.htm;
                autoindex on;
                charset utf-8;
                client_max_body_size 64m;
            }
        }
    """.trimIndent()

    private fun sshdConfig(spec: ServerSpec): String = """
        Port ${spec.port}
        ListenAddress 0.0.0.0
        HostKey /etc/ssh/ssh_host_rsa_key
        HostKey /etc/ssh/ssh_host_ecdsa_key
        HostKey /etc/ssh/ssh_host_ed25519_key
        PidFile ${serverDirGuest(spec)}/sshd.pid
        PasswordAuthentication yes
        KbdInteractiveAuthentication no
        PermitRootLogin yes
        Subsystem sftp internal-sftp
    """.trimIndent()

    /** 无依赖的 Node 静态文件服务器：参数 [端口] [根目录]。 */
    private val NODE_SERVER_JS = """
        const http = require('http');
        const fs = require('fs');
        const path = require('path');
        const port = parseInt(process.argv[2], 10);
        const root = path.resolve(process.argv[3]);
        const types = { '.html': 'text/html; charset=utf-8', '.css': 'text/css', '.js': 'text/javascript', '.json': 'application/json',
          '.png': 'image/png', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg', '.gif': 'image/gif', '.svg': 'image/svg+xml', '.ico': 'image/x-icon',
          '.txt': 'text/plain; charset=utf-8', '.pdf': 'application/pdf', '.mp4': 'video/mp4', '.mp3': 'audio/mpeg', '.woff2': 'font/woff2' };
        http.createServer((req, res) => {
          let urlPath;
          try { urlPath = decodeURIComponent(req.url.split('?')[0]); }
          catch (e) { res.writeHead(400); return res.end('Bad request'); }
          let file = path.join(root, urlPath);
          if (!file.startsWith(root)) { res.writeHead(403); return res.end('Forbidden'); }
          fs.stat(file, (err, st) => {
            if (err) { res.writeHead(404); return res.end('Not found'); }
            if (st.isDirectory()) {
              if (!urlPath.endsWith('/')) { res.writeHead(302, { Location: urlPath + '/' }); return res.end(); }
              const index = path.join(file, 'index.html');
              if (fs.existsSync(index)) {
                // 切到 index.html 后必须重新 stat：此前 Content-Length 用的是目录的大小，
                // 浏览器会一直等待或截断。
                st = fs.statSync(index);
                file = index;
              } else {
                fs.readdir(file, (e, names) => {
                  if (e) { res.writeHead(500); return res.end('Error'); }
                  const items = names.map(n => '<li><a href="' + encodeURIComponent(n) + (fs.statSync(path.join(file, n)).isDirectory() ? '/' : '') + '">' + n + '</a></li>').join('');
                  res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
                  res.end('<!doctype html><meta charset="utf-8"><title>Index</title><h1>Index of ' + urlPath + '</h1><ul>' + items + '</ul>');
                });
                return;
              }
            }
            res.writeHead(200, { 'Content-Type': types[path.extname(file).toLowerCase()] || 'application/octet-stream', 'Content-Length': st.size });
            fs.createReadStream(file).pipe(res);
          });
        }).listen(port, '0.0.0.0', () => console.log('listening on ' + port));
    """.trimIndent()
}
