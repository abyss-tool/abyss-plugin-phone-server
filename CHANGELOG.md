# 更新日志

本文件遵循「一版一条」纪律：每个发布版本一个 `## v*` 条目；发布时由
插件 CI 校验当前版本必须有对应条目。

## v0.1.0（2026-12-26）

**首版：手机变服务器 —— 在 Linux 运行环境里以常驻进程托管局域网服务器（Material 3 界面）。**

- **内置服务器**（`:runtime-client` 的 `ServerCatalog`）：Nginx 静态服务器、Python HTTP 服务器、
  Node.js 静态服务器（无依赖）、PHP 内置服务器、Busybox httpd（零安装）、OpenSSH（密码登录），
  以及「自定义命令」。每类服务给出 argv 启动参数、配置文件与所需 Alpine 软件包，启动前自动
  `apk add` 缺失的软件包并写入配置与占位首页。
- **常驻进程托管**：经主壳 `ILinuxRuntimeBroker` 中介取得受限会话，调用 Linux 插件 v0.6 的
  `startProcess / getProcess / stopProcess`；单线程后台执行器 + 会话授权心跳（有效期三分之一续签）；
  监控线程每 2 秒刷新进程状态与日志尾部、每 6 秒读取容器内 `/proc/net/tcp{,6}` 判断端口是否真的在监听；
  异常退出时按「自动重启」标记有界重启（最多 3 次）；会话丢失时如实标记全部服务已退出。
- **界面（官方 Material 3 组件）**：服务器（状态卡 / 端口 / 访问地址 / 二维码 / 启动停止重启 / 添加编辑删除）、
  网络（局域网地址、各服务地址、SSH 口令、监听端口、保持唤醒与开机自启）、站点文件（多选导入到 `www`、删除）、
  日志（按服务查看最近 8 KB）、关于；顶栏重新检测；运行环境未就绪时给出「打开 Linux 运行环境 / 打开主壳」入口。
- **前台服务与自启**：有服务运行时常驻通知（含「全部停止」），可选屏幕保持唤醒与开机自启
  （`RECEIVE_BOOT_COMPLETED`）。
- **契约与门禁**：`plugin.json` 声明 `depends`（abyss-plugin-linux · linux-runtime-v1 · `>=0.6.0 <2.0.0`）、
  三个扩展点（WORKSPACE_PANEL / PORT_FORWARDER / SETTINGS_SECTION）；CI：清单门禁（含补丁通道签名）、
  Gradle 构建 + 纯 JVM 单测、PR 红线扫描。
- **单测**：`ServerCatalogTest`（启动参数 / 配置文件 / 口令 / 自定义命令校验）、`ProcNetTcpTest`（监听端口解析）。

> 说明：设备上的端到端运行（进程托管、端口监听、局域网访问、SSH 登录）需真机验证，CI 覆盖编译与 JVM 单元测试。
