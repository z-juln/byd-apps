# 换机继续用的交接说明

导出时间：2026-12-11 18:03（UTC+8）

这份目录保存本仓库相关的 Agent 对话，方便换电脑后接着做。

## 当前进度

- 仓库：`https://github.com/z-juln/byd-apps.git`
- 分支：`master`
- 最新提交：见本次提交。提交前的基线是 `d971d2f` 文档：[root] 保存 Agent 对话记录并约定后续自动追加
- 应用：`split-assistant`，包名 `com.byd.splitassistant`
- 版本仍是 `0.0.5-alpha`，`versionCode = 7`。未要求升版本，也未打 tag、未发 GitHub release。
- 最近交付的安装包：`/Users/juln/Downloads/split-assistant-0.0.5-alpha.apk`。这是本机路径，换电脑后需要重新编译，或从这台机器拷走。包内版本是 `0.0.5-alpha`，`versionCode=7`。
- `split-assistant/TODO.md` 记录后续事项：本地应用、确认大部分应用可用、内外应用数据共用。

## 还没做完的事

车机 18:44 的解锁查询崩溃已经改过：查询改用当前车机用户，权限失败时按已解锁继续。子应用启动失败或一直没有出现页面时，会回到应用面板，并保留另一侧页面。

落地预览已按面板当前在屏幕上的位置和宽度来画。模拟器上，右侧顶部手柄显示「右侧 · 1/3」，左侧顶部手柄显示「左侧 · 2/3」。

关闭一侧应用后，留下的应用会回到自己的面板，另一侧显示应用面板。模拟器上，关掉左侧面板后左侧显示应用面板；关掉右侧哔哩哔哩后，闪查仍在左侧，右侧显示应用面板，左侧没有变黑。车机没有连上，需要安装当前调试包后再确认。

还没修的问题：从全屏拖回分屏时，主面板任务片段可能等不到绘制完成。模拟器上，20:22 这次过渡约 5 秒后超时，SystemUI 随后因收到已经不在等待中的过渡而崩溃，界面回到应用列表。20:26 再次把分隔条拖到右侧边缘进入全屏后，屏幕显示系统桌面。用户要求先记录，这个问题留到换电脑后继续。用户当时没有写出具体现象，以上是按 20:22 的操作和随后复现记下的。

解锁查询修复、启动失败收回、落地预览修复、左侧黑屏修复和这次记录会随本次提交一起保存。版本仍是 `0.0.5-alpha`。

为了给模拟器安装腾出空间，网易云、优酷、DuckDuckGo、腾讯手机管家和维基百科的 `files/virtual-apks/*/base.apk` 备份在 `/tmp/split-emu-apk-backup/current/`，目前还没有拷回模拟器。VLC 的副本备份在 `/tmp/split-emu-apk-backup/preview/org.videolan.vlc/base.apk`，因空间不够也还没有拷回。这次为安装再次删掉的 WiFi万能钥匙、77 Pet、Organic Maps、应用宝、MT Manager 和 Gallery 副本备份在 `/tmp/split-emu-apk-backup/black/`，安装后剩余空间约 143M，没有拷回。哔哩哔哩模块缓存备份在 `/tmp/split-emu-apk-backup/preview-cache/bili-mod-cache.tar` 和 `/tmp/split-emu-apk-backup/black-cache/bili-mod-cache.tar`，设备上的这份缓存已删除。已安装的虚拟应用仍可从容器内副本启动。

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

- [主对话](split-assistant-main.md)：从 2026-11-17 的车机主题问题，一直到 2026-12-11 的全屏回到分屏问题记录。
- [问题截图](screenshots/)：2026-12-11 20:23 的应用列表、20:26 的双栏，以及进入全屏后出现的系统桌面。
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

随后用户要求先记录新的问题，再打包、提交并推送，不打 tag，不发 GitHub release。全屏回到分屏时的过渡超时和 SystemUI 崩溃已记在主对话用户 413，截图在 `screenshots/`。
