package com.nabd.ai

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SAMPLES = listOf(
    "وريني الملفات اللي فالمجلد الحالي",
    "شحال من مساحة باقية فالتليفون",
    "قلب ليا على آخر نسخة ديال busybox"
)

/** Commands that delete, overwrite or change the device. Everything else runs straight. */
private val DESTRUCTIVE = listOf(
    "rm ", "rmdir", "mv ", "dd ", "truncate", "shred", "mkfs", ">",
    "uninstall", "reboot", "shutdown", "killall", "pkill", "format "
)

private fun looksDestructive(command: String): Boolean {
    val padded = " " + command.replace("\n", " ; ") + " "
    if (DESTRUCTIVE.any { padded.contains(it) }) return true
    val first = command.trim().split(Regex("\\s+")).firstOrNull()?.substringAfterLast('/') ?: return false
    return first == "rm" || first == "mv" || first == "dd"
}

private val ARABIC_RUN = Regex("[\u0600-\u06FF\u0750-\u077F]+")

/** Display only: a left-to-right mark after Arabic arguments so they do not visually swap. */
private fun forDisplay(command: String): String = ARABIC_RUN.replace(command) { it.value + "\u200E" }

private val TECHNICAL = Regex("([A-Za-z0-9_./:~-]{2,})")

/** Display only: wraps Latin spans in FSI/PDI so punctuation does not jump inside Darija. */
private fun isolateTechnical(text: String): String = TECHNICAL.replace(text) { "\u2068" + it.value + "\u2069" }

private fun hasAllFiles(context: android.content.Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }
}

class MainActivity : ComponentActivity() {

    private var shared by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        shared = readShare(this, intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shared = readShare(this, intent)
        setContent {
            val dark = isSystemInDarkTheme()
            val palette = if (dark) DarkPalette else LightPalette
            CompositionLocalProvider(LocalPalette provides palette) {
                MaterialTheme(colorScheme = if (dark) darkSchemeOf(palette) else schemeOf(palette)) {
                    App(
                        shared = shared,
                        onConsumeShared = { shared = null }
                    )
                }
            }
        }
    }
}

