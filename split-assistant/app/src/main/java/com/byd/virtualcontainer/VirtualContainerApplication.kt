package com.byd.virtualcontainer

import android.app.Application
import com.byd.virtualcontainer.diagnostics.Diagnostics
import com.byd.virtualcontainer.runtime.BlackBoxRuntimeAdapter
import com.byd.virtualcontainer.runtime.VirtualRuntime
import com.byd.virtualcontainer.storage.ApkImportRepository
import com.byd.virtualcontainer.storage.VirtualPackageStore
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.configuration.ClientConfiguration
import java.io.File

class VirtualContainerApplication : Application() {
    lateinit var runtime: VirtualRuntime
        private set

    lateinit var packageStore: VirtualPackageStore
        private set

    lateinit var apkRepository: ApkImportRepository
        private set

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        runCatching {
            BlackBoxCore.get().doAttachBaseContext(
                this,
                object : ClientConfiguration() {
                    override fun getHostPackageName(): String = packageName

                    override fun requestInstallPackage(file: File): Boolean = false
                },
            )
        }.onFailure {
            android.util.Log.e("SplitDiag", "attachBaseContext failed", it)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Diagnostics.init(this)
        packageStore = VirtualPackageStore(this)
        apkRepository = ApkImportRepository(this, packageStore)
        Diagnostics.breadcrumb(
            "runtime.store",
            "packages=${packageStore.getAll().joinToString { it.packageName }}",
        )
        runCatching { BlackBoxCore.get().doCreate() }
            .onSuccess { Diagnostics.breadcrumb("runtime.doCreate", "ok") }
            .onFailure { Diagnostics.breadcrumb("runtime.doCreate.fail", it.stackTraceToString().take(800)) }
        runtime = BlackBoxRuntimeAdapter(this).also { it.initialize() }
        Diagnostics.breadcrumb(
            "runtime",
            "state=${runtime.status.state} detail=${runtime.status.detail}",
        )
        Diagnostics.snapshot(this, "after-init")
    }
}
