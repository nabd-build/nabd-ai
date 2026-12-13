package com.nabd.ai

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * ffmpeg for the video maker: one static aarch64 CLI, downloaded once into filesDir and
 * pinned by SHA-256, exactly like busybox. LGPL build only (openh264, no libx264), and the
 * binary never ships inside the APK.
 */
object Ffmpeg {

    private const val URL =
        "https://github.com/nabd-build/nabd-ai/releases/download/ffbin-v1/ffmpeg-aarch64"
    private const val SHA256 = "f6ef6c8bec9ee1036a0360263e38c3452b48bc5dc7123ce1c119847973aac707"
    private const val NAME = "ffmpeg"
    const val VERSION = "8.0 (LGPL, openh264)"
    const val MIN_SDK = 28

    data class Install(val ok: Boolean, val message: String)

    fun dir(context: Context): File = File(context.filesDir, "ffbin")

    fun binary(context: Context): File = File(dir(context), NAME)

    fun isInstalled(context: Context): Boolean {
        val file = binary(context)
        return file.isFile && file.canExecute() && file.length() > 5_000_000
    }

    /** Android version this binary can run on. */
    fun supported(): Boolean = Build.VERSION.SDK_INT >= MIN_SDK

    fun install(context: Context): Install {
        if (!supported()) {
            return Install(false, "الفيديو كيحتاج أندرويد 9 ولا فوق. هاد الجهاز قديم عليه.")
        }
        val directory = dir(context)
        if (!directory.exists() && !directory.mkdirs()) {
            return Install(false, "ما قدرناش نوجدو بلاصة لـ ffmpeg.")
        }
        val temp = File(directory, "$NAME.part")
        return try {
            val conn = URL(URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 20000
            conn.readTimeout = 180000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "AI-Terminal-Android")
            val code = conn.responseCode
            if (code != 200) return Install(false, "ما قدرناش نحملو ffmpeg. عاود المحاولة.")
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size < 5_000_000) return Install(false, "الملف اللي تحمل ناقص. عاود المحاولة.")
            if (!isAarch64Elf(bytes)) return Install(false, "الملف اللي تحمل ماشي برنامج صالح لهاد الجهاز.")
            if (sha256(bytes) != SHA256) return Install(false, "الملف اللي تحمل ماشي هو اللي كنتوقع. ما ثبّتناش.")
            if (temp.exists()) temp.delete()
            temp.writeBytes(bytes)
            val target = binary(context)
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            if (!target.setExecutable(true, false)) return Install(false, "ما قدرناش نخليو الملف يتنفذ.")
            Install(true, "تثبت ffmpeg " + VERSION)
        } catch (e: Exception) {
            Install(false, "ما قدرناش نحملو ffmpeg. تحقق من الإنترنت وعاود.")
        }
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder()
        for (b in digest) sb.append(String.format("%02x", b))
        return sb.toString()
    }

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

/**
 * One render at a time, and a way to stop it: the flag is checked between stages and the
 * running ffmpeg process is killed, so "stop" ends the work instead of waiting it out.
 */
object VideoCancel {
    private val flag = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    private var process: Process? = null

    fun reset() {
        flag.set(false)
        process = null
    }

    fun stop() {
        flag.set(true)
        try {
            process?.destroy()
        } catch (e: Exception) {
        }
    }

    fun stopped(): Boolean = flag.get()

    fun attach(running: Process?) {
        process = running
    }

    /** Sleep that gives up early when the user stops the render. False means stopped. */
    fun sleep(millis: Long): Boolean {
        var left = millis
        while (left > 0) {
            if (flag.get()) return false
            val slice = if (left > 500) 500 else left
            try {
                Thread.sleep(slice)
            } catch (e: InterruptedException) {
                return false
            }
            left -= slice
        }
        return !flag.get()
    }
}

/** One scene of the plan the model writes: an image prompt and the line to narrate. */
data class Scene(val image: String, val narration: String)

data class VideoPlan(val title: String, val scenes: List<Scene>) {