@Composable
private fun App(shared: String?, onConsumeShared: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context).also { it.resetAutoRunOnce() } }
    val scope = rememberCoroutineScope()
    val turns = remember { mutableStateListOf<Turn>() }
    val jobs = remember { mutableMapOf<Long, Shell.Job>() }
    val listState = rememberLazyListState()
    val palette = LocalPalette.current

    var input by remember { mutableStateOf("") }

    LaunchedEffect(shared) {
        val incoming = shared
        if (incoming != null) {
            input = incoming
            onConsumeShared()
        }
    }
    var busy by remember { mutableStateOf(false) }
    var slow by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var autoRun by remember { mutableStateOf(prefs.autoRun) }
    var nextId by remember { mutableStateOf(1L) }

    var videoStageId by remember { mutableStateOf<Long?>(null) }
    var toolsReady by remember { mutableStateOf(Tools.isInstalled(context)) }
    var toolsBusy by remember { mutableStateOf(false) }
    var toolsNote by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var allFiles by remember { mutableStateOf(hasAllFiles(context)) }

    fun installTools() {
        if (toolsBusy) return
        toolsBusy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { Tools.install(context) }
            toolsBusy = false
            toolsReady = Tools.isInstalled(context)
            toolsNote = result.message
        }
    }

    LaunchedEffect(Unit) {
        if (!Tools.isInstalled(context)) installTools()
    }
    LaunchedEffect(Unit) {
        while (true) {
            allFiles = hasAllFiles(context)
            delay(1500)
        }
    }

    fun pathPrefix(): String? = if (Tools.isInstalled(context)) Tools.dir(context).absolutePath else null

    fun runNow(turnId: Long, command: String) {
        val index = turns.indexOfFirst { it.id == turnId }
        if (index < 0 || turns[index].running) return
        turns[index] = turns[index].copy(running = true, output = "", exitCode = null)
        val prefix = pathPrefix()
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                Shell.run(command, pathPrefix = prefix) { job -> jobs[turnId] = job }
            }
            jobs.remove(turnId)
            val now = turns.indexOfFirst { it.id == turnId }
            if (now >= 0) {
                var body = result.text
                if (result.truncated) body = body + "\n… (الناتج طويل، تقص)"
                if (body.isBlank()) body = "(ما كان حتى ناتج)"
                turns[now] = turns[now].copy(running = false, output = body, exitCode = result.exit)
            }
        }
    }

    fun requestRun(turnId: Long, command: String) {
        if (prefs.confirmDestructive && looksDestructive(command)) {
            pending = turnId to command
        } else {
            runNow(turnId, command)
        }
    }

    fun stopRun(turnId: Long) {
        jobs[turnId]?.cancel()
    }

    fun makeVideo(clean: String) {
        busy = true
        turns.add(Turn(id = nextId++, kind = Kind.USER, text = clean))
        val stageId = nextId++
        videoStageId = stageId
        turns.add(Turn(id = stageId, kind = Kind.STAGE, text = "كنوجد الخطة…"))
        fun stage(line: String) {
            val at = turns.indexOfFirst { it.id == stageId }
            if (at >= 0) turns[at] = turns[at].copy(text = line)
        }
        val key = prefs.apiKey
        val model = prefs.model
        val groqModel = prefs.groqModel
        scope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    Llm.askText(key, model, groqModel, VIDEO_SYSTEM, clean, prefs) { line ->
                        scope.launch { notice = line }
                    }
                }
                val plan = VideoPlan.parse(raw)
                if (plan == null) {
                    videoStageId = null
                    val at = turns.indexOfFirst { it.id == stageId }
                    if (at >= 0) turns.removeAt(at)
                    turns.add(Turn(id = nextId++, kind = Kind.ERROR, text = "على شنو بغيتي الفيديو بالضبط؟ عطيني الموضوع فجملة وحدة ونبدا.", retryPrompt = clean))
                    notice = null
                    busy = false
                    return@launch
                }
                if (!Ffmpeg.supported()) {
                    videoStageId = null
                    val at = turns.indexOfFirst { it.id == stageId }
                    if (at >= 0) turns.removeAt(at)
                    turns.add(Turn(id = nextId++, kind = Kind.ERROR, text = "الفيديو كيحتاج أندرويد 9 ولا فوق، وهاد الجهاز أقدم من هكاك.", retryPrompt = clean))
                    notice = null
                    busy = false
                    return@launch
                }
                stage(plan.title + " · " + plan.scenes.size + " مشاهد")
                val work = java.io.File(context.cacheDir, "video-" + System.currentTimeMillis())
                val result = withContext(Dispatchers.IO) {
                    VideoMaker.make(context, plan, work) { line -> scope.launch { stage(line) } }
                }
                val at = turns.indexOfFirst { it.id == stageId }
                if (at >= 0) turns.removeAt(at)
                videoStageId = null
                if (!result.ok && result.message == VideoMaker.STOPPED) {
                    turns.add(Turn(id = nextId++, kind = Kind.MODEL, text = VideoMaker.STOPPED, retryPrompt = clean))
                    notice = null
                    busy = false
                    return@launch
                }
                if (result.ok) {
                    turns.add(
                        Turn(
                            id = nextId++,
                            kind = Kind.VIDEO,
                            text = plan.title,
                            videoPath = result.file?.absolutePath,
                            videoUri = result.uri?.toString(),
                            provider = "Pollinations + ffmpeg"
                        )
                    )
                } else {
                    turns.add(Turn(id = nextId++, kind = Kind.ERROR, text = result.message, retryPrompt = clean))
                }
                notice = null
                busy = false
            } catch (e: Llm.LlmException) {
                val at = turns.indexOfFirst { it.id == stageId }
                if (at >= 0) turns.removeAt(at)
                notice = null
                turns.add(Turn(id = nextId++, kind = Kind.ERROR, text = e.arabic, retryPrompt = clean))
                busy = false
            } catch (e: Exception) {
                val at = turns.indexOfFirst { it.id == stageId }
                if (at >= 0) turns.removeAt(at)
                notice = null
                turns.add(Turn(id = nextId++, kind = Kind.ERROR, text = "ما قدرناش نكملو الفيديو. عاود المحاولة.", retryPrompt = clean))
                busy = false
            }
        }
    }

    fun sendPrompt(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || busy) return
        if (looksLikeVideoAsk(clean)) {
            makeVideo(clean)
            return
        }
        busy = true
        turns.add(Turn(id = nextId++, kind = Kind.USER, text = clean))
        val history = buildHistory(turns.dropLast(1))
        val key = prefs.apiKey
        val model = prefs.model
        val groqModel = prefs.groqModel
        val auto = prefs.autoRun
        scope.launch {
            val searches = ArrayList<Pair<String, List<Search.Item>>>()
            try {
                val result = withContext(Dispatchers.IO) {
                    Llm.ask(key, model, groqModel, history, clean, prefs,
                        onSearch = { query ->
                            val found = Search.search(query)
                            synchronized(searches) { searches.add(query to found.items) }
                            found
                        },
                        onNotice = { line ->
                            scope.launch { notice = line }
                        }
                    )
                }
                for ((query, items) in searches) {
                    turns.add(Turn(id = nextId++, kind = Kind.SEARCH, text = query, items = items))
                }
                val id = nextId++
                turns.add(
                    Turn(
                        id = id,
                        kind = Kind.MODEL,
                        text = "",
                        explain = result.explain,
                        command = result.command,
                        provider = result.provider,
                        fallback = result.fallback,
                        retryPrompt = clean
                    )
                )
                notice = null
                busy = false
                val command = result.command
                if (auto && command != null) requestRun(id, command)
            } catch (e: Llm.LlmException) {
                for ((query, items) in searches) {
                    turns.add(Turn(id = nextId++, kind = Kind.SEARCH, text = query, items = items))
                }
                notice = null
                turns.add(Turn(id = nextId++, kind = Kind.ERROR, text = e.arabic, retryPrompt = clean))
                busy = false
            } catch (e: Exception) {
                turns.add(
                    Turn(
                        id = nextId++,
                        kind = Kind.ERROR,
                        text = "ما قدرناش نتصلو. تحقق من الإنترنت وعاود المحاولة.",
                        retryPrompt = clean
                    )
                )
                notice = null
                busy = false
            }
        }
    }

    LaunchedEffect(busy) {
        if (busy) {
            delay(5000)
            slow = true
        } else {
            slow = false
        }
    }

    LaunchedEffect(turns.size, busy) {
        val count = turns.size + if (busy) 1 else 0
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    val scrolled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(modifier = Modifier.fillMaxSize().background(palette.background).imePadding()) {
            TopBar(scrolled = scrolled, onSettings = { showSettings = true })
            StatusStrip(toolsReady = toolsReady, allFiles = allFiles)

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.Top
            ) {
                if (turns.isEmpty() && !busy) {
                    item(key = "empty") { EmptyState(onPick = { sendPrompt(it) }) }
                }
                itemsIndexed(turns, key = { _, it -> it.id }) { index, turn ->
                    val gap = if (index == 0) 0 else if (sameGroup(turns[index - 1], turn)) 8 else 24
                    val isNewest = turn.kind == Kind.MODEL &&
                        turns.indexOfLast { it.kind == Kind.MODEL } == index
                    Column(modifier = Modifier.fillMaxWidth().padding(top = gap.dp)) {
                        when (turn.kind) {
                            Kind.STAGE -> StageRow(
                                text = turn.text,
                                onCancel = if (turn.id == videoStageId) ({ VideoMaker.stop() }) else null
                            )
                            Kind.VIDEO -> VideoRow(turn = turn)
                            else -> TurnRow(
                                turn = turn,
                                isNewest = isNewest,
                                onRun = { id, command -> requestRun(id, command) },
                                onStop = { id -> stopRun(id) },
                                onRetry = { prompt -> sendPrompt(prompt) }
                            )
                        }
                    }
                }
                if (busy) {
                    item(key = "loading") { LoadingRow(slow = slow, notice = notice) }
                }
            }

            InputBar(
                value = input,
                onValueChange = { input = it },
                busy = busy,
                onSend = {
                    val text = input
                    input = ""
                    sendPrompt(text)
                }
            )
        }
    }

    if (showSettings) {
        SettingsDialog(
            initialKey = prefs.apiKey,
            initialGeminiModel = prefs.model,
            initialGroqModel = prefs.groqModel,
            initialAutoRun = prefs.autoRun,
            initialConfirmDestructive = prefs.confirmDestructive,
            onSave = { k, gm, gr, au, cf ->
                prefs.apiKey = k
                prefs.model = gm
                prefs.groqModel = gr
                prefs.autoRun = au
                prefs.confirmDestructive = cf
            },
            version = remember {
                runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull() ?: "1.4"
            },
            toolsReady = toolsReady,
            toolsBusy = toolsBusy,
            toolsNote = toolsNote,
            allFiles = allFiles,
            onInstallTools = { installTools() },
            onOpenAllFiles = { openAllFilesSettings(context) },
            onDismiss = { showSettings = false },
            onSaved = { autoRun = prefs.autoRun }
        )
    }

    val run = pending
    if (run != null) {
        ConfirmDialog(
            command = run.second,
            onConfirm = {
                pending = null
                runNow(run.first, run.second)
            },
            onDismiss = { pending = null }
        )
    }
}

