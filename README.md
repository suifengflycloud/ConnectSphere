# ConnectSphere

简洁高效的 SSH 远程服务器连接、文件在线管理与服务一键启停客户端（Java Spring Boot 3 + Vue 3 + TypeScript + xterm.js）。

## 核心功能

1. **SSH 连接保持与本地安全凭证库**
   - 支持密码与 SSH 私钥两种认证方式，建立连接后自动保持 SSH 长连接会话。
   - 记住的用户名、密码与私钥通过 **AES-256-GCM** 加密保存在本机（默认 `~/.connectsphere/vault.dat`），绝不明文落盘。
   - 支持 **加密导出配置（`.csphere`）与跨电脑一键导入恢复**（基于 `PBKDF2-HMAC-SHA256` + `AES-256-GCM` 口令保护）。

2. **程序、脚本与基础服务可视化分类维护**
   - 按类型独立分 Tab 维护：**`JAR 程序`、`Shell 脚本`、`Python 脚本`、`Redis`、`MySQL`、`Nginx`**。
   - **JAR / Redis / MySQL / Nginx 列表**：展示【名称、路径、PID、占用内存、状态、操作】。
   - **Shell 脚本 / Python 脚本列表**：展示【名称、路径、PID、状态、操作】。
   - 支持 **一键启动**（可选 **后台静默启动** 或 **当前终端窗口启动**）、**停止**、**重启**，以及下方 **按程序独立归类的可视化日志排查与关键字过滤**。

3. **远程目录文件管理与在线编辑**
   - SFTP 远程目录层级浏览、路径跳转、文件上传、下载、新建文件夹与删除。
   - 内置在线文件编辑器（带行号、`Tab` 缩进与 `Ctrl+S` / `Cmd+S` 保存快捷键），修改后无损权限写回远程服务器。
   - 对远程目录中的 `.jar`、`.sh`、`.py` 文件支持直接点击一键启动/执行。

4. **SSH 交互终端**
   - 基于 `@xterm/xterm` + WebSocket PTY 实时终端，原生支持 **`Tab` 键命令与目录自动补全**、`Ctrl+C` 中断及窗口自适应缩放。

5. **服务器状态检测**
   - 实时展示 **剩余运行内存、CPU 使用率、磁盘剩余空间、服务器系统版本**。
   - 自动探测 **JDK 版本、Python 版本、Redis 版本、Nginx 版本、MySQL 版本**（已安装展示具体版本号，未安装显示 `未安装`）。

---

## 快速构建与启动

### 方式一：一键打包为单可执行 JAR 运行（推荐）

环境要求：JDK 17+、Maven 3.8+、Node.js 18+

```bash
# 一键编译前端并打包进后端可执行 JAR
./scripts/build.sh

# 启动客户端服务（默认监听 http://127.0.0.1:18080）
./scripts/start.sh
```

启动后在浏览器访问 `http://127.0.0.1:18080` 即可使用。

### 方式二：前后端分离开发模式

```bash
# 1. 启动后端 (默认端口 18080)
cd backend
mvn spring-boot:run

# 2. 启动前端开发服务 (默认端口 5173，自动代理 /api 与 /ws)
cd frontend
npm install
npm run dev
```

---

## Windows x64 免安装单文件 `.exe` 打包（内置 Java 运行环境）

项目通过 **`jlink`（精简内置 JRE 21） + Spring Boot 单 JAR + `electron-builder`（`portable` 便携单文件目标）** 将前后端与 Java 运行环境完整封装为**唯一一个免安装 Windows x64 `.exe` 文件**：

- 用户电脑**无需安装 Java**、**无需配置 `JAVA_HOME` 或 `PATH` 环境变量**，双击 `.exe` 即刻打开独立桌面窗口。
- **GitHub Actions 自动打包发布**（[`.github/workflows/release-windows.yml`](.github/workflows/release-windows.yml)）：
  - 普通 `push` 代码或提 `PR` **不会触发**构建。
  - **触发方式 1（手动）**：在 GitHub 仓库 `Actions` → `Release Windows x64 Portable EXE` 点击 **Run workflow** 并填写版本号（如 `v1.0.0`）。
  - **触发方式 2（Tag 推送）**：
    ```bash
    git tag v1.0.0
    git push origin v1.0.0
    ```
  - 构建完成后自动创建 GitHub Release 并仅上传单个 `ConnectSphere-<version>-windows-x64.exe` 附件。

