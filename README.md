# 📡 手机变服务器（abyss-plugin-phone-server）

> 深渊工具的瘦客户端插件：把手机变成一台局域网服务器 —— Nginx / Python / Node.js / PHP /
> Busybox httpd / SSH 一键托管，或运行任意自定义常驻命令。服务进程以**常驻进程**方式运行在
> 「Linux 运行环境」插件的用户态容器里（经深渊工具主壳中介取得受限会话，永不直连），
> 与手机共享网络栈：同一 Wi-Fi / 热点下的设备直接用手机地址访问。

状态：**v0.1.0 首版**。进度台账见 [abyss-plugin-linux#15](https://github.com/abyss-tool/abyss-plugin-linux/issues/15)。

## 功能

| 页签 | 内容 |
| --- | --- |
| 服务器 | 每个托管服务一张卡：状态（未运行 / 启动中 / 运行中·已监听 / 已退出 / 失败）、端口、访问地址与二维码、启动 / 停止 / 重启；添加、编辑、删除；内置六类服务 + 自定义命令 |
| 网络 | 局域网地址（复制 / 二维码）、各服务地址、SSH 口令、容器内监听端口；「保持唤醒」「开机自启」 |
| 站点文件 | 把网页文件多选导入容器的 `www` 目录（所有 HTTP 服务默认从这里提供），浏览与删除 |
| 日志 | 按服务查看最近 8 KB 运行输出 |
| 关于 | 定位、依赖与免 Root 的边界 |

内置服务：

| 类型 | 软件包（Alpine 3.22 aarch64） | 默认端口 | 说明 |
| --- | --- | --- | --- |
| Nginx 静态服务器 | `nginx` | 8080 | 目录列表、UTF-8、64 MB 上传上限 |
| Python HTTP 服务器 | `python3` | 8000 | `python3 -m http.server` |
| Node.js 静态服务器 | `nodejs` | 3000 | 无第三方依赖的静态服务器（目录列表） |
| PHP 内置服务器 | `php84` | 8081 | `php -S` |
| Busybox httpd | 无需安装 | 8082 | Alpine 自带 |
| SSH 服务器 | `openssh` | 2222 | root 密码登录（口令由插件随机生成，在「网络」页查看） |

## 运行链路

1. **依赖握手**：检查主壳与「Linux 运行环境」是否安装、运行环境是否就绪（沙箱可用或 Shizuku 已授权）；
   未就绪时给出「打开 Linux 运行环境 / 打开主壳」入口。
2. **会话**：经主壳 `ILinuxRuntimeBroker` 中介申请受限会话（grant ≤ 300 秒），心跳线程按有效期三分之一续签。
3. **启动**：检查并安装缺失的 Alpine 软件包 → 写入配置文件与占位首页到容器工作区 →
   `startProcess` 启动常驻进程（不占用会话的串行 exec 槽位，不设超时）。
4. **监控**：每 2 秒读取进程状态与日志尾部，每 6 秒读取容器内 `/proc/net/tcp{,6}` 判断端口是否真的在监听；
   异常退出按「自动重启」标记有界重启（最多 3 次）；会话丢失时如实标记全部服务已退出。
5. **前台服务**：有服务运行时常驻通知（含「全部停止」），可选保持唤醒与开机自启。

## 仓库结构

```
plugin.json                插件 manifest（v3：depends + 三个扩展点）
patches/index.json         数据补丁通道（abyss-plugin-patches-v1）
app/                       插件 APK：ServerController / ServerService / Material 3 界面
runtime-client/            纯 JVM：服务器目录 / 启动参数 / 配置文件 / 端口解析（可单测）
runtime-android/           主壳中介契约的客户端侧副本（AIDL + Parcelable）与绑定层
tools/                     门禁脚本（清单 / 扩展声明 / PR 红线）
```

本仓不做本地编译验证：编译与单测以 GitHub Actions `Plugin CI` 为准。

## 发布与签名材料

本仓的两条发布流水线都依赖仓库 Actions secrets（GitHub 不允许经 API 读取或复制别的仓库的
secret，所以新仓首次落地需要自行配置，或由持有材料的仓库代为产出首批产物）：

| 用途 | Secrets | 说明 |
| --- | --- | --- |
| 补丁通道签名（N-SEC-001） | `RELEASE_SIGNING_KEY`（raw Ed25519 seed，base64 单行） | `Sign Patch Channel` 对 `patches/index.json` 补签；`Patch Release` 滚动补丁版本时强制 |
| 插件 APK 签名 | `ABYSS_PLUGIN_KEYSTORE_B64` / `ABYSS_PLUGIN_KEYSTORE_PASSWORD` / `ABYSS_PLUGIN_KEY_ALIAS` / `ABYSS_PLUGIN_KEY_PASSWORD` | `Plugin Release` 构建签名 Release 包并发布 GitHub Release |

配置入口：仓库 **Settings → Secrets and variables → Actions**。未配置时：`Sign Patch Channel`
会给出 warning 并跳过（验签门禁 `Plugin CI` 仍然严格，没有有效签名不可能被合入），
`Plugin Release` / `Patch Release` 直接失败（fail-closed）。

首个版本（v0.1.0）的通道签名与签名 APK 由持有同一套材料的 `abyss-plugin-app-builder` 仓代为产出：

- `Sign Patch Channel` → `repo = abyss-tool/abyss-plugin-phone-server`：产出 artifact `channel-signature`，
  把其中的 `index.json.minisig` 提交到本仓 `patches/`；
- `Plugin Release` → `repo = abyss-tool/abyss-plugin-phone-server`：产出 artifact `external-apk`
  （签名包 + `SHA256SUMS` + 签名指纹），核对指纹后在本仓创建 `v<版本>` Release 并上传 APK。

之后插件中心的 `Sync Index` 会自动把 Release 回填进 `plugins.json`（`apk.releaseTag` 必须等于
`plugin.json` 的 `version`，否则 `apk` 置空、宿主显示「暂无发布」）。
