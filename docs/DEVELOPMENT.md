# OASA 协同开发指南（人类 & AI 通用）

> **适用范围**：`OnmyojiAutoScript-Android`（App 主仓）+ `OnmyojiAutoScript`（Python 引擎仓）  
> **分支架构**：双仓严格保留 3 个分支 —— 原始上游分支（`main` / `mine`）、正式发布分支（`stable`）、测试开发分支（`beta`）  
> **当前版本**：`stable` 正式线 `v1.0.5.7`（`versionCode = 22`）；`beta` 测试线 `1.0.5.7-beta24`（`versionCode = 45`）

---

## 1. 项目定位与整体架构

**OASA（OnmyojiAutoScript Android）** 是阴阳师自动化脚本的安卓本地独立版：通过 **Chaquopy** 将 Python 3.10 与上游 OAS 引擎打包进 APK，结合 **Shizuku 后台虚拟屏** 与 **ONNX Runtime（OCR / 百鬼夜行 YOLO）**，实现免 Root、不占用主屏的本地挂机与可视化管理。

```mermaid
flowchart LR
    UI["Jetpack Compose UI\n(ui/*.kt)"] --> Ctrl["OasController & TaskEngine\n(engine/*.java)"]
    Ctrl --> PyHost["Chaquopy PythonHost\n(Python 3.10)"]
    PyHost --> Adapter["Android 适配层\n(python/android_oas/*)"]
    Adapter --> Engine["OAS 脚本引擎\n(oas-runtime.zip / OnmyojiAutoScript)"]
    Adapter <--> Bridge["DeviceBridge / ShellBridgeMain\n(Shizuku 虚拟屏 · 截帧 · 触控)"]
    Adapter --> Trace["touch_trace.py\n(触控轨迹与防封采样)"]
    Bridge --> Game["阴阳师游戏进程\n(标准 1280×720 虚拟屏)"]
    Engine --> Vision["ONNX Runtime + OpenCV\n(OCR / 模板匹配 / YOLO)"]
```

### Beta 与正式版共存机制
当前 `beta` 分支在 `app/build.gradle.kts` 中启用了：
- `applicationIdSuffix = ".beta"`（包名 `com.oas.android.beta`）
- `manifestPlaceholders["appLabel"] = "OASA Beta"`

因此测试版 APK 可以与正式版（`com.oas.android`，由 `stable` 分支构建）**在同一台手机上并存安装**，数据目录互不干扰。

---

## 2. 双仓拓扑与分支管理

