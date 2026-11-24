# byd-apps

个人开发的比亚迪车机应用，不是比亚迪官方项目。

这些应用面向比亚迪 DiLink 安卓车机，用来补一些日常使用里自己需要的功能。

## 应用

### 超截（SuperShot）

悬浮截图工具。单击圆圈截取当前画面，调整范围后可以涂鸦、打码、画箭头、空心方块、空心椭圆和文字，也可以把选区固定在屏幕上。

- 代码：https://github.com/z-juln/byd-apps
- 作者：https://github.com/z-juln
- 工程目录：`supershot/`
- 包名：`com.supershot.app`

长按悬浮圆圈可以打开作者主页和这份代码。退出应用使用通知栏里的「退出」。

## 构建

在 `supershot/` 目录使用 JDK 17：

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
./gradlew assembleDebug
```

调试包输出在 `supershot/app/build/outputs/apk/debug/app-debug.apk`。

安装后需要允许显示在其他应用上层，并在系统弹窗里允许截屏。截屏授权在每次重新打开后都要确认一次。