@Suppress("DEPRECATION")
private fun readShare(context: android.content.Context, intent: Intent?): String? {
    if (intent == null || intent.action != Intent.ACTION_SEND) return null
    val type = intent.type.orEmpty()
    if (type.startsWith("text/")) {
        return intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotEmpty() }
    }
    val uri: Uri = intent.getParcelableExtra(Intent.EXTRA_STREAM) ?: return null
    return try {
        var name = "shared-file"
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) name = cursor.getString(index) ?: name
        }
        val dir = java.io.File(context.filesDir, "shared")
        if (!dir.exists()) dir.mkdirs()
        val target = java.io.File(dir, name)
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        target.absolutePath
    } catch (e: Exception) {
        null
    }
}

private fun openAllFilesSettings(context: android.content.Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + context.packageName)
                )
            )
        } catch (e: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (e2: Exception) {
            }
        }
    } else {
        val activity = context as? Activity
        activity?.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 41)
    }
}

private fun sameGroup(a: Turn, b: Turn): Boolean {
    val left = a.kind == Kind.USER
    val right = b.kind == Kind.USER
    return left == right
}

private fun shareText(context: android.content.Context, text: String) {
    val send = Intent(Intent.ACTION_SEND)
    send.type = "text/plain"
    send.putExtra(Intent.EXTRA_TEXT, text)
    try {
        context.startActivity(Intent.createChooser(send, null))
    } catch (e: Exception) {
    }
}

