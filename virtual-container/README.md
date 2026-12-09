# 虚拟容器 MVP

这是一个独立的 Android 宿主 App，用于验证在不使用 ADB、不修改 BYD 系统白名单、不卸载原 App 的前提下管理第三方 APK。

## 当前能力

- 通过系统文件选择器导入单个 APK 或同包名的多个 Split APK。
- 将 APK 保存到宿主私有空间，不调用 `PackageInstaller`，不会覆盖系统中的同名 App。
- 保存虚拟应用元数据，并支持移除容器内的 APK 文件。
- 提供手机竖屏、半屏比例和自定义 `dp` 尺寸配置，配置会持久化。
- 内置 BlackBox 2.1.0 兼容实验桥、Stub 组件和宿主私有虚拟包目录。
- 在 API 34 模拟器上可启动宿主与 BlackBox 后台服务；导入后会尝试写入虚拟空间。

## 当前限制

公开的 BlackBox 2.1.0 文档主要标注支持 Android 5.0–12.0。本项目已将其按 API 30 编译并接入 API 34 宿主，但这只是兼容性实验，不能宣称完整支持 Android 13/14。

当前版本的「启动」按钮会在运行时可用时尝试启动访客应用；失败时会明确提示：

- 不会把 APK 安装到系统；
- 不会卸载或覆盖原 App；
- 不会修改 BYD 白名单；
- 不保证普通 APK、Split APK、权限、Provider 或强风控 App 已经能够在容器内启动；
- 当前容器尺寸配置会保存为运行参数，BlackBox 访客窗口的完整自由缩放仍需继续适配。

已在 BydShot API 34 模拟器验证宿主启动、BlackBox 服务启动和无 ADB 初始化流程。真实 BYD 车机仍需实机验证，尤其是后台服务限制、系统签名权限和厂商定制 Hook。

即使后续接入虚拟化引擎，也不能保证绕过 Play Integrity、TEE/硬件证明、原生反虚拟化检测或银行/支付类 App 的风控。

## 构建

```bash
JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home ./gradlew testDebugUnitTest assembleDebug
```

生成文件：

```text
app/build/outputs/apk/debug/app-debug.apk
```

## 后续路线

1. 在真实 BYD Android 13/14 车机上验证普通 APK 的安装、启动和返回链路。
2. 补齐 Split APK 的完整虚拟安装，以及权限、Provider、通知和存储兼容。
3. 将容器尺寸配置接入访客 Activity 的实际窗口/Configuration；无 Root/无 ADB 时不承诺系统级真自由窗口。