    companion object {

        /** Pull the plan out of whatever the model wrapped it in. Null when it is unusable. */
        fun parse(raw: String): VideoPlan? {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            val json = try {
                JSONObject(raw.substring(start, end + 1))
            } catch (e: Exception) {
                return null
            }
            val title = json.optString("title").trim().ifBlank { "فيديو" }
            val array = json.optJSONArray("scenes") ?: return null
            val scenes = ArrayList<Scene>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val image = item.optString("image").trim()
                val narration = item.optString("narration").trim()
                if (image.isBlank()) continue
                scenes.add(Scene(image, narration))
                if (scenes.size >= 8) break
            }
            if (scenes.isEmpty()) return null
            return VideoPlan(title, scenes)
        }
    }
}

/**
 * The chat-driven video maker: stills from Pollinations, narration from the device's own
 * Arabic voice, ffmpeg for the render. No key, no account, no server of ours.
 */
object VideoMaker {

    const val STOPPED = "توقّف الفيديو."

    private const val W = 1080
    private const val H = 1920
    private const val FPS = 25

    data class Result(
        val ok: Boolean,
        val file: File?,
        val uri: Uri?,
        val message: String
    )

    /** Stops the render that is running: kills the ffmpeg process and the waits around it. */
    fun stop() = VideoCancel.stop()

    /** Stage text is shown in the chat as the work moves along. */
    fun make(
        context: Context,
        plan: VideoPlan,
        work: File,
        onStage: (String) -> Unit
    ): Result {
        VideoCancel.reset()
        if (!Ffmpeg.isInstalled(context)) {
            onStage("كنحمل ffmpeg…")
            val install = Ffmpeg.install(context)
            if (!install.ok) return Result(false, null, null, install.message)
        }
        val ff = Ffmpeg.binary(context)
        if (!work.exists() && !work.mkdirs()) {
            return Result(false, null, null, "ما قدرناش نوجدو بلاصة للخدمة.")
        }

        val voice = Voice(context)
        val arabic = voice.hasArabic()
        if (!arabic) onStage("ما لقيتش صوت عربي فالجهاز. غادي نخلي الفيديو بلا كلام.")

        val sceneFiles = ArrayList<File>()
        for ((index, scene) in plan.scenes.withIndex()) {
            val number = index + 1
            val total = plan.scenes.size
            onStage("كنوجد التصويرة $number من $total…")
            val still = File(work, "still$number.jpg")
            if (!fetchStill(scene.image, index, still)) {
                voice.close()
                return Result(false, null, null, "ما قدرناش نجيبو التصويرة $number. عاود المحاولة.")
            }

            onStage("كنسجل الصوت $number من $total…")
            val wav = File(work, "voice$number.wav")
            val spoken = if (arabic) voice.speakToFile(scene.narration, wav) else false
            if (!spoken) writeSilence(wav, silenceSeconds(scene.narration))

            onStage("كنركب المشهد $number من $total…")
            if (VideoCancel.stopped()) {
                voice.close()
                return Result(false, null, null, STOPPED)
            }
            val sceneFile = File(work, "scene$number.mp4")
            val seconds = wavSeconds(wav).coerceAtLeast(2.0) + 0.5
            val code = renderScene(ff, still, wav, sceneFile, seconds)
            if (VideoCancel.stopped()) {
                voice.close()
                return Result(false, null, null, STOPPED)
            }
            if (code != 0 || !sceneFile.isFile || sceneFile.length() < 10_000) {
                voice.close()
                return Result(false, null, null, "ما قدرناش نركبو المشهد $number.")
            }
            sceneFiles.add(sceneFile)
        }
        voice.close()

        onStage("كنجمع الفيديو…")
        val listFile = File(work, "list.txt")
        val builder = StringBuilder()
        for (file in sceneFiles) builder.append("file '").append(file.name).append("'\n")
        listFile.writeText(builder.toString())

        val out = File(work, "out.mp4")
        val code = runFfmpeg(
            ff,
            listOf(
                "-y", "-f", "concat", "-safe", "0", "-i", listFile.absolutePath,
                "-c", "copy", "-movflags", "+faststart", out.absolutePath
            )
        )
        if (VideoCancel.stopped()) return Result(false, null, null, STOPPED)
        if (code != 0 || !out.isFile || out.length() < 20_000) {
            return Result(false, null, null, "ما قدرناش نكملو الفيديو.")
        }

        onStage("كنسجلو فالتنزيلات…")
        val saved = saveToDownloads(context, out, plan.title)
        return if (saved != null) {
            Result(true, saved.first, saved.second, "الفيديو واجد")
        } else {
            Result(false, null, null, "الفيديو تصنع ولكن ما قدرناش نسجلو فالتنزيلات.")
        }
    }

