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
        }
    }

    override fun onCreate() {
        super.onCreate()
        Diagnostics.init(this)
        packageStore = VirtualPackageStore(this)
        apkRepository = ApkImportRepository(this, packageStore)
        runCatching { BlackBoxCore.get().doCreate() }
        runtime = BlackBoxRuntimeAdapter(this).also { it.initialize() }
        Diagnostics.breadcrumb(
            "runtime",
            "state=${runtime.status.state} detail=${runtime.status.detail}",
        )
    }
}