@Composable
private fun AssistantActions(turn: Turn, onRetry: (String) -> Unit) {
    val p = LocalPalette.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val raw = turn.explain.orEmpty()
    Row(modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
        if (raw.isNotBlank()) {
            TextButton(
                onClick = { clipboard.setText(AnnotatedString(raw)) },
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.height(32.dp)
            ) { Text("نسخ", style = Type.caption, color = p.secondary) }
            TextButton(
                onClick = { shareText(context, raw) },
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.height(32.dp)
            ) { Text("شارك", style = Type.caption, color = p.secondary) }
        }
        val prompt = turn.retryPrompt
        if (prompt != null) {
            TextButton(
                onClick = { onRetry(prompt) },
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.height(32.dp)
            ) { Text("عاود", style = Type.caption, color = p.secondary) }
        }
    }
}

private fun buildHistory(turns: List<Turn>): List<Pair<String, String>> {
    val pairs = ArrayList<Pair<String, String>>()
    for (turn in turns) {
        when (turn.kind) {
            Kind.USER -> pairs.add("user" to turn.text)
            Kind.MODEL -> {
                val command = turn.command
                if (command != null) pairs.add("model" to command)
            }
            else -> Unit
        }
    }
    return pairs.takeLast(6)
}

@Composable
internal fun TopBar(scrolled: Boolean, onSettings: () -> Unit) {
    val p = LocalPalette.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth().height(64.dp)) {
            Text(
                text = "AI Terminal",
                style = Type.topBar,
                color = p.text,
                modifier = Modifier.align(Alignment.Center)
            )
            Box(
                modifier = Modifier.align(Alignment.CenterEnd).size(48.dp).clickable { onSettings() },
                contentAlignment = Alignment.Center
            ) {
                Text("⚙", fontSize = 18.sp, color = p.secondary)
            }
        }
        if (scrolled) {
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(p.outline))
        }
    }
}

@Composable
internal fun StatusStrip(toolsReady: Boolean, allFiles: Boolean) {
    val p = LocalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (toolsReady) "الأدوات: busybox" else "الأدوات: ناقصة",
            style = Type.caption,
            color = if (toolsReady) p.secondary else p.error
        )
        Text(" · ", style = Type.caption, color = p.secondary)
        Text(
            text = if (allFiles) "الملفات: كلشي" else "الملفات: محدود",
            style = Type.caption,
            color = if (allFiles) p.secondary else p.error
        )
    }
}

@Composable
internal fun EmptyState(onPick: (String) -> Unit) {
    val p = LocalPalette.current
    Column(modifier = Modifier.fillMaxWidth().padding(top = 24.dp)) {
        Text(
            text = "شنو بغيتي ندير ليك؟",
            style = Type.heading,
            color = p.text
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "كتب طلبك بالدارجة، وأنا كنحوّلو لأمر ونشرح ليك قبل ما يتنفذ.",
            style = Type.caption,
            color = p.secondary
        )
        Spacer(modifier = Modifier.height(20.dp))
        for (sample in SAMPLES) {
            Surface(
                color = p.surface,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, p.outline),
                modifier = Modifier.padding(bottom = 8.dp).clickable { onPick(sample) }
            ) {
                Text(
                    text = sample,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    style = Type.button,
                    color = p.text
                )
            }
        }
    }
}

