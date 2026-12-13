package com.nabd.ai

import java.io.BufferedReader
import java.io.InputStreamReader

/** Runs a command through /system/bin/sh and collects stdout and stderr together. */
object Shell {

    data class Out(val text: String, val exit: Int, val timedOut: Boolean)

    fun run(command: String, timeoutMs: Long = 30000): Out {
        val sb = StringBuilder()
        val process = try {
            ProcessBuilder("/system/bin/sh", "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (e: Exception) {
            return Out("تعذر تشغيل الأمر: " + (e.message ?: ""), -1, false)
        }

        val reader = Thread {
            try {
                BufferedReader(InputStreamReader(process.inputStream)).use { r ->
                    val buf = CharArray(4096)
                    while (true) {
                        val n = r.read(buf)
                        if (n <= 0) break
                        synchronized(sb) { sb.append(buf, 0, n) }
                    }
                }
            } catch (_: Exception) {
            }
        }
        reader.isDaemon = true
        reader.start()

        val deadline = System.currentTimeMillis() + timeoutMs
        var exit = -1
        var finished = false
        while (System.currentTimeMillis() < deadline) {
            try {
                exit = process.exitValue()
                finished = true
                break
            } catch (e: IllegalThreadStateException) {
                try {
                    Thread.sleep(60)
                } catch (e2: InterruptedException) {
                    break
                }
            }
        }
        if (!finished) {
            process.destroy()
            reader.join(1500)
            val partial = synchronized(sb) { sb.toString().trim() }
            val body = if (partial.isEmpty()) "" else partial + "\n\n"
            return Out(body + "(توقف الأمر بعد " + (timeoutMs / 1000) + " ثانية)", -1, true)
        }
        reader.join(3000)
        val out = synchronized(sb) { sb.toString().trim() }
        return Out(out, exit, false)
    }
}
