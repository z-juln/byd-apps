# 子任务 1e38bdb6-6822-4476-9452-8d9510b3e25e

导出时间：2026-12-11 18:03（UTC+8）

来源会话：`1e38bdb6-6822-4476-9452-8d9510b3e25e`

说明：按时间顺序记录用户请求、助手可见回复，以及影响判断的工具调用。工具结果原文没有全部留在会话记录里，因此工具部分保留调用内容和目标。内部系统提示不写入。

## 用户 1 · Wednesday, Dec 9, 2026, 11:23 AM (UTC+8)

只读分析 /tmp/BlackBox 2.1.0 和 /Users/juln/Desktop/workspace/byd-apps/virtual-container。请列出将 BlackBox Bcore 接入当前 AGP 8.2.2、compileSdk 34、targetSdk 34 工程时最可能的 Gradle/Java/Manifest/Native 编译阻塞点，以及最小接入顺序。不要修改文件，返回具体文件路径和建议。

### 助手

正在对比 BlackBox 2.1.0 与 virtual-container 的构建与接入点。

- 工具 `UpdateCurrentStep`：`{"current_step": "对比 BlackBox 与工程配置"}`
- 工具 `Glob`：`{"glob_pattern": "**/*", "target_directory": "/tmp/BlackBox"}`
- 工具 `Glob`：`{"glob_pattern": "**/*", "target_directory": "/Users/juln/Desktop/workspace/byd-apps/virtual-container"}`
- 工具 `Grep`：`{"pattern": "agp|compileSdk|targetSdk|gradle", "path": "/Users/juln/Desktop/workspace/byd-apps/virtual-container", "glob": "**/*.{gradle,kts,toml,properties}", "-i": true}`
- 工具 `Grep`：`{"pattern": "compileSdk|targetSdk|agp|android\\.gradle", "path": "/tmp/BlackBox", "glob": "**/*.{gradle,kts,toml,properties}", "-i": true}`

- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/virtual-container/build.gradle.kts"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/virtual-container/app/build.gradle.kts"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/virtual-container/settings.gradle.kts"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/virtual-container/app/src/main/AndroidManifest.xml"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/build.gradle"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/settings.gradle"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/Bcore/build.gradle"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/gradle/wrapper/gradle-wrapper.properties"}`

- 工具 `Glob`：`{"glob_pattern": "**/AndroidManifest.xml", "target_directory": "/tmp/BlackBox"}`
- 工具 `Glob`：`{"glob_pattern": "**/CMakeLists.txt", "target_directory": "/tmp/BlackBox/Bcore"}`
- 工具 `Grep`：`{"pattern": "namespace|android\\.namespace", "path": "/tmp/BlackBox", "glob": "**/*.gradle"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/virtual-container/README.md"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/virtual-container/app/src/main/java/com/byd/virtualcontainer/runtime/VirtualRuntime.kt"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/android-mirror/build.gradle"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/Bcore/pine-core/build.gradle"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/Bcore/black-hook/build.gradle"}`

- 工具 `Read`：`{"path": "/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml", "limit": 200}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/app/src/main/AndroidManifest.xml", "limit": 150}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/Bcore/src/main/cpp/CMakeLists.txt"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/Bcore/pine-core/src/main/cpp/CMakeLists.txt"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/Bcore/black-fake/build.gradle"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/Bcore/pine-xposed/build.gradle"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/Bcore/pine-xposed-res/build.gradle"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/gradle.properties"}`

- 工具 `Grep`：`{"pattern": "android:exported|Stub|provider|process=", "path": "/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml", "head_limit": 80}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/app/build.gradle"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/app/src/main/java/top/niunaijun/blackboxa/view/main/BlackBoxLoader.kt", "limit": 80}`
- 工具 `Grep`：`{"pattern": "aidl|AIDL", "path": "/tmp/BlackBox/android-mirror", "head_limit": 30}`
- 工具 `Glob`：`{"glob_pattern": "**/*", "target_directory": "/tmp/BlackBox/android-mirror"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/virtual-container/app/src/main/java/com/byd/virtualcontainer/VirtualContainerApplication.kt"}`

- 工具 `Grep`：`{"pattern": "dexOptions|aaptOptions|lintOptions|useNewCruncher|aidlPackageWhiteList|buildToolsVersion", "path": "/tmp/BlackBox", "glob": "**/*.gradle"}`
- 工具 `Glob`：`{"glob_pattern": "**/*.{jar,aar,so}", "target_directory": "/tmp/BlackBox"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml", "offset": 310, "limit": 120}`
- 工具 `Grep`：`{"pattern": "BlackBoxCore|ClientConfiguration", "path": "/tmp/BlackBox/Bcore", "glob": "**/*.java", "head_limit": 20}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/Bcore/consumer-rules.pro"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/android-mirror/src/main/AndroidManifest.xml"}`

- 工具 `Glob`：`{"glob_pattern": "**/libs/**", "target_directory": "/tmp/BlackBox"}`
- 工具 `Grep`：`{"pattern": "android:exported", "path": "/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml", "output_mode": "count"}`
- 工具 `Grep`：`{"pattern": "<activity", "path": "/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml", "output_mode": "count"}`
- 工具 `Grep`：`{"pattern": "^plugins|apply plugin", "path": "/tmp/BlackBox", "glob": "**/*.gradle"}`
- 工具 `Grep`：`{"pattern": "SDK_INT|Build\\.VERSION", "path": "/tmp/BlackBox/Bcore", "glob": "**/*.{java,kt}", "head_limit": 40}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/Bcore/src/main/java/top/niunaijun/blackbox/BlackBoxCore.java", "limit": 100}`

- 工具 `Grep`：`{"pattern": "<activity[^>]*>", "path": "/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml", "glob": "", "head_limit": 5}`
- 工具 `Grep`：`{"pattern": "exported", "path": "/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml", "glob": "", "output_mode": "count"}`
- 工具 `Grep`：`{"pattern": "foregroundServiceType|FOREGROUND_SERVICE_", "path": "/tmp/BlackBox/Bcore"}`
- 工具 `Grep`：`{"pattern": "@BClassName|BlackReflection|annotationProcessor|kapt", "path": "/tmp/BlackBox", "glob": "**/*", "head_limit": 30}`
- 工具 `Glob`：`{"glob_pattern": "**/*.jar", "target_directory": "/tmp/BlackBox/Bcore"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/README.md", "limit": 80}`

- 工具 `Grep`：`{"pattern": "name=\\\"\\.app\\.LauncherActivity\\\"", "path": "/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml", "-A": 5}`
- 工具 `Grep`：`{"pattern": "compileOnly|implementation.*BlackReflection|free_reflection", "path": "/tmp/BlackBox", "glob": "**/*.gradle"}`
- 工具 `Grep`：`{"pattern": "namespace|package=", "path": "/tmp/BlackBox", "glob": "**/AndroidManifest.xml", "head_limit": 15}`
- 工具 `Grep`：`{"pattern": "multiDex|multidex", "path": "/tmp/BlackBox"}`
- 工具 `Grep`：`{"pattern": "android:permission=", "path": "/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml", "head_limit": 20}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/app/src/main/java/top/niunaijun/blackboxa/app/App.kt", "limit": 60}`

- 工具 `Grep`：`{"pattern": "doAttachBaseContext|doCreate", "path": "/tmp/BlackBox/app", "glob": "**/*"}`
- 工具 `Grep`：`{"pattern": "black_box_service_name", "path": "/tmp/BlackBox/Bcore"}`
- 工具 `Grep`：`{"pattern": "aidl", "path": "/tmp/BlackBox/android-mirror/build.gradle"}`
- 工具 `Grep`：`{"pattern": "buildFeatures", "path": "/tmp/BlackBox", "glob": "**/*.gradle"}`

- 工具 `Shell`：`{"command": "python3 - <<'PY'\nimport re\nfrom pathlib import Path\ntext = Path('/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml').read_text()\n# crude: find activity blocks\nacts = re.findall(r'<activity\\b([^>]*)>', text)\nmissing = [a for a in acts if 'exported' not in a]\nprint('activities', len(acts), 'missing exported', len(missing))\nprint('samples:', missing[:5])\nPY", "description": "Count manifest activities missing exported"}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/app/src/main/java/top/niunaijun/blackboxa/app/AppManager.kt"}`
- 工具 `Grep`：`{"pattern": "ProxyActivity\\$|StubActivity", "path": "/tmp/BlackBox/Bcore", "head_limit": 15}`

- 工具 `Grep`：`{"pattern": "<service", "path": "/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml", "output_mode": "count"}`
- 工具 `Grep`：`{"pattern": "foregroundServiceType", "path": "/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml"}`
- 工具 `Grep`：`{"pattern": "DaemonService|ProxyJobService", "path": "/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml", "head_limit": 15}`
- 工具 `Read`：`{"path": "/tmp/BlackBox/app/src/main/java/top/niunaijun/blackboxa/view/main/BlackBoxLoader.kt", "offset": 90, "limit": 50}`

- 工具 `Grep`：`{"pattern": "externalNativeBuild|ndk", "path": "/tmp/BlackBox/Bcore", "glob": "**/*.gradle"}`
- 工具 `Read`：`{"path": "/Users/juln/Desktop/workspace/byd-apps/virtual-container/gradle.properties"}`

- 工具 `UpdateCurrentStep`：`{"current_step": "整理接入阻塞点报告", "final_summary": "对照 `/tmp/BlackBox` 2.1.0 与 `/Users/juln/Desktop/workspace/byd-apps/virtual-container` 后，**先解决 Gradle/仓库与 AGP 8 废弃 DSL、为各库补 `namespace`、在 settings 加 JitPack、`pine-core` 的 NDK（`-Werror`/ABI）再接入模块链**，最后合并 Bcore Manifest 并在 Application 里 `doAttachBaseContext`/`doCreate`；**targetSdk 34 会触发 FGS 类型、高危权限与 LauncherActivity `exported` 等合并/ lint 问题**；运行时仍受 README 5–12 与宿主 `BlackBoxRuntimeAdapter`（API≤32）限制，**能编过不等于 Android 13/14 可跑**。", "completed_subtitle": "完成 BlackBox 接入阻塞分析"}`

### 助手

## 结论概览

宿主工程是 **AGP 8.2.2 + Gradle 8.2 + Java/Kotlin 17 + compile/targetSdk 34** 的单模块 App；BlackBox 2.1.0 是 **AGP 4.0.1 + Gradle 6.5 + Java 8 + compileSdk 28–30** 的 7 模块子工程。把 **Bcore 链**接到宿主时，最先卡住的通常是 **Gradle 配置现代化、NDK/ABI、android-mirror 的 AIDL/AP**，其次是 **Manifest 合并（targetSdk 34）**；能 `assembleDebug` 并不等于在 Android 13/14 上可运行（见下文运行时边界）。

---

## 一、Gradle / 工程结构阻塞点

| 阻塞点 | 证据路径 | 建议 |
|--------|----------|------|
| **工具链代差** | `/tmp/BlackBox/build.gradle`（AGP 4.0.1、`jcenter()`）、`/tmp/BlackBox/gradle/wrapper/gradle-wrapper.properties`（Gradle 6.5） | **不要**把 BlackBox 根 `buildscript` 并进宿主；只 vendoring 子模块，统一用 `/Users/juln/Desktop/workspace/byd-apps/virtual-container/build.gradle.kts` 的 AGP 8.2.2。 |
| **AGP 8 已删除的 DSL** | `/tmp/BlackBox/Bcore/build.gradle`、`black-hook/build.gradle`、`black-fake/build.gradle`、`app/build.gradle` 中的 `dexOptions`、`aaptOptions`/`useNewCruncher`、`lintOptions` | 接入前删掉或迁移为 `lint {}`；`aaptOptions` 已无等价项。 |
| **`namespace` 缺失** | 各模块仅有 `package=`：`/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml` 等，无 `namespace` | AGP 8 库模块**必须**在各自 `build.gradle` 补 `namespace`（与 manifest `package` 对齐），否则配置阶段即失败。 |
| **仓库策略冲突** | 宿主 `/Users/juln/Desktop/workspace/byd-apps/virtual-container/settings.gradle.kts` 的 `FAIL_ON_PROJECT_REPOS`；BlackBox 依赖 JitPack：`/tmp/BlackBox/build.gradle` | 在宿主 `dependencyResolutionManagement.repositories` 增加 `https://jitpack.io`；子模块内不要再写 `repositories {}`。 |
| **外部依赖** | `/tmp/BlackBox/Bcore/build.gradle` → `me.weishu:free_reflection:3.0.1`、`com.github.CodingGay.BlackReflection:core:1.1.2`；`/tmp/BlackBox/android-mirror/build.gradle` → `compiler:1.1.2` | 保持版本或统一到可解析的 JitPack tag；**android-mirror 必须保留 annotationProcessor**。 |
| **模块拓扑（不可只拷 Bcore）** | `/tmp/BlackBox/settings.gradle` | 宿主 `settings.gradle.kts` 需按依赖顺序 `include` 共 7 个模块（见文末最小顺序）。 |
| **Groovy vs KTS** | BlackBox 全 Groovy；宿主 KTS | 可先保留子模块 `.gradle`（Groovy），宿主 `app/build.gradle.kts` 用 `implementation(project(":Bcore"))`。 |
| **堆内存** | 宿主 `/Users/juln/Desktop/workspace/byd-apps/virtual-container/gradle.properties` 仅 `-Xmx2048m`；BlackBox 多处 `javaMaxHeapSize "4g"` | 编译 Bcore 链时建议 `org.gradle.jvmargs=-Xmx4096m` 或以上，避免 dex/javac OOM。 |
| **主 dex 方法数** | Bcore 体量极大，宿主未开 multidex：`/Users/juln/Desktop/workspace/byd-apps/virtual-container/app/build.gradle.kts` | 首次全量链接后可能出现 *Cannot fit requested classes in a single dex*；在 `app` 加 `multiDexEnabled = true` 与 `androidx.multidex:multidex`。 |

---

## 二、Java / 编译 API 阻塞点

| 阻塞点 | 证据路径 | 建议 |
|--------|----------|------|
| **Java 8 → 17** | Bcore 各模块 `JavaVersion.VERSION_1_8`；宿主 Java 17 | 子模块 `compileOptions`/`kotlinOptions` 可与宿主对齐 17；BlackBox 源码一般为 8 语法，通常可过编译。 |
| **BlackReflection 代码生成** | `/tmp/BlackBox/android-mirror/src/main/java/black/**` 大量 `@BClassName`；`/tmp/BlackBox/android-mirror/build.gradle` 的 `annotationProcessor` | 先单独 `:android-mirror:compileDebugJavaWithJavac`；失败则查 AP 与 JDK 17、JitPack 产物。 |
| **consumer ProGuard 命名** | `/tmp/BlackBox/Bcore/consumer-rules.pro` 含 `-keep class mirror.**` | 与生成包 `black.**` 不一致，**不挡编译**；将来开 R8 再改规则。 |
| **compileSdk 34 vs 引擎测试矩阵** | `/tmp/BlackBox/README.md`（5.0–12.0，建议 targetSdk≤28） | 库可 `compileSdk = 34` 过编译，但 hidden API / 系统行为在 33/34 **运行时不保证**；宿主 `/Users/juln/Desktop/workspace/byd-apps/virtual-container/app/src/main/java/com/byd/virtualcontainer/runtime/VirtualRuntime.kt` 已写 API>32 为 UNSUPPORTED。 |

---

## 三、Manifest / 合并阻塞点（targetSdk 34 尤甚）

| 阻塞点 | 证据路径 | 建议 |
|--------|----------|------|
| **必须合并整份 Bcore Manifest** | `/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml`（约 151 个 `<activity>`、103 个 `<service>`、大量权限） | 通过 `implementation(project(":Bcore"))` 自动合并；**不能**只用宿主现有 2 个 Stub（`/Users/juln/Desktop/workspace/byd-apps/virtual-container/app/src/main/AndroidManifest.xml` 的 `StubActivity`/`StubActivityP1`）。 |
| **`android:exported` 缺失** | 仅 `.app.LauncherActivity` 无 `exported`（约 371–373 行） | targetSdk≥31 合并常报错；补 `android:exported="false"`（或 `tools:node` 覆盖）。 |
| **前台服务类型（API 34）** | 有 `FOREGROUND_SERVICE`（约 314 行），Manifest 中**无** `foregroundServiceType` | targetSdk 34 合并/lint 易失败；给实际走 FGS 的 service（如 `DaemonService` 等）补类型与配套权限，或暂降宿主 `targetSdk` 仅用于验证编译（产品策略另议）。 |
| **高危/商店敏感权限** | `MANAGE_EXTERNAL_STORAGE`、`REQUEST_INSTALL_PACKAGES`、`PACKAGE_USAGE_STATS` 等 | 一般不挡 debug 编译，但 Play/企业合规与 Android 14 行为会变严；按需删减或 `tools:node="remove"` 做「能编过」的最小集。 |
| **`${applicationId}` 占位** | Provider authorities（约 335、342 行） | 合并进 `com.byd.virtualcontainer` 后会替换，无需改库内常量。 |
| **多进程名** | `/tmp/BlackBox/Bcore/src/main/res/values/strings.xml` → `black_box_service_name` = `:black`；大量 `:p0`…`:pN` | 合并即可；注意与宿主进程调试、ANR 策略分开看（非编译阻塞）。 |
| **权限重复** | 宿主已有 `QUERY_ALL_PACKAGES`；Bcore 也有（约 330 行） | 合并去重即可。 |

参考宿主初始化缺口：`VirtualContainerApplication.kt` 只有 `onCreate`，**未** `attachBaseContext` 调 BlackBox（官方在 `/tmp/BlackBox/README.md`、`/tmp/BlackBox/app/src/main/java/top/niunaijun/blackboxa/view/main/BlackBoxLoader.kt` 的 `doAttachBaseContext` / `doCreate`）。

---

## 四、Native / NDK 阻塞点

| 阻塞点 | 证据路径 | 建议 |
|--------|----------|------|
| **pine-core：`-Werror`** | `/tmp/BlackBox/Bcore/pine-core/build.gradle` 的 `cFlags '-Wall -Wextra -Werror ...'` | NDK r26+ / API 34 下易 **native 编译失败**；先放宽为 `-Wno-error` 或按告警逐条修。 |
| **pine-core：ABI 仅 arm + x86** | `/tmp/BlackBox/Bcore/pine-core/src/main/cpp/CMakeLists.txt` 的 `else()` → `FATAL_ERROR`（**无 x86_64**） | 宿主 `app` 未设 `abiFilters` 时 AGP 常编 **x86_64** 模拟器 → CMake 直接失败；在 **app 与 pine-core/Bcore** 统一 `abiFilters` 为 `arm64-v8a`（车机）或仅保留 `arm64-v8a`+`armeabi-v7a`。 |
| **Bcore 与 pine ABI 不一致** | `/tmp/BlackBox/Bcore/build.gradle` 含 `x86`；pine 无 x86_64 | 与上一条一并统一 ABI，避免「pine 编不过 / blackbox.so abi 不一致」。 |
| **两套 CMake** | `/tmp/BlackBox/Bcore/src/main/cpp/CMakeLists.txt`（`blackbox`）、pine 的 `CMakeLists.txt`（`pine`） | 先 `:Bcore:pine-core:externalNativeBuildDebug` 再 `:Bcore:externalNativeBuildDebug`。 |
| **CMake 版本** | `cmake_minimum_required(VERSION 3.4.1)` | 过旧可能告警；可升到 3.22.1+（AGP 8 默认 bundled CMake）。 |
| **无预编译 .so** | 仓库内几乎无 `libs/*.jar`（仅 assets 里 jar） | **必须本机 NDK 编出** `libpine.so`、`libblackbox.so`，无法跳过 native 步骤。 |

BlackBox 官方按架构拆 App（`/tmp/BlackBox/app/build.gradle` 的 `BlackBox32`/`BlackBox64` `abiFilters`），与「单 APK 全 ABI」宿主模型冲突，需在宿主侧做同样策略。

---

## 五、与当前宿主代码的衔接点（非编译但接入必做）

| 文件 | 说明 |
|------|------|
| `/Users/juln/Desktop/workspace/byd-apps/virtual-container/app/src/main/java/com/byd/virtualcontainer/runtime/VirtualRuntime.kt` | `BlackBoxRuntimeAdapter` 仅检测 `top.niunaijun.blackbox.BlackBoxCore` 类且 **SDK≤32** 才 READY；targetSdk 34 宿主在 33/34 设备上仍会显示不支持（设计如此）。 |
| `/Users/juln/Desktop/workspace/byd-apps/virtual-container/README.md` | 与 BlackBox 2.1.0 文档一致：不含确认可用的 13/14 引擎。 |
| `/tmp/BlackBox/app/src/main/java/top/niunaijun/blackboxa/app/AppManager.kt` + `BlackBoxLoader.kt` | 最小运行时桥接参考（`ClientConfiguration.getHostPackageName()` 等）。 |

---

## 六、最小接入顺序（建议只做「能编过」闭环）

1. **宿主仓库**  
   - 改 `/Users/juln/Desktop/workspace/byd-apps/virtual-container/settings.gradle.kts`：加 JitPack；`include` 与 `/tmp/BlackBox/settings.gradle` 相同的 7 模块（源码可放在例如 `virtual-container/third_party/BlackBox/...` 或 `include` 指向 `/tmp/BlackBox` 的相对路径）。  
   - 视情况加大 `/Users/juln/Desktop/workspace/byd-apps/virtual-container/gradle.properties` 堆内存。

2. **自底向上改子模块 Gradle（不碰业务 Java 亦可先编）**  
   - `Bcore:black-hook` → `black-fake` → `pine-core`（先解决 ABI + `-Werror`）→ `pine-xposed` → `android-mirror`（AIDL 白名单）→ `pine-xposed-res` → `Bcore`。  
   - 每个库：`namespace`、删废弃 DSL、`compileSdk = 34`（或与宿主一致）。

3. **android-mirror 专项**  
   - 路径：`/tmp/BlackBox/android-mirror/build.gradle`  
   - AGP 8 将 `aidlPackageWhiteList` 迁为 `aidl { … }` / `aidlPackagedList`（以当前 AGP 8.2 文档为准）；`buildFeatures { aidl = true }`。  
   - 验证 `annotationProcessor "com.github.CodingGay.BlackReflection:compiler:1.1.2"`。

4. **链接 Bcore**  
   - `/Users/juln/Desktop/workspace/byd-apps/virtual-container/app/build.gradle.kts`：`implementation(project(":Bcore"))`（路径 alias 与 `settings` 一致）。  
   - `defaultConfig { ndk { abiFilters += listOf("arm64-v8a") } }`（按真机调整）；必要时 `multiDexEnabled = true`。

5. **Manifest 最小补丁（仅为 targetSdk 34 合并过线）**  
   - 在宿主 manifest 用 `tools:replace`/`merge` 规则处理 `LauncherActivity` 的 `exported`、FGS `foregroundServiceType`（或先对引擎 manifest 打补丁副本再引用）。

6. **Application 生命周期（编过后联调）**  
   - 在 `/Users/juln/Desktop/workspace/byd-apps/virtual-container/app/src/main/java/com/byd/virtualcontainer/VirtualContainerApplication.kt` 增加 `attachBaseContext` → `BlackBoxCore.get().doAttachBaseContext(...)`，`onCreate` → `doCreate()`（照 `/tmp/BlackBox/README.md`）。

7. **再实现** `BlackBoxRuntimeAdapter.launch()` → `BlackBoxCore.get().installPackageAsUser` / `launchApk`（入口类 `/tmp/BlackBox/Bcore/src/main/java/top/niunaijun/blackbox/BlackBoxCore.java`）。

---

## 七、模块依赖与关键文件索引

```
black-hook
  └─ black-fake
       ├─ android-mirror (+ BlackReflection AP, AIDL)
       └─ pine-core (native: libpine.so)
            └─ pine-xposed (compileOnly pine-core)
                 └─ pine-xposed-res
                      └─ Bcore (+ native: libblackbox.so, 巨型 AndroidManifest.xml)
                           └─ virtual-container :app
```

| 模块 | Gradle | Manifest |
|------|--------|----------|
| black-hook | `/tmp/BlackBox/Bcore/black-hook/build.gradle` | `.../black-hook/src/main/AndroidManifest.xml` |
| black-fake | `/tmp/BlackBox/Bcore/black-fake/build.gradle` | `.../black-fake/src/main/AndroidManifest.xml` |
| pine-core | `/tmp/BlackBox/Bcore/pine-core/build.gradle` | `.../pine-core/src/main/AndroidManifest.xml` |
| pine-xposed | `/tmp/BlackBox/Bcore/pine-xposed/build.gradle` | `.../pine-xposed/src/main/AndroidManifest.xml` |
| pine-xposed-res | `/tmp/BlackBox/Bcore/pine-xposed-res/build.gradle` | `.../pine-xposed-res/src/main/AndroidManifest.xml` |
| android-mirror | `/tmp/BlackBox/android-mirror/build.gradle` | `.../android-mirror/src/main/AndroidManifest.xml` |
| Bcore | `/tmp/BlackBox/Bcore/build.gradle` | `/tmp/BlackBox/Bcore/src/main/AndroidManifest.xml` |

---

**优先级总结（只论「最可能先红」）：**  
① 子模块 AGP8 + `namespace` + 去废弃 DSL + JitPack  
② `pine-core` NDK（ABI 过滤、`-Werror`、无 x86_64）  
③ `android-mirror` AIDL 白名单 + BlackReflection AP  
④ 合并 Bcore Manifest 在 **targetSdk 34** 下的 FGS / `exported`  
⑤ App multidex + 统一 ABI  
⑥ Application 初始化与 `BlackBoxRuntimeAdapter` 桥接（编过后才能验证运行，且 API 33/34 与官方支持范围仍不 match）。