private fun copyRaw(context: android.content.Context, text: String) {
    if (text.isBlank()) return
    try {
        val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
        manager.setPrimaryClip(android.content.ClipData.newPlainText("AI Terminal", text))
        android.widget.Toast.makeText(context, "تنسخ", android.widget.Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun TurnRow(
    turn: Turn,
    isNewest: Boolean,
    onRun: (Long, String) -> Unit,
    onStop: (Long) -> Unit,
    onRetry: (String) -> Unit
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    when (turn.kind) {
        Kind.STAGE, Kind.VIDEO -> Unit
        Kind.USER -> Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start
        ) {
            Surface(
                color = p.bubble,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.widthIn(max = 300.dp)
            ) {
                Text(
                    text = turn.text,
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .combinedClickable(
                            onClick = {},
                            onLongClick = { copyRaw(context, turn.text) }
                        ),
                    style = Type.userBody.copy(textDirection = TextDirection.Rtl),
                    color = p.text
                )
            }
        }

        Kind.SEARCH -> SearchRow(turn)

        Kind.ERROR -> {
            val prompt = turn.retryPrompt
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("!", fontSize = 16.sp, color = p.error)
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = turn.text,
                    modifier = Modifier.weight(1f),
                    style = Type.caption,
                    color = p.text
                )
                if (prompt != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { onRetry(prompt) },
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, p.outline),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Text("عاود", style = Type.button, color = p.text)
                    }
                }
            }
        }

        Kind.MODEL -> Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!turn.explain.isNullOrBlank()) {
                Text(
                    text = isolateTechnical(turn.explain.orEmpty()),
                    modifier = Modifier.combinedClickable(
                        onClick = {},
                        onLongClick = { copyRaw(context, turn.explain.orEmpty()) }
                    ),
                    style = Type.body.copy(textDirection = TextDirection.Rtl),
                    color = p.text
                )
            }
            val command = turn.command
            if (command != null) {
                CommandModule(turn = turn, command = command, onRun = onRun, onStop = onStop)
            }
            if (isNewest) {
                AssistantActions(turn = turn, onRetry = onRetry)
            }
            val provider = turn.provider
            if (provider != null && turn.fallback) {
                Text(
                    text = "جاوب: " + provider + " (بعد ما فشل اللي قبلو)",
                    style = Type.caption,
                    color = p.secondary
                )
            }
        }
    }
}

@Composable
private fun SearchRow(turn: Turn) {
    val p = LocalPalette.current
    var open by remember(turn.id) { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "بحث · " + turn.text + " · " + turn.items.size + " نتيجة",
                style = Type.caption,
                color = p.secondary,
                modifier = Modifier.weight(1f)
            )
            if (turn.items.isNotEmpty()) {
                TextButton(
                    onClick = { open = !open },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(if (open) "طوي" else "عرض", style = Type.caption, color = p.accent)
                }
            }
        }
        if (open) {
            for (item in turn.items) {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text(item.title, style = Type.caption, color = p.text)
                    Text(
                        text = item.url,
                        style = Type.caption.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left),
                        color = p.accent,
                        maxLines = 1
                    )
                    if (item.snippet.isNotBlank()) {
                        Text(item.snippet, style = Type.caption, color = p.secondary, maxLines = 3)
                    }
                }
            }
        }
    }
}

@Composable
internal fun CommandModule(
    turn: Turn,
    command: String,
    onRun: (Long, String) -> Unit,
    onStop: (Long) -> Unit
) {
    val p = LocalPalette.current
    val dark = isSystemInDarkTheme()
    val clipboard = LocalClipboardManager.current
    val output = turn.output
    val failed = turn.exitCode != null && turn.exitCode != 0
    var expanded by remember(turn.id, failed) { mutableStateOf(failed) }

    if (!expanded) {
        val status = when {
            turn.running -> "كيتنفذ..."
            turn.exitCode == null -> "جاهز"
            failed -> "ما خدمش · " + turn.exitCode
            else -> "تم"
        }
        Surface(
            color = p.codeSurface,
            shape = RoundedCornerShape(12.dp),
            border = if (dark) null else BorderStroke(1.dp, p.outline),
            modifier = Modifier.fillMaxWidth().clickable { expanded = true }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("الأمر", style = Type.caption, color = p.secondary)
                Text(" · ", style = Type.caption, color = p.secondary)
                Text(
                    text = status,
                    style = Type.caption,
                    color = if (failed) p.error else p.secondary
                )
                Spacer(modifier = Modifier.weight(1f))
                Text("▾", style = Type.caption, color = p.secondary)
            }
        }
        return
    }

    Surface(
        color = p.codeSurface,
        shape = RoundedCornerShape(16.dp),
        border = if (dark) null else BorderStroke(1.dp, p.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().height(44.dp).padding(start = 14.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("الأمر", style = Type.caption, color = p.secondary)
                if (turn.exitCode != null) {
                    Text(" · ", style = Type.caption, color = p.secondary)
                    Text(
                        text = if (failed) "ما خدمش · " + turn.exitCode else "تم",
                        style = Type.caption,
                        color = if (failed) p.error else p.accent
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(
                    onClick = { clipboard.setText(AnnotatedString(command)) },
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("نسخ", style = Type.caption, color = p.secondary)
                }
                TextButton(
                    onClick = { expanded = false },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("▴", style = Type.caption, color = p.secondary)
                }
            }

            SelectionContainer {
                Text(
                    text = forDisplay(command),
                    modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp),
                    style = Type.command.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left),
                    color = p.text
                )
            }

            if (output != null && output.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(p.outline))
                val lines = output.lines()
                val more = lines.size > 8
                val shown = if (more && !expanded) lines.take(8).joinToString("\n") else output
                Column(modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp)) {
                    SelectionContainer {
                        Text(
                            text = shown,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp)
                                .verticalScroll(rememberScrollState()),
                            style = Type.command.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left),
                            color = p.text
                        )
                    }
                    if (more) {
                        TextButton(
                            onClick = { expanded = !expanded },
                            contentPadding = PaddingValues(horizontal = 0.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text(
                                text = if (expanded) "طوي ▲" else "شوف كلشي · " + lines.size + " سطر ▼",
                                style = Type.caption,
                                color = p.accent
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    turn.running -> OutlinedButton(
                        onClick = { onStop(turn.id) },
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, p.outline),
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = p.accent,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("وقّف", style = Type.button, color = p.text)
                    }

                    turn.exitCode != null -> Button(
                        onClick = { onRun(turn.id, command) },
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                        contentPadding = PaddingValues(horizontal = 24.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("عاود شغّل", style = Type.button)
                    }

                    else -> Button(
                        onClick = { onRun(turn.id, command) },
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                        contentPadding = PaddingValues(horizontal = 24.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("شغّل", style = Type.button)
                    }
                }
            }
        }
    }
}