    /** Per-scene render: one still, slow zoom, the narration track, H.264 through openh264. */
    private fun renderScene(ff: File, still: File, wav: File, out: File, seconds: Double): Int {
        val filter = "scale=$W:$H:force_original_aspect_ratio=increase," +
            "crop=$W:$H," +
            "zoompan=z='min(zoom+0.0009,1.12)':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)'" +
            ":d=${(seconds * FPS).toInt()}:s=${W}x$H:fps=$FPS," +
            "scale=in_range=full:out_range=tv,format=yuv420p,setsar=1"
        return runFfmpeg(
            ff,
            listOf(
                "-y", "-loop", "1", "-i", still.absolutePath, "-i", wav.absolutePath,
                "-t", String.format(Locale.US, "%.2f", seconds), "-r", FPS.toString(),
                "-vf", filter,
                "-c:v", "libopenh264", "-b:v", "3M", "-pix_fmt", "yuv420p", "-color_range", "tv",
                "-c:a", "aac", "-b:a", "128k", "-ar", "44100", "-ac", "1",
                "-shortest", out.absolutePath
            )
        )
    }

    private fun runFfmpeg(ff: File, args: List<String>): Int {
        return try {
            val command = ArrayList<String>()
            command.add(ff.absolutePath)
            command.addAll(args)
            val process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
            VideoCancel.attach(process)
            val sink = ByteArrayOutputStream()
            process.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    if (sink.size() < 200_000) sink.write(buffer, 0, read)
                }
            }
            process.waitFor()
            VideoCancel.attach(null)
            process.exitValue()
        } catch (e: Exception) {
            VideoCancel.attach(null)
            -1
        }
    }

    /** Pollinations, no key. It answers 576x1024 whatever we ask for; the zoom crops it. */
    private fun fetchStill(prompt: String, index: Int, out: File): Boolean {
        val encoded = try {
            URLEncoder.encode(prompt, "UTF-8")
        } catch (e: Exception) {
            return false
        }
        val seed = 1000 + index * 37
        val url = "https://image.pollinations.ai/prompt/$encoded" +
            "?width=$W&height=$H&seed=$seed&nologo=true&model=flux"
        var attempt = 0
        while (attempt < 3) {
            attempt++
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 20000
                conn.readTimeout = 120000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", "AI-Terminal-Android")
                val code = conn.responseCode
                if (code == 200) {
                    val bytes = conn.inputStream.use { it.readBytes() }
                    if (bytes.size > 5_000 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) {
                        out.writeBytes(bytes)
                        return true
                    }
                } else if (code == 402 || code == 429) {
                    // Free tier: one image per 45 seconds per address. Wait it out.
                    if (!VideoCancel.sleep(46_000)) return false
                    continue
                }
                if (!VideoCancel.sleep(4_000)) return false
            } catch (e: Exception) {
                if (!VideoCancel.sleep(3_000)) return false
            }
        }
        return false
    }

    private fun silenceSeconds(narration: String): Double {
        val words = narration.trim().split("\\s+".toRegex()).filter { it.isNotEmpty() }.size
        return (words * 0.45 + 1.0).coerceIn(2.5, 12.0)
    }

    /** A mono 16-bit 44.1 kHz WAV of zeros, so every scene has an audio track. */
    private fun writeSilence(file: File, seconds: Double) {
        val rate = 44100
        val samples = (seconds * rate).toInt()
        val dataSize = samples * 2
        val out = ByteArrayOutputStream()
        fun le32(value: Int) {
            out.write(value and 0xFF)
            out.write((value shr 8) and 0xFF)
            out.write((value shr 16) and 0xFF)
            out.write((value shr 24) and 0xFF)
        }
        fun le16(value: Int) {
            out.write(value and 0xFF)
            out.write((value shr 8) and 0xFF)
        }
        out.write("RIFF".toByteArray())
        le32(36 + dataSize)
        out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray())
        le32(16)
        le16(1)
        le16(1)
        le32(rate)
        le32(rate * 2)
        le16(2)
        le16(16)
        out.write("data".toByteArray())
        le32(dataSize)
        out.write(ByteArray(dataSize))
        file.writeBytes(out.toByteArray())
    }

    /** Duration of a WAV by its header, so the scene lasts as long as the narration. */
    private fun wavSeconds(file: File): Double {
        if (!file.isFile || file.length() < 44) return 0.0
        return try {
            val bytes = file.inputStream().use { input ->
                val head = ByteArray(64)
                input.read(head)
                head
            }
            fun le32(at: Int): Int =
                (bytes[at].toInt() and 0xFF) or
                    ((bytes[at + 1].toInt() and 0xFF) shl 8) or
                    ((bytes[at + 2].toInt() and 0xFF) shl 16) or
                    ((bytes[at + 3].toInt() and 0xFF) shl 24)
            fun le16(at: Int): Int = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
            val rate = le32(24)
            val channels = le16(22)
            val bits = le16(34)
            val dataSize = le32(40)
            if (rate <= 0 || channels <= 0 || bits <= 0) return 0.0
            dataSize.toDouble() / (rate * channels * (bits / 8))
        } catch (e: Exception) {
            0.0
        }
    }

    /** Into the public Downloads folder, so he can find it outside the app too. */
    private fun saveToDownloads(context: Context, file: File, title: String): Pair<File, Uri?>? {
        val name = safeName(title) + "-" + System.currentTimeMillis() + ".mp4"
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues()
                values.put(MediaStore.Video.Media.DISPLAY_NAME, name)
                values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AI Terminal")
                values.put(MediaStore.Video.Media.IS_PENDING, 1)
                val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        file.inputStream().use { input -> input.copyTo(output) }
                    }
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                    return Pair(file, uri)
                }
            }
            val directory = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val target = File(directory, name)
            file.copyTo(target, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf("video/mp4"), null)
            return Pair(target, null)
        } catch (e: Exception) {
            return null
        }
    }

    private fun safeName(title: String): String {
        val cleaned = title.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim()
        return if (cleaned.isBlank()) "nabd-video" else cleaned.take(40)
    }
}

