# 贡献与发布指南

欢迎为 `byd-apps` 仓库贡献代码或维护应用。为保证各应用在比亚迪车机与手机端都能稳定运行、并能被应用内「检查更新」正确识别，开发与发布请遵循以下规范。

## 1. 仓库结构

每个独立应用放在仓库根目录下的单独子目录中（例如 `supershot/`、`split-patcher/`），根目录 `README.md` 统一维护各应用的简介与下载入口。

## 2. 开发注意事项

- **多端响应式适配**：
  - 车机横屏（宽屏，`>= 720dp`）与手机竖屏（窄屏，`< 720dp`）均需可用，避免在小屏下出现按钮挤压、文字截断或无法点击。
  - 推荐使用 Android 资源限定符拆分布局（如 `res/layout/` 负责手机/窄屏，`res/layout-w720dp/` 负责车机/平板双栏）。
- **关于与更新检测**：
  - 应用内「关于」页面需标明作者、开源仓库地址与当前版本号。
  - 需支持检测 GitHub Releases 新版本，并在发现新版本时向用户展示**更新说明（Release Notes）**与下载入口；同时提供「更新日志」查看能力。
- **敏感与临时文件**：
  - 严禁提交 `local.properties`、`*.jks`、`*.keystore`、`.gradle/`、`build/` 等本地配置、签名密钥或构建产物。

## 3. Agent 对话记录

后续 Agent 开发时，要把当前对话自动补充进仓库，方便换电脑或换会话后接着做。不需要等用户再次提出导出。

记录目录：`docs/agent-conversations/`

- 入口是 `docs/agent-conversations/README.md`。开始接手时先读这份交接说明，再读对应的对话文件。
- 同一段对话只维护一个 Markdown 文件。已有文件就在末尾追加，没有就新建。
- 文件名使用对话主题或已有文件名。主对话继续写在 `split-assistant-main.md`，直到这段工作结束并另开新对话。
- 按时间顺序追加：用户原话、助手对用户的回复、影响结论的命令和结果、改过的文件、验证结果。
- 每完成一项用户请求后追加一次。用户要求导出、换机继续、提交或结束当前工作时，再把尚未写入的内容补全。
- 追加后同步更新 `README.md`：当前进度、未完成事项、相关文件索引、最新提交。
- 不写密钥、令牌、密码、账号凭据和完整的内部系统提示。过长的工具输出只保留命令和关键结果。
- 对话记录默认只写入工作区。用户没有要求提交时，不要单独为这次追加去提交。

## 4. 提交规范

提交信息建议采用以下格式：

```text
<类型>：[<应用目录名或 root>] <简明描述>
```

常见类型：`新增`、`修复`、`优化`、`更新`、`文档`。例如：

- `新增：[split-patcher] 适配手机端窄屏双 Tab 布局`
- `修复：[supershot] 长按来源页的退出按钮结束应用`
- `文档：[root] 新增贡献与发布指南`

## 5. 每次发布标准流程（必做）

每次发布新版本时，**必须按顺序完成以下步骤**：

1. **递增版本号**
   - 修改对应应用 `app/build.gradle.kts` 中的 `versionCode`（+1）和 `versionName`（遵循语义化版本，如 `1.0.1`）。
   - 如应用内置兜底更新日志（如 `BUILTIN_CHANGELOG`），同步补充本次版本说明。
2. **构建与验证**
   - 本地执行 Gradle 构建，确认无报错并生成最终 APK：
     ```bash
     ./gradlew clean assembleDebug
     ```
   - 在模拟器或真机上安装验证核心功能，同时检查**车机横屏**与**手机竖屏**两套布局交互是否正常。
3. **重命名发布产物**
   - 将待上传的 APK 命名为 `<app-name>-v<versionName>.apk`（例如 `split-patcher-v1.0.1.apk`）。
4. **提交并推送代码**
   - `git add` 相关源码与文档（确认 `git status` 无误提交文件），`git commit` 并 `git push origin master`。
5. **打 Git Tag 并推送**
   - Tag 命名规范：`<app-name>-v<versionName>`（例如 `split-patcher-v1.0.1`），以便多应用共存且能被各应用的更新检测逻辑准确识别：
     ```bash
     git tag -a split-patcher-v1.0.1 -m "分屏适配助手 1.0.1"
     git push origin split-patcher-v1.0.1
     ```
6. **发布 GitHub Release**
   - 使用 `gh release create`（或 GitHub 网页端）基于该 Tag 创建 Release：
     - **标题**：`<应用中文名> <versionName>`（例如 `分屏适配助手 1.0.1`）
     - **正文（Release Notes）**：清晰列出面向用户的更新说明（应用内弹窗会直接展示这段内容）
     - **附件**：上传对应版本的 `.apk` 文件
   - 示例命令：
     ```bash
     gh release create split-patcher-v1.0.1 \
       split-patcher/app/build/outputs/apk/debug/split-patcher-v1.0.1.apk \
       --title "分屏适配助手 1.0.1" \
       --notes "## 更新说明
     - ..."
     ```