@Composable
internal fun LoadingRow(slow: Boolean, notice: String?) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        PulsingDot(color = p.secondary)
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = notice ?: if (slow) "باقي كنفكر…" else "كنفكر…",
            style = Type.caption,
            color = if (notice != null) p.text else p.secondary
        )
    }
}

@Composable
private fun PulsingDot(color: Color) {
    val transition = rememberInfiniteTransition(label = "dot")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(700), repeatMode = RepeatMode.Reverse),
        label = "alpha"
    )
    Box(modifier = Modifier.size(8.dp).alpha(alpha).background(color, CircleShape))
}

@Composable
internal fun InputBar(value: String, onValueChange: (String) -> Unit, busy: Boolean, onSend: () -> Unit) {
    val p = LocalPalette.current
    val canSend = !busy && value.isNotBlank()

    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
        Surface(
            color = p.surface,
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier.weight(1f).heightIn(min = 52.dp)
        ) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Box(modifier = Modifier.weight(1f).padding(vertical = 10.dp)) {
                    if (value.isEmpty()) {
                        Text(
                            text = "شنو بغيتي ندير؟",
                            style = Type.body,
                            color = p.secondary,
                            maxLines = 1
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = Type.body.copy(color = p.text, textDirection = TextDirection.Content),
                        cursorBrush = SolidColor(p.accent),
                        maxLines = 5,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSend() })
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .background(if (canSend) p.accent else p.outline, CircleShape)
                        .clickable(enabled = canSend) { onSend() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "↑",
                        fontSize = 18.sp,
                        color = if (canSend) p.onAccent else p.secondary
                    )
                }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(command: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("هاد الأمر كيمسح ولا كيبدل", style = Type.topBar, color = p.text) },
        text = {
            Column {
                Text(
                    "يمكن يمسح ولا يبدل شي حاجة فالجهاز. راجعو قبل ما تشغلو.",
                    style = Type.caption,
                    color = p.secondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Surface(color = p.codeSurface, shape = RoundedCornerShape(12.dp)) {
                    Text(
                        text = forDisplay(command),
                        modifier = Modifier.padding(12.dp),
                        style = Type.command.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left),
                        color = p.text
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent)
            ) {
                Text("شغّل", style = Type.button)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء", style = Type.button, color = p.secondary) }
        }
    )
}

@Composable
internal fun SettingsDialog(
    initialKey: String,
    initialGeminiModel: String,
    initialGroqModel: String,
    initialAutoRun: Boolean,
    initialConfirmDestructive: Boolean,
    onSave: (String, String, String, Boolean, Boolean) -> Unit,
    version: String,
    toolsReady: Boolean,
    toolsBusy: Boolean,
    toolsNote: String?,
    allFiles: Boolean,
    onInstallTools: () -> Unit,
    onOpenAllFiles: () -> Unit,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val p = LocalPalette.current
    var key by remember { mutableStateOf(initialKey) }
    var showKey by remember { mutableStateOf(false) }
    var geminiModel by remember { mutableStateOf(initialGeminiModel) }
    var groqModel by remember { mutableStateOf(initialGroqModel) }
    var auto by remember { mutableStateOf(initialAutoRun) }
    var confirm by remember { mutableStateOf(initialConfirmDestructive) }
    val trimmed = key.trim()
    val isGroq = trimmed.startsWith("gsk_")
    val isGemini = trimmed.startsWith("AIza")

    val keyHelper = when {
        trimmed.isEmpty() -> "بلا مفتاح: كيخدم بالسيرفرات المجانية، OVH أولا وبعدها Pollinations."
        isGemini -> "هاد المفتاح ديال Gemini."
        isGroq -> "هاد المفتاح ديال Groq."
        else -> "هاد المفتاح ما تعرفناهش، غادي يتجاهل ويخدم بالسيرفرات المجانية."
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("الإعدادات", style = Type.topBar, color = p.text) },
        text = {
            SettingsBody(
                version = version,
                toolsReady = toolsReady,
                toolsBusy = toolsBusy,
                toolsNote = toolsNote,
                allFiles = allFiles,
                onInstallTools = onInstallTools,
                onOpenAllFiles = onOpenAllFiles,
                key = key,
                onKey = { key = it },
                showKey = showKey,
                onToggleShowKey = { showKey = !showKey },
                isGroq = isGroq,
                keyHelper = keyHelper,
                model = if (isGroq) groqModel else geminiModel,
                onModel = { if (isGroq) groqModel = it else geminiModel = it },
                auto = auto,
                onAuto = { auto = it },
                confirm = confirm,
                onConfirm = { confirm = it }
            )
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(key.trim(), geminiModel.trim(), groqModel.trim(), auto, confirm)
                onSaved()
                onDismiss()
            }) { Text("حفظ", style = Type.button, color = p.accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء", style = Type.button, color = p.secondary) }
        }
    )
}

