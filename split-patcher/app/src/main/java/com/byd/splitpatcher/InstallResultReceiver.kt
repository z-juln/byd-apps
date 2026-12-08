package com.byd.splitpatcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast

class InstallResultReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_INSTALL_FEEDBACK = "com.byd.splitpatcher.INSTALL_FEEDBACK"
        const val EXTRA_SUCCESS = "extra_success"
        const val EXTRA_MESSAGE = "extra_message"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val rawMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(confirmIntent)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                val msg = "✅ 安装成功！现在可以直接使用车机原生分屏。"
                notifyUi(context, true, msg)
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                val msg = "❌ 签名冲突 ($rawMessage)：请先卸载原版应用再安装；若为系统预装应用，则无法卸载原签名，无 Root 下不能替换。"
                notifyUi(context, false, msg)
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                val msg = "⚠️ 已取消安装。"
                notifyUi(context, false, msg)
            }
            else -> {
                val msg = "❌ 安装失败 (code=$status): $rawMessage"
                notifyUi(context, false, msg)
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun notifyUi(context: Context, success: Boolean, message: String) {
        val feedback = Intent(ACTION_INSTALL_FEEDBACK).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_SUCCESS, success)
            putExtra(EXTRA_MESSAGE, message)
        }
        context.sendBroadcast(feedback)
    }
}
