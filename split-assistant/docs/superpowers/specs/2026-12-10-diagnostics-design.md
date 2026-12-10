# 诊断版设计（已批准）

## 目标
车机无 adb 时，通过本地文件 + 关于页入口，二分 TaskFragment / BlackBox / 特定 APK。

## 能力
1. 崩溃落盘：主进程 + `:p*` → `files/diagnostics/crash-*.txt`，并尽量复制到 Downloads
2. 启动面包屑：`breadcrumb.log` 记录 prepareIntent → applyWct → startInTF / 降级路径
3. 关于页：降级启动开关（默认关）、导出诊断 zip、最近崩溃摘要
4. 版本：`0.0.3-diag` / versionCode 3

## 不做
不上报、开关关闭时行为与 0.0.2 一致。
