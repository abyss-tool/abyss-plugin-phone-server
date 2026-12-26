package com.abyss.plugin.phoneserver

/**
 * HOST_API v2 宿主入口（瘦客户端形态）：运行环境、授权与资产管线都由
 * 「Linux 运行环境」插件提供，本插件经宿主中介取得受限会话，在容器里以常驻进程
 * 托管 Web / SSH 等服务器。
 */
class PhoneServerPlugin {

    val id: String = "abyss-plugin-phone-server"

    val minHostApi: Int = 2

    /** 运行环境依赖声明（与 plugin.json depends 一致）。 */
    val dependsOn: List<String> = listOf("linux-runtime-v1")

    fun describeCapabilities(): List<String> = listOf(
        "一键托管 Nginx / Python / Node.js / PHP / Busybox httpd / SSH 与自定义命令",
        "服务状态监控、端口监听检查、局域网访问地址与二维码",
        "站点文件导入与日志查看；开机自启与屏幕常亮选项",
    )
}