项目由两个独立 Git 仓库协同组成，推荐放在同一父目录下（例如 `E:\OASA\`）：

| 仓库目录 | 角色 | `origin`（唯一推送目标） | `upstream`（只拉不推） | 原始上游分支 | 正式发布分支 | 测试开发分支 |
|---|---|---|---|---|---|---|
| `OnmyojiAutoScript-Android` | **App 主体**（Kotlin/Java UI、Shizuku 桥接、Chaquopy 适配、构建控制台） | `bushixindong/OnmyojiAutoScript-Android` | `kongdr418/OnmyojiAutoScript-Android` | `main` | `stable` | `beta` |
| `OnmyojiAutoScript` | **脚本引擎仓**（63 个任务逻辑、素材、`i18n`，`oas-runtime.zip` 唯一合法导出源） | `bushixindong/OnmyojiAutoScript` | `kongdr418/OnmyojiAutoScript` | `mine` | `stable` | `beta` |

### 分支协作原则
1. **严格三分支规范**：两个仓库的本地与 `origin` 远端均只保留以上 3 个分支，不再留存临时 `feat/*` / `fix/*` 分支（合入后及时清理）。
2. **双仓同名协作**：
   - 线上正式发版与热更新一律基于双仓 `stable`；
   - 新功能与实验性改动在双仓 `beta` 并行开发，稳定后再合入 `stable`（注意合入时保留 `stable` 的正式包名与 `versionCode` 序列）。
3. **严禁向 `upstream` 推送**：所有推送仅推往自有 `origin`（`bushixindong`）。
4. **多电脑同步**：切换电脑开发前，务必先执行 `git fetch origin --prune` 同步最新分支状态。

---

## 3. 开发环境与依赖栈

### 核心技术栈
- **Android 端**：Kotlin + Java 11、Jetpack Compose（BOM `2025.04.01` + Material 3）、`minSdk = 28`、`targetSdk = 35`、`compileSdk = 37`、`buildToolsVersion = 36.0.0`
- **Python 嵌入式运行时**：Chaquopy + Python 3.10（`numpy`、`opencv-python`、`pydantic 2.10`、`fastapi`、`pyyaml` 等）
- **原生与视觉能力**：Shizuku API `13.1.5`、OpenCV Android `4.12.0`、ONNX Runtime Android `1.20.0`、NDK `r27d`（`27.3.13750724`）

### 本机环境准备
1. **JDK**：JDK 21（Temurin 21）
2. **Android SDK & NDK**：SDK 含 platforms 36/37、build-tools 36.0.0、NDK r27d（`local.properties` 配置 `sdk.dir`，该文件已 `.gitignore`）
3. **Python**：Python 3.10（用于 Chaquopy 构建和运行 `tools/build_console.py` / `tools/export-runtime.py`）
4. **签名配置与 GitHub Actions 发布**：
   - 本地签名文件位于 `keystore/oasa-release.jks` 与 `keystore/keystore.properties`（已被 `.gitignore` 忽略，切勿入库）。
   - GitHub 仓库 `bushixindong/OnmyojiAutoScript-Android` 的 Actions Secrets 已配置 `SIGNING_KEYSTORE_BASE64`、`SIGNING_STORE_PASSWORD`、`SIGNING_KEY_ALIAS`、`SIGNING_KEY_PASSWORD`，可直接手动触发：
     - `.github/workflows/release-apk.yml`（`stable` 分支发布正式签名 APK + 热更新包）
     - `.github/workflows/release-runtime.yml`（仅改引擎仓时，秒级在线发布 `oas-runtime.zip` 热更新，无需重打 APK）

---

## 4. 代码目录导览

### 4.1 App 主仓（`OnmyojiAutoScript-Android`）

```text
app/src/main/
├── assets/runtime/
│   ├── manifest.json            # 运行时包清单（入库，记录 runtimeVersion 与文件 sha256）
│   └── oas-runtime.zip          # 导出的引擎压缩包（gitignore，不入库）
├── java/com/oas/android/
│   ├── MainActivity.kt          # 应用入口
│   ├── MonitorService.java      # 前台保活与后台调度服务
│   ├── RuntimeUpdater.kt        # APK 与脚本包（oas-runtime.zip）在线/局域网热更新
│   ├── FloatingOverlayController.kt # 悬浮窗控制
│   ├── ui/                      # Jetpack Compose 界面层
│   │   ├── AppScreen.kt         # 主导航框架
│   │   ├── HomeScreen.kt        # 首页状态、运行控制与实时日志
│   │   ├── TaskScreen.kt        # 每日概览一键执行、任务列表与模式切换
│   │   ├── TaskEditor.kt        # 单任务配置编辑页
│   │   ├── OasxArgsForm.kt      # 动态表单渲染（紧凑排版 + 中文化）
│   │   ├── OasController.kt     # UI 与引擎状态桥接控制器
│   │   ├── StatisticsScreen.kt  # 运行统计与收益数据页
│   │   ├── LivePreview.kt       # 虚拟屏实时画面预览与手动触控
│   │   ├── SettingsScreen.kt    # 系统设置、更新源、报错日志导出
│   │   └── DesignTokens.kt / Theme.kt
│   ├── engine/                  # 引擎宿主层
│   │   ├── PythonHost.java      # Chaquopy 启动与 Python 桥接调用
│   │   ├── TaskEngine.java      # 任务生命周期与线程管理
│   │   ├── ConfigForm.java      # 配置 Schema 与表单序列化
│   │   └── PythonOnnxSession.java # 原生 ONNX 推理桥接
│   ├── bridge/                  # Shizuku 虚拟屏与硬件采集层
│   │   ├── ShellBridgeMain.java # Shizuku Shell 端常驻进程
│   │   ├── DeviceBridge.java    # App ↔ Shell 通信、截屏与触控派发
│   │   ├── VirtualDeviceDisplay.java # 1280×720 虚拟屏创建与管理
│   │   ├── HardwareFramePipeline.java / NativeFrames.java # 零拷贝/原生帧采集
│   │   └── ManualTouchController.java # 预览窗口手动触控转发
│   └── vision/                  # 原生视觉与 OCR 辅助（LineOcr, TextDetector 等）
└── python/
    ├── android_oas/             # Android 专属 Python 适配层（重点维护）
    │   ├── bootstrap.py         # 启动引擎、加载 config、注册桥接与每日概览调度
    │   ├── device.py            # 覆写 OAS Device（接入虚拟屏截帧与触控）
    │   ├── touch_trace.py       # 触控轨迹 JSONL 采集（用于防封热力图排查）
    │   ├── oasx_labels.py       # App 端配置字段中文文案映射
    │   ├── task_titles.py       # 任务名称与分组映射
    │   └── hyakkiyakou.py       # 百鬼夜行原生 YOLO 加速适配
    └── oashya/                  # 百鬼夜行识别追踪辅助

tools/
├── build_console.py             # 本地 Web 构建与调试控制台（默认端口 8766）
├── start-build-console.bat      # 一键启动控制台
├── export-runtime.py            # 从 OnmyojiAutoScript 导出 oas-runtime.zip + manifest.json
└── ...
```

### 4.2 引擎仓（`OnmyojiAutoScript`）

```text
OnmyojiAutoScript/
├── tasks/          # 63 个游戏任务实现（每个任务含 script_task.py, config.py, assets.py, res/）
├── module/         # 核心框架（config/i18n/, device/, ocr/, atom/, base/）
├── config/         # 配置模板与默认参数
└── dev_tools/      # 素材标注与资产生成工具（详见 App 仓 docs/annotator-guide.md）
```

---

## 5. 日常开发、构建与验证流程

### 5.1 统一入口：本地 Web 构建控制台（`http://127.0.0.1:8766`）

启动方式：运行 `tools/start-build-console.bat`（或 `python tools/build_console.py`）。

**原则**：打包 APK、导出 runtime、连接无线 ADB、安装 APK、同步报错日志、查看素材标注与触控热力日志，**一律通过 Web 控制台触发**（不要绕过控制台手敲 `gradlew.bat` 或一次性短会话 `adb connect`），以保证构建历史、`dist/` 归档（含 `.sha256`）和常驻 ADB 会话稳定。

> **双分支统一**：`stable` 与 `beta` 已使用完全一致的 `tools/build_console.py`，均内置「素材标注」Tab（一键启停引擎标注服务与嵌入式画布）及「触控热力防封排查页」，并同时兼容正式包（`com.oas.android`）与 Beta 包（`com.oas.android.beta`）的日志扫描。

常用控制台 API 速查：

| 接口 | 方法 | 用途 |
|---|---|---|
| `/api/meta` | GET | 查看当前版本号、分支、ADB 设备状态与产物列表 |
| `/api/build/start` | POST | 触发构建 APK（日常真机调试默认 `abi: "arm64"`）或导出 runtime |
| `/api/adb/connect` | POST | 建立/维持无线 ADB 连接（由常驻控制台持有 daemon） |
| `/api/adb/install` | POST | 无损覆盖安装已构建的 APK |
| `/api/phone-logs/sync` | POST | 从手机同步 `OASA-error-*.md` 报错日志 |
| `/api/phone-logs/logcat` | POST | 抓取手机端 OASA logcat |
| `/api/touch-logs/sync` | POST | 同步触控轨迹日志，在控制台查看**触控热力防封排查页** |
| `/api/annotator/start` | POST | 一键拉起引擎仓素材标注服务并在控制台「素材标注」Tab 内嵌展示 |
| `/update/update.json` | GET | 局域网热更新清单（手机端配置 `http://<LAN_IP>:8766/update/update.json`） |

### 5.2 两种验证路径（按改动范围选择）

1. **仅改引擎仓（Python 任务逻辑 / 图片素材）→ 秒级热更新**
   - 修改 `OnmyojiAutoScript` 代码 → 通过控制台导出 `oas-runtime.zip` → 手机端在「设置 → 检查更新」拉取局域网热更新，**无需重新编译 APK**。
2. **改动 App 仓（Kotlin / Java / `app/src/main/python` / 资源）→ 重打 APK**
   - 同步递增 `app/build.gradle.kts` 的 `versionCode`（+1）与 `versionName`（例如 `1.0.5.7-beta20` → `1.0.5.7-beta21`）
   - 通过控制台构建单架构 `arm64-v8a` 正式签名包（底层自动传入 `-PabiFilters=arm64-v8a`）
   - 通过 `/api/adb/install` 无损覆盖安装（保留手机端全部配置）。

---

## 6. 硬性开发规范与避坑清单

1. **版本号必须递增**：每次新打 APK 必须同步递增 `versionCode` 与 `versionName`；每次导出脚本包由 `export-runtime.py` 自动递增 `runtimeVersion`（语义版本号，不使用时间戳），便于在手机端和产物列表一眼核对是否生效。
2. **文案双端同步**：改动任务配置项或行为时，必须同步核对并更新：
   - App 端：`app/src/main/python/android_oas/oasx_labels.py`（及 `task_titles.py`）
   - 引擎端：`OnmyojiAutoScript/module/config/i18n/`
3. **素材与坐标严格使用 `1280×720`（16:9）**：
   - **严禁**使用手机全面屏主屏截图直接裁剪模板或测量坐标。
   - 必须使用 OASA 虚拟屏截图、报错日志内嵌截图或 `1280×720` 模拟器截图。
4. **单架构编译参数**：单架构 Gradle 参数名为 `-PabiFilters=arm64-v8a`（切勿手写错误属性名）。
5. **Windows PowerShell 5.1 兼容**：在 Windows 终端执行脚本时不要使用 `&&` 链式语法，使用换行配合 `$ErrorActionPreference = 'Stop'` 与 `$LASTEXITCODE` 检查。
6. **切勿使用历史旧快照导出 runtime**：只从 `OnmyojiAutoScript` 引擎仓导出，不要使用任何历史 `upstream-oas` 快照目录。
7. **MuMu 模拟器前台模式焦点注意**：MuMu 多标签页会给每个标签页分配独立 `displayId`，前台（主屏）模式启动后需切回游戏标签页保持 `Display 0` 焦点，否则停留在 OASA 标签页会导致系统 `InputManager` 拒绝触控；或直接改用虚拟屏模式运行。

---

## 7. 给 AI 编程助手（Agent）的快速接入提示

如果你是刚接入本项目的 AI Agent（Antigravity / Claude Code / Cursor / CodeBuddy 等），开始编码前请按以下顺序快速对齐上下文：

1. **先读规范与状态**：
   - 检查工作区根目录 `AGENTS.md`（若存在）与本文档 `docs/DEVELOPMENT.md`。
   - 核对双仓当前分支（正式修复走 `stable`，新功能测试走 `beta`，`git branch -vv`）。
2. **明确改动边界**：
   - UI / 交互 / 触控 / 桥接 / 控制台 → 改 `OnmyojiAutoScript-Android`。
   - 游戏任务逻辑 / 识图素材 / 任务配置模型 → 改 `OnmyojiAutoScript`（若涉及字段文案，同步更新 App 仓 `oasx_labels.py`）。
3. **改动前核对关键文件**：
   - UI 任务页与每日概览：`TaskScreen.kt`、`OasController.kt`、`OasxArgsForm.kt`、`bootstrap.py`。
   - 虚拟屏与触控防封：`DeviceBridge.java`、`device.py`、`touch_trace.py`。
   - 版本号与依赖：`app/build.gradle.kts`。
4. **提交与验证要求**：
   - 改动 App 代码需要发测试包时，记得递增 `versionCode` / `versionName`，并通过 `http://127.0.0.1:8766` 控制台构建 `arm64` 包。
   - 仅改引擎仓时，走控制台导出 `oas-runtime.zip` 热更新验证即可。
   - 提交信息遵循 Conventional Commits（如 `feat(ui): ...`、`fix(bridge): ...`），**严禁推送到 `upstream`**。
