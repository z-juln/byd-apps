package com.byd.splitpatcher

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Repacks an APK with optional replacement of AndroidManifest.xml, stripping old META-INF
 * signature files and aligning uncompressed entries (4-byte for resources.arsc/stored,
 * 4096-byte for .so native libraries) as required by Android 11–14.
 *
 * Uses streaming I/O (64KB buffer) so large .so / asset entries (e.g. 200MB+ in Chrome/Firefox)
 * never trigger OutOfMemoryError.
 */
object ApkRepacker {

    private const val BUFFER_SIZE = 64 * 1024

    private class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        var count: Long = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            count += len
        }
    }

    fun readEntryBytes(apkFile: File, entryName: String): ByteArray? {
        ZipFile(apkFile).use { zip ->
            val entry = zip.getEntry(entryName) ?: return null
            return zip.getInputStream(entry).use { it.readBytes() }
        }
    }

    fun repackAndAlign(
        sourceApk: File,
        outputAlignedApk: File,
        patchedManifestBytes: ByteArray?,
    ) {
        val buffer = ByteArray(BUFFER_SIZE)
        ZipFile(sourceApk).use { zip ->
            val countingOut = CountingOutputStream(BufferedOutputStream(FileOutputStream(outputAlignedApk), BUFFER_SIZE))
            ZipOutputStream(countingOut).use { zos ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = entry.name

                    if (isSignatureEntry(name)) {
                        continue
                    }

                    if (name == "AndroidManifest.xml" && patchedManifestBytes != null) {
                        val newEntry = ZipEntry("AndroidManifest.xml")
                        newEntry.method = ZipEntry.DEFLATED
                        zos.putNextEntry(newEntry)
                        zos.write(patchedManifestBytes)
                        zos.closeEntry()
                        continue
                    }

                    val isSo = name.endsWith(".so") && !entry.isDirectory
                    val isArsc = name == "resources.arsc"
                    val shouldStore = isArsc || isSo || entry.method == ZipEntry.STORED

                    if (shouldStore && !entry.isDirectory) {
                        val alignment = if (isSo) 4096 else 4
                        writeAlignedStoredEntryStreaming(zip, entry, zos, countingOut, alignment, buffer)
                    } else {
                        val newEntry = ZipEntry(name)
                        newEntry.method = ZipEntry.DEFLATED
                        zos.putNextEntry(newEntry)
                        if (!entry.isDirectory) {
                            zip.getInputStream(entry).use { input ->
                                copyStream(input, zos, buffer)
                            }
                        }
                        zos.closeEntry()
                    }
                }
            }
        }
    }

    private fun writeAlignedStoredEntryStreaming(
        zip: ZipFile,
        sourceEntry: ZipEntry,
        zos: ZipOutputStream,
        countingOut: CountingOutputStream,
        alignment: Int,
        buffer: ByteArray,
    ) {
        var size = sourceEntry.size
        var crcVal = sourceEntry.crc

        // If source entry didn't record size or CRC, compute via streaming pass without buffering in RAM
        if (size < 0 || crcVal < 0) {
            val crc = CRC32()
            var total = 0L
            zip.getInputStream(sourceEntry).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    crc.update(buffer, 0, read)
                    total += read
                }
            }
            size = total
            crcVal = crc.value
        }

        val name = sourceEntry.name
        val newEntry = ZipEntry(name)
        newEntry.method = ZipEntry.STORED
        newEntry.size = size
        newEntry.compressedSize = size
        newEntry.crc = crcVal

        // Flush underlying BufferedOutputStream before reading exact byte offset
        zos.flush()
        val nameBytesLen = name.toByteArray(Charsets.UTF_8).size
        val headerBaseOffset = countingOut.count + 30L + nameBytesLen
        val remainder = (headerBaseOffset % alignment).toInt()
        val padding = if (remainder == 0) 0 else (alignment - remainder)
        if (padding > 0) {
            newEntry.extra = ByteArray(padding)
        }

        zos.putNextEntry(newEntry)
        zip.getInputStream(sourceEntry).use { input ->
            copyStream(input, zos, buffer)
        }
        zos.closeEntry()
    }

    private fun copyStream(input: java.io.InputStream, output: OutputStream, buffer: ByteArray) {
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
        }
    }

    private fun isSignatureEntry(name: String): Boolean {
        if (!name.startsWith("META-INF/")) return false
        val upper = name.uppercase()
        return upper == "META-INF/MANIFEST.MF" ||
            upper.endsWith(".SF") ||
            upper.endsWith(".RSA") ||
            upper.endsWith(".DSA") ||
            upper.endsWith(".EC")
    }
}
