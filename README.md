# byd-apps

个人开发的比亚迪车机应用，不是比亚迪官方项目。

这些应用面向比亚迪 DiLink 安卓车机，安装包请从对应项目的 Releases 页面下载。

## 超截（SuperShot）

悬浮截图工具：

- 单击悬浮圆圈，截取当前车机画面
- 调整截图范围
- 涂鸦、马赛克、箭头、空心方块、空心椭圆和文字
- 撤销和重做编辑操作
- 将选中的截图固定为可拖动、可删除的置顶浮层

下载 APK：

https://github.com/z-juln/byd-apps/releases

## 77 宠物

比亚迪车机上的宠物应用，为车机提供一个可互动的宠物体验。

下载 APK：

https://github.com/z-juln/77-pet-app/releases

该项目 Releases 中的 Android 版本就是比亚迪车机版。

## 分屏适配助手（SplitPatcher）

无需 ADB、无需 Root 的比亚迪车机 APK 元数据修改与本地重签名工具：

- 直接扫描已安装的第三方应用（支持单包与多包 Split APK）或从本地选择 APK
- 增量注入比亚迪 DiLink 7.0 原生分屏元数据（`BYD_SUPPORT_SPLIT_ACTIVITY`）、允许自由缩放、沉浸式全屏、小窗默认宽高、画中画与强制横屏
- 一键修改、重签名并安装，首次修改自动备份原版 APK，支持基于原版二次修改与一键恢复原版
- 提供高级编辑模式（XML 语法高亮、实时校验、红色波浪线提示与生成前校验）

下载 APK：

https://github.com/z-juln/byd-apps/releases

## 虚拟容器 MVP

不使用 ADB、不修改 BYD 系统白名单、不卸载原 App 的 APK 容器验证工程。当前版本已接入 BlackBox 兼容实验桥，并在 API 34 模拟器验证宿主与后台服务可启动；真实车机和第三方 APK 仍需逐项验证。

工程说明：[virtual-container/README.md](./virtual-container/README.md)

## 贡献与发布

开发规范与每次发布流程（版本号、打 Tag、GitHub Release）请见 [CONTRIBUTING.md](./CONTRIBUTING.md)。
