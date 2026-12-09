package com.byd.virtualcontainer.model

data class VirtualPackageRecord(
    val packageName: String,
    val label: String,
    val versionName: String,
    val apkPaths: List<String>,
    val installedAt: Long = System.currentTimeMillis(),
) {
    val apkPath: String
        get() = apkPaths.first()
}
