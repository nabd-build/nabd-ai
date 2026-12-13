package com.nabd.ai

import java.io.BufferedReader
import java.io.InputStreamReader

/** Runs a command through /system/bin/sh and collects stdout and stderr together. */
object Shell {

    data class Out(val text: String, val exit: Int, val timedOut: Boolean, val truncated: Boolean)

    class Job internal constructor(private val process: Process) {
        fun cancel() {
            try {
                process.destroy()
            } catch (_: Exception) {
            }
        }
    }

    private const val MAX_CHARS = 64 * 1024

    fun run(
        command: String,
        timeoutMs: Long = 30000,
        pathPrefix: String? = null,
        onStart: (Job) -> Unit = {}
    ): Out {
        val sb = StringBuilder()
        val process = try {
            ProcessBuilder("/system/bin/sh", "-c", command)
                .redirectErrorStream(true)
                .apply {
                    if (!pathPrefix.isNullOrBlank()) {
                        val current = environment()["PATH"] ?: "/system/bin:/system/xbin"
                        environment()["PATH"] = pathPrefix + ":" + current
                    }
                }
                .start()
        } catch (e: Exception) {
            return Out("تعذر تشغيل الأمر.", -1, false, false)
        }

        onStart(Job(process))

        var truncated = false
        val reader = Thread {
            try {
                BufferedReader(InputStreamReader(process.inputStream)).use { r ->
                    val buf = CharArray(4096)
                    while (true) {
                        val n = r.read(buf)
                        if (n <= 0) break
                        synchronized(sb) {
                            if (sb.length < MAX_CHARS) {
                                sb.append(buf, 0, minOf(n, MAX_CHARS - sb.length))
                            } else {
                                truncated = true
                            }
                        }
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
            return Out(body + "(توقف الأمر بعد " + (timeoutMs / 1000) + " ثانية)", -1, true, truncated)
        }
        reader.join(3000)
        val out = synchronized(sb) { sb.toString().trim() }
        return Out(out, exit, false, truncated)
    }
}
