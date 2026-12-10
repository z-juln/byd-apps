package com.byd.virtualcontainer.runtime

import android.content.Context
import android.content.Intent
import com.byd.virtualcontainer.diagnostics.Diagnostics
import com.byd.virtualcontainer.model.ContainerSizeProfile
import com.byd.virtualcontainer.model.VirtualPackageRecord
import java.io.File
import top.niunaijun.blackbox.core.env.ContainerWindowConfig

enum class RuntimeState {
    READY,
    UNSUPPORTED,
    ERROR,
}

data class RuntimeStatus(
    val state: RuntimeState,
    val title: String,
    val detail: String,
)

interface VirtualRuntime {
    val status: RuntimeStatus

    fun initialize()

    fun install(packageRecord: VirtualPackageRecord): Result<Unit>

    fun launch(
        packageRecord: VirtualPackageRecord,
        profile: ContainerSizeProfile,
        splitEmbedded: Boolean = false,
    ): Result<Unit>

    fun prepareEmbeddedLaunchIntent(packageRecord: VirtualPackageRecord): Result<Intent>

    fun uninstall(packageRecord: VirtualPackageRecord): Result<Unit>
}

class BlackBoxRuntimeAdapter(
    private val context: Context,
) : VirtualRuntime {
    override var status: RuntimeStatus = RuntimeStatus(
        state = RuntimeState.UNSUPPORTED,
        title = "虚拟运行时未就绪",
        detail = "正在初始化虚拟容器运行时…",
    )
        private set

    override fun initialize() {
        val sdk = android.os.Build.VERSION.SDK_INT
        status = runCatching {
            val pm = top.niunaijun.blackbox.BlackBoxCore.getBPackageManager()
            val available = pm.isServiceAvailable
            val pkgs = pm.getInstalledPackages(0, 0)
            Diagnostics.breadcrumb(
                "runtime.init",
                "pmAvailable=$available reason=${pm.unavailableReason()} installed=${pkgs.joinToString { it.packageName }}",
            )
            RuntimeStatus(
                state = RuntimeState.READY,
                title = "虚拟容器已就绪",
                detail = "API $sdk · 支持 1/1、1/2、1/3、2/3 拖拽分屏与位置记忆",
            )
        }.getOrElse { error ->
            Diagnostics.breadcrumb("runtime.init.fail", error.stackTraceToString().take(800))
            RuntimeStatus(
                state = RuntimeState.UNSUPPORTED,
                title = "当前设备暂不支持虚拟启动",
                detail = "API $sdk · 初始化失败：${error.message ?: error.javaClass.simpleName}",
            )
        }
    }

    override fun install(packageRecord: VirtualPackageRecord): Result<Unit> {
        if (packageRecord.packageName == context.packageName) {
            return Result.failure(IllegalArgumentException("不能把分屏助手自己安装进容器"))
        }
        if (status.state != RuntimeState.READY) {
            return Result.failure(IllegalStateException(status.detail))
        }
        return runCatching {
            Diagnostics.breadcrumb(
                "install.begin",
                "pkg=${packageRecord.packageName} apk=${packageRecord.apkPath} paths=${packageRecord.apkPaths.size}",
            )
            val result = top.niunaijun.blackbox.BlackBoxCore.get()
                .installPackageAsUser(File(packageRecord.apkPath), 0)
            checkNotNull(result) { "虚拟安装失败：包服务无返回" }
            check(result.success) { result.msg ?: "虚拟安装失败" }
            Diagnostics.breadcrumb("install.ok", "pkg=${packageRecord.packageName} msg=${result.msg}")
        }.onFailure {
            Diagnostics.breadcrumb("install.fail", "${packageRecord.packageName} ${it.message}")
        }
    }

    override fun launch(
        packageRecord: VirtualPackageRecord,
        profile: ContainerSizeProfile,
        splitEmbedded: Boolean,
    ): Result<Unit> {
        if (packageRecord.packageName == context.packageName) {
            return Result.failure(IllegalArgumentException("不能在容器里启动分屏助手自己"))
        }
        if (status.state != RuntimeState.READY) {
            return Result.failure(IllegalStateException(status.detail))
        }
        if (!top.niunaijun.blackbox.BlackBoxCore.getBPackageManager().isServiceAvailable) {
            val reason = top.niunaijun.blackbox.BlackBoxCore.getBPackageManager().unavailableReason()
            return Result.failure(IllegalStateException("虚拟包服务不可用：$reason"))
        }
        return runCatching {
            ContainerWindowConfig.save(
                context,
                profile.widthDp,
                profile.heightDp,
                profile.densityDpi,
                profile.toConfiguration().orientation,
                splitEmbedded,
            )
            check(top.niunaijun.blackbox.BlackBoxCore.get().launchApk(packageRecord.packageName, 0)) {
                "找不到可启动入口：${packageRecord.packageName}"
            }
        }
    }

    override fun prepareEmbeddedLaunchIntent(packageRecord: VirtualPackageRecord): Result<Intent> {
        if (packageRecord.packageName == context.packageName) {
            return Result.failure(IllegalArgumentException("不能在容器里启动分屏助手自己"))
        }
        if (status.state != RuntimeState.READY) {
            return Result.failure(IllegalStateException(status.detail))
        }
        if (!top.niunaijun.blackbox.BlackBoxCore.getBPackageManager().isServiceAvailable) {
            val reason = top.niunaijun.blackbox.BlackBoxCore.getBPackageManager().unavailableReason()
            return Result.failure(IllegalStateException("虚拟包服务不可用：$reason"))
        }
        return runCatching {
            Diagnostics.snapshot(context, "prepare-${packageRecord.packageName}")
            val installed = top.niunaijun.blackbox.BlackBoxCore.get()
                .isInstalled(packageRecord.packageName, 0)
            Diagnostics.breadcrumb(
                "launch.prepareIntent.begin",
                "pkg=${packageRecord.packageName} installed=$installed " +
                    "pm=${top.niunaijun.blackbox.BlackBoxCore.getBPackageManager().isServiceAvailable}",
            )
            ContainerWindowConfig.save(context, 0, 0, 0, 0, true)
            val intent = top.niunaijun.blackbox.BlackBoxCore.get()
                .prepareLaunchApkIntent(packageRecord.packageName, 0)
            checkNotNull(intent) { "找不到可启动入口：${packageRecord.packageName}" }
            Diagnostics.breadcrumb(
                "launch.prepareIntent.detail",
                "action=${intent.action} component=${intent.component} flags=${intent.flags} extras=${intent.extras?.keySet()}",
            )
            intent
        }
    }

    override fun uninstall(packageRecord: VirtualPackageRecord): Result<Unit> {
        return runCatching {
            top.niunaijun.blackbox.BlackBoxCore.get()
                .uninstallPackage(packageRecord.packageName)
        }
    }
}
