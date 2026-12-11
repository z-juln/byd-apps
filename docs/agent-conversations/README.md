# 换机继续用的交接说明

导出时间：2026-12-11 18:03（UTC+8）

这份目录保存本仓库相关的 Agent 对话，方便换电脑后接着做。

## 当前进度

- 仓库：`https://github.com/z-juln/byd-apps.git`
- 分支：`master`
- 最新提交：`bc21e2a` 修复：[split-assistant] 车机上子应用启动对象丢失后继续完成启动
- 应用：`split-assistant`，包名 `com.byd.splitassistant`
- 版本仍是 `0.0.5-alpha`，`versionCode = 7`。未要求升版本，也未打 tag、未发 GitHub release。
- 最近交付的安装包：`/Users/juln/Downloads/split-assistant-0.0.5-alpha.apk`。这是本机路径，换电脑后需要重新编译，或从这台机器拷走。
- `split-assistant/TODO.md` 记录后续事项：本地应用、确认大部分应用可用、内外应用数据共用。

## 还没做完的事

车机上打开子应用时，创建启动对象的调用会返回空，子应用进程随后退出。已改成返回空时改用已经保存或刚创建的对象继续启动，并已提交推送。

模拟器上重新打开闪查成功。车机上的失败在模拟器复现不了，需要在车机安装当前包后再打开一次确认。

车机诊断包：`/Users/juln/Downloads/splitassistantdiag20261211122555.zip`。设备是 OCEAN / BYD AUTO / Di150VCP，Android 14，联发科 MT8676，用户 10。

## 继续时要守住的约定

- 回复用简体中文。
- 用户没要求时不要提交。
- 用户没要求时不要升版本。
- 用户没要求时不要打 tag，也不要发 GitHub release。
- 提交说明沿用中文约定：`<type>：[<scope>] <description>`，并带 `AI-Co-Authored-By: Cursor` 和 `AI-Agent-LLM-By: Composer`。
- 已有 tag 没有 `v` 前缀，例如 `0.0.4`。
- 不要导入或启动宿主包名。
- 虚拟包启动失败时，不要回退到系统查询来维持后续流程。
- hook 里不要抛出未捕获异常。
- 启动路径要把失败表现出来。

## 本机工具路径

- adb：`/opt/homebrew/share/android-commandlinetools/platform-tools/adb`
- 模拟器：`/opt/homebrew/share/android-commandlinetools/emulator/emulator`，AVD `BydShot`，设备 `emulator-5554`
- 构建：在 `split-assistant` 目录执行 `./gradlew :app:assembleDebug --offline`
- JDK：`/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`
- 调试包：`split-assistant/app/build/outputs/apk/debug/app-debug.apk`

模拟器空间不够时，之前的做法是先备份再删除 `files/virtual-apks/com.netease.cloudmusic`、`files/virtual-apks/com.youku.phone`、`files/virtual-apks/com.duckduckgo.mobile.android`，安装后再拷回去。

## 文件

- [主对话](split-assistant-main.md)：从 2026-11-17 的车机主题问题，一直到 2026-12-11 的车机启动修复。
- 其他较短对话见下方索引。


- [临牌与停车场相关对话](b4664e4b.md)
- [查看本机 Codex 登录账号](ca37acfb.md)
- [Codex 账号与代理设置](abdbb60c.md)
- [简短问答](5676fb50.md)
- [询问当前模型](4870cb76.md)

主对话里的子任务记录：

- [subagent-1e38bdb6.md](subagent-1e38bdb6.md)
- [subagent-c038a54a.md](subagent-c038a54a.md)
- [subagent-dcf17886.md](subagent-dcf17886.md)

## 本次导出之后的请求

用户要求把 Agent 对话导出到仓库，以便换电脑接着做。导出文件写在 `docs/agent-conversations/`。

随后要求补充贡献指南，让后续 Agent 开发时自动把对话追加进这个目录。约定写在 `CONTRIBUTING.md` 的「Agent 对话记录」，并由 `AGENTS.md` 与 `.cursor/rules/agent-conversations.mdc` 在后续开发中自动执行。

用户要求提交并推送这些记录，同时带上 `split-assistant/TODO.md`。换电脑后拉取 `master` 即可继续。