@Composable
internal fun SettingsBody(
    version: String,
    toolsReady: Boolean,
    toolsBusy: Boolean,
    toolsNote: String?,
    allFiles: Boolean,
    onInstallTools: () -> Unit,
    onOpenAllFiles: () -> Unit,
    key: String,
    onKey: (String) -> Unit,
    showKey: Boolean,
    onToggleShowKey: () -> Unit,
    isGroq: Boolean,
    keyHelper: String,
    model: String,
    onModel: (String) -> Unit,
    auto: Boolean,
    onAuto: (Boolean) -> Unit,
    confirm: Boolean,
    onConfirm: (Boolean) -> Unit
) {
    val p = LocalPalette.current
    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {

                Text("الموديل", style = Type.topBar, color = p.text)
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = model,
                    onValueChange = onModel,
                    label = { Text(if (isGroq) "موديل Groq" else "موديل Gemini", style = Type.caption) },
                    textStyle = Type.body,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    if (isGroq) {
                        "خليه خاوي وغادي يختار التطبيق موديل من حساب Groq ديالك بوحدو."
                    } else {
                        "الموديل اللي كيتستعمل مع مفتاح Gemini. خليه خاوي وغادي يختار التطبيق موديل صالح."
                    },
                    style = Type.caption,
                    color = p.secondary
                )

                Spacer(modifier = Modifier.height(18.dp))
                Text("المفتاح", style = Type.topBar, color = p.text)
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = key,
                    onValueChange = onKey,
                    label = { Text("مفتاح API (اختياري)", style = Type.caption) },
                    textStyle = Type.body,
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(
                            onClick = onToggleShowKey,
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text(if (showKey) "خبي" else "وري", style = Type.caption, color = p.accent)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(keyHelper, style = Type.caption, color = p.secondary)

                Spacer(modifier = Modifier.height(18.dp))
                Text("التنفيذ", style = Type.topBar, color = p.text)
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("التشغيل التلقائي", style = Type.body, color = p.text, modifier = Modifier.weight(1f))
                    Switch(checked = auto, onCheckedChange = onAuto)
                }
                Text(
                    "إلا كان مفتوح، الأمر كيتنفذ بوحدو من بعد ما يجي.",
                    style = Type.caption,
                    color = p.secondary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("سولني قبل ما نمسح ولا نبدل", style = Type.body, color = p.text, modifier = Modifier.weight(1f))
                    Switch(checked = confirm, onCheckedChange = onConfirm)
                }
                Text(
                    "غير الأوامر اللي كتمسح ولا كتبدل ملفات، حتى إلا كان التشغيل التلقائي مفتوح.",
                    style = Type.caption,
                    color = p.secondary
                )

                Spacer(modifier = Modifier.height(18.dp))
                Text("الأدوات", style = Type.topBar, color = p.text)
                Text(
                    when {
                        toolsBusy -> "كيتحمل…"
                        toolsReady -> isolateTechnical("busybox " + Tools.VERSION) + " مثبتة وكيتزاد لـ PATH ديال كل أمر."
                        else -> "ماشي مثبتة. الأوامر غادي تخدم غير بأدوات النظام."
                    },
                    style = Type.caption,
                    color = if (toolsReady) p.secondary else p.error
                )
                if (toolsNote != null) {
                    Text(toolsNote, style = Type.caption, color = p.secondary)
                }
                TextButton(
                    onClick = onInstallTools,
                    contentPadding = PaddingValues(horizontal = 0.dp),
                    enabled = !toolsBusy
                ) {
                    Text(if (toolsReady) "عاود ثبّت" else "ثبّت الأدوات", style = Type.button, color = p.accent)
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text("الوصول لجميع الملفات", style = Type.topBar, color = p.text)
                Text(
                    if (allFiles) {
                        "مفعل: التطبيق كيقدر يقرا ويكتب فكل مكان فالتخزين، وهادشي ضروري باش يعدل ملفات التطبيقات الأخرى."
                    } else {
                        "مطفي: التطبيق كيشوف غير الملفات ديالو. إلا فعّلتيه كيقدر يقرا ويكتب ويمسح فكل التخزين."
                    },
                    style = Type.caption,
                    color = if (allFiles) p.secondary else p.text
                )
                TextButton(
                    onClick = onOpenAllFiles,
                    contentPadding = PaddingValues(horizontal = 0.dp)
                ) {
                    Text(
                        if (allFiles) "بدل الإذن من إعدادات النظام" else "افتح إعدادات النظام وفعّلو",
                        style = Type.button,
                        color = p.accent
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))
                Text("الإصدار " + version, style = Type.caption, color = p.secondary)
            
    }
}

