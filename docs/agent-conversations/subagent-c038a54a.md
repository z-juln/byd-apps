# 子任务 c038a54a-e947-4ef0-b77e-3f45e6e344aa

导出时间：2026-12-11 18:03（UTC+8）

来源会话：`c038a54a-e947-4ef0-b77e-3f45e6e344aa`

说明：按时间顺序记录用户请求、助手可见回复，以及影响判断的工具调用。工具结果原文没有全部留在会话记录里，因此工具部分保留调用内容和目标。内部系统提示不写入。

## 用户 1 · Wednesday, Dec 9, 2026, 11:10 AM (UTC+8)

只读探索 /Users/juln/Desktop/workspace/byd-apps。请分析现有 split-patcher 工程、Gradle/Android 配置、APK 选择与安装流程，判断哪些代码可复用于一个独立的无 Root/无 ADB 虚拟容器 MVP。不要修改任何文件。返回：关键文件、可复用模块、需要新建的模块、明显风险。

### 助手

正在只读探索仓库，定位 split-patcher、Gradle 配置与 APK 安装相关代码。

- 工具 `UpdateCurrentStep`：`{"current_step": "探索 split-patcher 与构建配置", "completed_subtitle": "待完成探索分析报告"}`
- 工具 `Glob`：`{"target_directory": "/Users/juln/Desktop/workspace/byd-apps", "glob_pattern": "**/*"}`
- 工具 `Grep`：`{"pattern": "split-patcher|split-patcher|SplitPatcher", "path": "/Users/juln/Desktop/workspace/byd-apps", "output_mode": "files_with_matches"}`
- 工具 `Grep`：`{"pattern": "virtual|container|VirtualApp|VAEngine", "path": "/Users/juln/Desktop/workspace/byd-apps", "-i": true, "output_mode": "files_with_matches", "head_limit": 50}`

- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/README.md"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/settings.gradle.kts"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/build.gradle.kts"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/build.gradle.kts"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/AndroidManifest.xml"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/MainActivity.kt"}`

- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/ApkPatchPipeline.kt"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/ManifestPatcher.kt"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/ApkRepacker.kt"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/LocalSigner.kt"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/OriginalBackupStore.kt"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/InstallResultReceiver.kt"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/AppListAdapter.kt"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/CONTRIBUTING.md"}`

- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/ManifestXmlValidator.kt", "limit": 80}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/gradle.properties"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/res/xml/file_paths.xml"}`
- 工具 `Grep`：`{"pattern": "PackageInstaller|getInstalledPackages|splitSourceDirs|ACTION_VIEW", "path": "/Users/juln/Desktop/workspace/byd-apps/split-patcher"}`

- 工具 `UpdateCurrentStep`：`{"current_step": "汇总复用分析与风险", "final_summary": "仓库内仅有 **split-patcher**（及无关的 supershot）可借鉴；**没有**虚拟容器/Hook 引擎代码。Split-patcher 做的是「扫描/选 APK → 改 Manifest → 重打包对齐 → 本地签名 → 系统安装」，与虚拟容器「宿主内多开、不改系统安装态」目标不同，但 **应用列表、本地选包、分包文件收集、APK 流式重打包、本地签名、PackageInstaller 会话安装** 等可抽成独立模块复用；核心缺口是虚拟 PM/ClassLoader/组件代理与 Binder 拦截，且重签系统安装路径会带来签名冲突、数据丢失与合规风险。", "completed_subtitle": "完成 split-patcher 复用分析"}`

### 助手

## 仓库概览

`/Users/juln/Desktop/workspace/byd-apps` 是**多应用单仓**：根目录 `README.md` 描述 SuperShot、77 宠物、Split-patcher；**与「虚拟容器」相关的实现目前为零**（无 VirtualApp/多开/Hook/Binder 代理等）。与 MVP 最相关的是 **`split-patcher/`** 单模块 Android 工程。

---

## split-patcher 工程结构（Gradle / Android）

| 层级 | 路径 | 要点 |
|------|------|------|
| 工程入口 | `/Users/juln/Desktop/workspace/byd-apps/split-patcher/settings.gradle.kts` | 仅 `include(":app")` |
| AGP/Kotlin | `/Users/juln/Desktop/workspace/byd-apps/split-patcher/build.gradle.kts` | AGP **8.2.2**，Kotlin **1.9.22** |
| 应用模块 | `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/build.gradle.kts` | `compileSdk/targetSdk 34`，`minSdk 29`，Java/Kotlin **17** |
| 依赖 | 同上 | ARSCLib（二进制 Manifest）、apksig、BouncyCastle、AndroidX Material/RecyclerView/Coroutines |
| 清单与权限 | `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/AndroidManifest.xml` | `QUERY_ALL_PACKAGES`、`REQUEST_INSTALL_PACKAGES`、`REQUEST_DELETE_PACKAGES`、`largeHeap`、FileProvider |
| 发布规范 | `/Users/juln/Desktop/workspace/byd-apps/CONTRIBUTING.md` | 独立子目录、`layout` + `layout-w720dp` 车机/手机双布局 |

