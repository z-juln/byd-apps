package com.supershot.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import java.io.File

enum class SaveStatus { SAVED, CANCELLED, FAILED }

object PendingSave {
    var file: File? = null
    var listener: ((SaveStatus) -> Unit)? = null
}

class SaveLocationActivity : Activity() {
    private var launched = false
    private var delivered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        launched = savedInstanceState?.getBoolean(KEY_LAUNCHED) == true
        if (PendingSave.file == null) {
            deliver(SaveStatus.FAILED)
            return
        }
        if (!launched) {
            launched = true
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/png"
                putExtra(Intent.EXTRA_TITLE, PendingSave.file?.name ?: "BYD.png")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            startActivityForResult(intent, REQUEST_TREE)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(KEY_LAUNCHED, launched)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Activity result contract is unnecessary for this one-shot picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        val file = PendingSave.file
        val status = when {
            resultCode != RESULT_OK || uri == null || file == null -> SaveStatus.CANCELLED
            writeToUri(uri, file) -> SaveStatus.SAVED
            else -> SaveStatus.FAILED
        }
        deliver(status)
    }

    override fun onDestroy() {
        if (isFinishing && !delivered) deliver(SaveStatus.CANCELLED)
        super.onDestroy()
    }

    private fun writeToUri(uri: Uri, file: File): Boolean {
        return try {
            contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            } != null
        } catch (_: Exception) {
            false
        }
    }

    private fun deliver(status: SaveStatus) {
        if (delivered) return
        delivered = true
        val listener = PendingSave.listener
        PendingSave.listener = null
        PendingSave.file = null
        listener?.invoke(status)
        finish()
    }

    companion object {
        private const val REQUEST_TREE = 1
        private const val KEY_LAUNCHED = "launched"
    }
}