/** The device's own Arabic voice. Silent fallback when the phone has none. */
private class Voice(context: Context) {

    private var tts: TextToSpeech? = null

    init {
        val latch = CountDownLatch(1)
        tts = TextToSpeech(context) { latch.countDown() }
        try {
            latch.await(8, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
        }
    }

    fun hasArabic(): Boolean {
        val engine = tts ?: return false
        val result = try {
            engine.isLanguageAvailable(Locale("ar", "MA"))
        } catch (e: Exception) {
            TextToSpeech.LANG_NOT_SUPPORTED
        }
        return result == TextToSpeech.LANG_AVAILABLE ||
            result == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
            result == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
    }

    fun speakToFile(text: String, file: File): Boolean {
        val engine = tts ?: return false
        if (text.isBlank()) return false
        if (file.exists()) file.delete()
        val latch = CountDownLatch(1)
        val ok = booleanArrayOf(false)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                ok[0] = true
                latch.countDown()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                latch.countDown()
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                latch.countDown()
            }
        })
        try {
            engine.language = Locale("ar", "MA")
            engine.setSpeechRate(0.95f)
            val params = android.os.Bundle()
            val code = engine.synthesizeToFile(text, params, file, "nabd-" + System.nanoTime())
            if (code != TextToSpeech.SUCCESS) return false
            var waited = 0
            while (waited < 90_000 && latch.count > 0) {
                if (VideoCancel.stopped()) return false
                latch.await(500, TimeUnit.MILLISECONDS)
                waited += 500
            }
        } catch (e: Exception) {
            return false
        }
        return ok[0] && file.isFile && file.length() > 1000
    }

    fun close() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (e: Exception) {
        }
        tts = null
    }
}