产品定位（见根 `README.md`）：**无 ADB、无 Root** 下在车机本地改 APK 元数据并重签，再**装回系统**，不是虚拟多开。

---

## APK 选择与安装流程（现有实现）

```mermaid
flowchart LR
  A[扫描已装第三方包] --> B[选应用或 OpenDocument 选 APK]
  B --> C[ensureBackup 可选]
  C --> D[ApkPatchPipeline: 仅 base 改 Manifest]
  D --> E[ApkRepacker 对齐重打包]
  E --> F[LocalSigner V1/V2/V3]
  F --> G{分包数}
  G -->|1| H[ACTION_VIEW + FileProvider]
  G -->|>1| I[PackageInstaller Session]
  I --> J[InstallResultReceiver]
  H --> K[系统安装器 UI]
  J --> K
  L[签名与原版不同] --> M[ACTION_DELETE 卸载后自动装]
```

**入口与编排**

- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/MainActivity.kt`
  - **扫描**：`getInstalledPackages` → 过滤非系统 → `sourceDir` + `splitSourceDirs` → `InstalledAppItem`
  - **本地选包**：`ActivityResultContracts.OpenDocument` → 复制到 `cacheDir` → `getPackageArchiveInfo`
  - **一键流程**：`OriginalBackupStore.ensureBackup` → `ApkPatchPipeline` → 若已装且非本地证书 → 卸载确认 → `installApks`
  - **单包**：`FileProvider` + `ACTION_VIEW`
  - **多包 Split**：`PackageInstaller.createSession` + `InstallResultReceiver`

**管道与 APK 处理**

- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/ApkPatchPipeline.kt` — 工作目录、`base`/`split_n` 循环、仅 index 0 改 Manifest
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/ApkRepacker.kt` — 流式 ZIP、剥 META-INF、`resources.arsc`/`.so` 对齐
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/ManifestPatcher.kt` — BYD 分屏与 resizeable 等（**业务专用**）
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/LocalSigner.kt` — PKCS12 持久化 + `ApkSigner`
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/OriginalBackupStore.kt` — 原版 APK 文件备份（无应用数据）
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/InstallResultReceiver.kt` — 会话安装结果与 `STATUS_PENDING_USER_ACTION`

**UI 列表（可抽）**

- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/AppListAdapter.kt`
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/res/layout/activity_main.xml`、`layout-w720dp/activity_main.xml`、`item_app.xml`

**与分屏工具强绑定、容器 MVP 通常不需要**

- `ManifestXmlValidator.kt`、`XmlCodeEditText.kt`、`UpdateChecker.kt`

---

## 对「独立无 Root/无 ADB 虚拟容器 MVP」的判断

**范式差异**

| Split-patcher | 虚拟容器 MVP（典型） |
|---------------|---------------------|
| 改 Manifest 后**系统级重装**（常需卸载原版） | 包安装在**宿主私有空间**，系统 PM 仍认为「一个宿主」 |
| 包名、签名与「替换安装」强相关 | 常需**包名隔离/代理组件**或完整 **PMS/AMS Hook** |
| 成功 = 用户点系统安装器 | 成功 = 容器内 `startActivity` 拉起虚拟进程 |

因此：**不能**把 split-patcher 当成虚拟引擎；只能复用「选 APK / 读包 / 重打包 / 签名 / 安装 API 样板」层。

---

## 可复用模块（建议抽离方式）

1. **应用目录 / 选源** — `loadInstalledApps`、`InstalledAppItem`、`AppListAdapter`、`handlePickedApkUri`（容器「导入 APK」列表 UI）
2. **Split APK 路径收集** — `sourceDir` + `splitSourceDirs` 逻辑（导入多 split 时必需）
3. **APK I/O** — `ApkRepacker`（读 Manifest、去签、对齐；大 so 流式，适合车机 Chrome 类包）
4. **设备端签名** — `LocalSigner`（容器内安装克隆包几乎总要重签）
5. **安装样板** — 单包 FileProvider + 多包 `PackageInstaller` + `InstallResultReceiver`  
   - 注意：这是**装到系统**；MVP 若走「克隆包装进容器私有目录 + DexClassLoader」，只有 **Session 写流式拷贝** 的思路可借鉴，最终不应走系统 `commit` 装同包名应用
6. **工程脚手架** — `split-patcher` 的 Gradle 版本、minSdk 29、AndroidX、双布局约定、`file_paths.xml`
7. **管道形态** — `ApkPatchPipeline` 的「多 APK 顺序处理 + 日志回调」可改成 `ApkImportPipeline`（换 manifest 策略）

**弱复用 / 需大改**

- `ManifestPatcher`：面向 BYD 分屏；容器 MVP 更可能要 **packageName / authority / process 重写**，需新模块或 fork 思路，不能原样搬
- `OriginalBackupStore`：语义是「防二次改坏」；容器侧更合适 **虚拟包元数据 + APK 快照** 存储
- `MainActivity`：与 patch/卸载/恢复强耦合，只适合抄流程片段，不宜整文件复用

---

## 需要新建的模块（MVP 最小集）

1. **虚拟运行时核心** — 私有 `dataDir` 安装布局、解析 APK、`DexClassLoader`/compat 加载、虚拟 `Application` 生命周期（或接入 VirtualApp 系 fork）
2. **包管理门面（Virtual PM）** — 记录已导入虚拟包、版本、入口 Activity；**不**依赖系统覆盖安装同包名
3. **组件启动桥** — Stub `Activity`/`Service`/`ContentProvider` 代理 + Intent 重定向（MVP 可先只支持启动主 Activity）
4. **（可选）克隆预处理** — 基于 ARSCLib 改 `package` / `android:authorities` / `provider` 等 + `ApkRepacker` + `LocalSigner`（与 split-patcher 管道拼接）
5. **容器 UI** — 虚拟应用列表、导入进度、启动/卸载（可复用 split-patcher 列表 UI）
6. **兼容层** — Android 10+ 隐藏 API、存储分区、车机 ROM（比亚迪 DiLink）后台与安装策略

仓库内**没有**可复用的 Hook/Native/Binder 层，这部分是 MVP 最大工作量。

---

## 明显风险

**从产品路径继承（split-patcher）**

- **签名冲突**：`InstallResultReceiver` 已处理 `STATUS_FAILURE_CONFLICT`；系统预装/不可卸载应用无法替换（无 Root）
- **数据丢失**：重签安装前卸载 → **仅备份 APK 文件，不备份数据**
- **`QUERY_ALL_PACKAGES`**：政策与部分 ROM 限制；车机可能放宽，通用上架要小心
- **内存与体积**：`largeHeap` + 流式 repack；超大 split 在车机上仍可能超时/OOM
- **用户步骤**：系统安装器、卸载确认；与「无感多开」体验相反

**虚拟容器 MVP 特有**

- **无 Root/无 ADB** 下完整多开：现代 Android 对 hidden API、后台启动、分区存储收紧；**纯 Java 无 Hook 很难**跑复杂第三方 App（GMS、硬编码包名校验、原生反调试）
- **与 split-patcher 路径混用**：若仍「改 manifest + 系统安装」，那是**替换安装**而非容器，不能并存同包名原版
- **安全与合规**：动态加载外部 APK、自签证书；车机侧载策略因 ROM 而异
- **Split / ABI**：现有管道假设「第一个为 base」；feature split、ABI split 缺失时虚拟加载易失败（需新建 split 选择/合并策略）
- **密钥**：`LocalSigner` 内硬编码 keystore 密码（`split-patcher/.../LocalSigner.kt`）— 容器工程应独立密钥策略，勿直接用于生产

---

## 关键文件清单（绝对路径）

**构建与配置**

- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/settings.gradle.kts`
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/build.gradle.kts`
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/build.gradle.kts`
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/gradle.properties`
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/AndroidManifest.xml`

**核心业务**

- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/MainActivity.kt`
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/ApkPatchPipeline.kt`
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/ApkRepacker.kt`
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/LocalSigner.kt`
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/ManifestPatcher.kt`
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/InstallResultReceiver.kt`
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/OriginalBackupStore.kt`
- `/Users/juln/Desktop/workspace/byd-apps/split-patcher/app/src/main/java/com/byd/splitpatcher/AppListAdapter.kt`

**文档**

- `/Users/juln/Desktop/workspace/byd-apps/README.md`
- `/Users/juln/Desktop/workspace/byd-apps/CONTRIBUTING.md`

---

**结论**：独立虚拟容器 MVP 应新建 **`virtual-container/`**（或类似）模块，从 split-patcher **抽取** `ApkRepacker` + `LocalSigner` + 应用列表/选包 +（按需）PackageInstaller 流式写入模式；**必须新建** Virtual PM、Stub 组件与运行时加载层。若 MVP 定义为「车机内导入 APK 并在隔离环境打开」，应尽早选定技术路线（自研轻量 Hook vs 集成成熟虚拟化框架），避免继续沿「系统重装」路线做到底。