@Composable
internal fun StageRow(text: String, onCancel: (() -> Unit)?) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        PulsingDot(color = p.secondary)
        Spacer(modifier = Modifier.width(10.dp))
        Text(text = text, style = Type.caption, color = p.secondary, modifier = Modifier.weight(1f))
        if (onCancel != null) {
            TextButton(onClick = onCancel, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text("وقّف", style = Type.button, color = p.error)
            }
        }
    }
}

@Composable
private fun VideoRow(turn: Turn) {
    val p = LocalPalette.current
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text = turn.text, style = Type.body, color = p.text)
        Spacer(modifier = Modifier.height(10.dp))
        Surface(
            color = p.codeSurface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, p.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(380.dp),
                factory = { ctx ->
                    VideoView(ctx).apply {
                        val controller = MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        val target = turn.videoUri?.let { Uri.parse(it) }
                            ?: turn.videoPath?.let { Uri.fromFile(java.io.File(it)) }
                        if (target != null) setVideoURI(target)
                    }
                }
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row {
            TextButton(onClick = { openVideo(context, turn) }) {
                Text("حل الفيديو", style = Type.button, color = p.accent)
            }
            if (turn.videoUri != null) {
                TextButton(onClick = { shareVideo(context, turn.videoUri) }) {
                    Text("شارك", style = Type.button, color = p.secondary)
                }
            }
        }
    }
}

private fun openVideo(context: android.content.Context, turn: Turn) {
    try {
        val uri = turn.videoUri?.let { Uri.parse(it) }
            ?: turn.videoPath?.let { Uri.fromFile(java.io.File(it)) }
        if (uri == null) return
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "video/mp4")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(intent)
    } catch (e: Exception) {
    }
}

private fun shareVideo(context: android.content.Context, uri: String) {
    try {
        val intent = Intent(Intent.ACTION_SEND)
            .setType("video/mp4")
            .putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "شارك الفيديو"))
    } catch (e: Exception) {
    }
}

/**
 * True only when the message asks him to make a video. A sentence that merely mentions the
 * word ("كيفاش كيدير فيديو؟") belongs in the normal chat path, not in a three-minute render.
 */
private fun looksLikeVideoAsk(text: String): Boolean {
    val words = text.lowercase()
        .replace(Regex("[\\p{Punct}\\u060C\\u061B\\u061F\\u066B\\u066C]"), " ")
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
    if (words.isEmpty()) return false
    val noun = setOf("فيديو", "ڤيديو", "video", "مونتاج", "clip", "ريل", "reel")
    val ask = setOf(
        "دير", "ديري", "ديرو", "ديرلي", "صايب", "صايبلي", "صنع", "ولّد", "ولد", "اعمل", "عمل",
        "سجل", "خرج", "أنشئ", "انشئ", "بغيت", "بغيتي", "ابغي", "أبغي", "عايز", "اريد", "أريد",
        "عطيني", "عطيوني", "أعطني", "اعطني", "بغينا", "بغيتو",
        "create", "make", "generate", "render", "produce", "build"
    )
    val hasNoun = words.any { word -> noun.any { it == word } }
    if (!hasNoun) return false
    return words.any { word -> ask.any { it == word } }
}

private const val VIDEO_SYSTEM =
    "أنت كتخطط فيديو قصير بالدارجة المغربية.\n" +
    "جاوب غير بـ JSON، بلا أي كلام قبلو ولا من بعدو:\n" +
    "{\"title\": \"عنوان قصير\", \"scenes\": [{\"image\": \"english image prompt\", \"narration\": \"جملة قصيرة بالدارجة\"}]}\n" +
    "بين 3 و 6 مشاهد. image: وصف بالإنجليزية لصورة واقعية بلا أي كتابة فيها. " +
    "narration: جملة وحدة قصيرة كتوصف المشهد. اختار التفاصيل من طلبو بلا ما تسولو."
