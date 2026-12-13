package com.nabd.ai

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * busybox, one static aarch64 binary in the app's private directory.
 *
 * The download is pinned to a commit and to the SHA-256 of the bytes, so a changed or
 * substituted file is rejected instead of installed. Nothing is written outside
 * filesDir and nothing needs root.
 */
object Tools {

    private const val COMMIT = "5209171f3bee8df53b142eba4f510bb75726ad20"
    private const val URL =
        "https://raw.githubusercontent.com/EXALAB/Busybox-static/" + COMMIT + "/busybox_arm64"
    private const val SHA256 = "f3154aad70b2928e3a57be3e4e966d2574904425fd63e717b9aa55933cfaf08c"
    private const val NAME = "busybox"
    const val VERSION = "1.31.1"

    data class Install(val ok: Boolean, val message: String)

    fun dir(context: Context): File = File(context.filesDir, "tools")

    fun binary(context: Context): File = File(dir(context), NAME)

    fun isInstalled(context: Context): Boolean {
        val file = binary(context)
        return file.isFile && file.canExecute()
    }

    fun install(context: Context): Install {
        val directory = dir(context)
        if (!directory.exists() && !directory.mkdirs()) {
            return Install(false, "ما قدرناش نوجدو بلاصة للأدوات.")
        }
        val temp = File(directory, "$NAME.part")
        return try {
            val conn = URL(URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 20000
            conn.readTimeout = 90000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "AI-Terminal-Android")
            val code = conn.responseCode
            if (code != 200) {
                return Install(false, "ما قدرناش نحملو الأدوات. عاود المحاولة.")
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size < 500_000) {
                return Install(false, "الملف اللي تحمل ناقص. عاود المحاولة.")
            }
            if (!isAarch64Elf(bytes)) {
                return Install(false, "الملف اللي تحمل ماشي برنامج صالح لهاد الجهاز.")
            }
            if (sha256(bytes) != SHA256) {
                return Install(false, "الملف اللي تحمل ماشي هو اللي كنتوقع. ما ثبّتناش.")
            }
            if (temp.exists()) temp.delete()
            temp.writeBytes(bytes)
            val target = binary(context)
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            if (!target.setExecutable(true, false)) {
                return Install(false, "ما قدرناش نخليو الملف يتنفذ.")
            }
            Install(true, "تثبتت busybox " + VERSION)
        } catch (e: Exception) {
            Install(false, "ما قدرناش نحملو الأدوات. تحقق من الإنترنت وعاود.")
        }
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder()
        for (b in digest) sb.append(String.format("%02x", b))
        return sb.toString()
    }

    /** ELF magic, 64-bit, little endian, e_machine 0xB7 (AArch64). */
    private fun isAarch64Elf(bytes: ByteArray): Boolean {
        if (bytes.size < 64) return false
        if (bytes[0] != 0x7F.toByte()) return false
        if (bytes[1] != 'E'.code.toByte()) return false
        if (bytes[2] != 'L'.code.toByte()) return false
        if (bytes[3] != 'F'.code.toByte()) return false
        if (bytes[4].toInt() != 2) return false
        if (bytes[5].toInt() != 1) return false
        val machine = (bytes[18].toInt() and 0xFF) or ((bytes[19].toInt() and 0xFF) shl 8)
        return machine == 0xB7
    }
}
