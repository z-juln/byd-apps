# 换机继续用的交接说明

导出时间：2026-12-13 19:02（UTC+8）

这份目录保存本仓库相关的 Agent 对话，方便换电脑后接着做。

## 当前进度

- 仓库：`https://github.com/z-juln/byd-apps.git`
- 分支：`master`
- 最新提交：`557ad25` 修复：[split-assistant] 车机多用户下子应用窗口和输入法不再把进程打死。
- 应用：`split-assistant`，包名 `com.byd.splitassistant`
- 版本仍是 `0.0.5-alpha`，`versionCode = 7`。未要求升版本，也未打 tag、未发 GitHub release。
- 2026-12-13 诊断包：`/Users/juln/Downloads/split-assistant-diag-20261213-180231.zip`
- 根因：车机多用户（user=10）下，guest 窗口 `addToDisplayAsUser` 仍带虚拟 userId=0，WMS 报 `requested userId is not valid`，闪查 resume 即崩。
- 代码已改：`IWindowSessionProxy` 把 userId 改写为 `getHostUserId()`；JobScheduler 代理返回 null 时不再 NPE。
- 18:37 车机诊断：新包装上后闪查仍因 `requested userId is not valid` 崩溃，日志没有 `guest.window.user.rewrite`。
- 18:51 车机确认：闪查能出界面；获焦后因 IME `INTERACT_ACROSS_USERS_FULL` 崩。`一个` 加固 so `SIGBUS(0xdead7001)` 杀 `:p0`。
- 车机确认闪查可用。18:55 包含窗口 userId 与 IME 跨用户修复。
- 19:00 诊断：`一个` 在 `makeApplication` 里被加固 so 主动 `SIGBUS` 到 `0xdead7001`。初始 dex 没有 `CoreComponentFactory`。

## 还没做完的事

- `一个`（`com.hihanhan.one.rt45`）加固壳拒绝容器，需要单独做壳兼容，现有 Java hook 盖不住。
- 版本仍是 `0.0.5-alpha` / `versionCode=7`。未打 tag，未发 GitHub release。
- 用户未要求提交前，不要提交本轮修复。
- 全屏拖回分屏时主面板任务片段绘制超时 / SystemUI 崩溃（用户 413）仍未修。
- `split-assistant/TODO.md` 记录后续事项：本地应用、确认大部分应用可用、内外应用数据共用。

车机 18:44 的解锁查询崩溃已经改过：查询改用当前车机用户，权限失败时按已解锁继续。子应用启动失败或一直没有出现页面时，会回到应用面板，并保留另一侧页面。

落地预览已按面板当前在屏幕上的位置和宽度来画。关闭一侧应用后，留下的应用会回到自己的面板，另一侧显示应用面板。

为了给模拟器安装腾出空间，部分 `files/virtual-apks/*/base.apk` 与模块缓存曾备份到 `/tmp/split-emu-apk-backup/`；换机后该临时目录可能已不在。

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

- adb：`/opt/homebrew/share/android-commandlinetools/platform-tools/adb`（若本机未装，改用 Android SDK platform-tools）
- JDK：Android Studio JBR `/Applications/Android Studio.app/Contents/jbr/Contents/Home`（Homebrew `openjdk@17` 当前不可用）
- 构建：在 `split-assistant` 目录执行 `./gradlew :app:assembleDebug`（需完整 NDK）
- 调试包：`split-assistant/app/build/outputs/apk/debug/app-debug.apk`

## 文件

- [主对话](split-assistant-main.md)：从 2026-11-17 的车机主题问题，一直到 2026-12-13 的闪查 BadToken / userId 修复。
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
