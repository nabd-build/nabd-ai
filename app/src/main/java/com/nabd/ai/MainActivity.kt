package com.nabd.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SAMPLES = listOf(
    "وريني الملفات اللي فالمجلد الحالي",
    "شحال من مساحة باقية فالتليفون",
    "شكون أنا فهاد الجهاز"
)

/** Commands with nothing but a plain word and simple arguments can run on one tap. */
private val READ_ONLY = setOf(
    "ls", "df", "date", "getprop", "pwd", "whoami", "id", "uname",
    "cat", "du", "free", "uptime", "ps", "wc", "head", "tail", "stat"
)

private val SPECIAL = listOf(";", "|", "&", ">", "<", "$", "(", ")", "\n", "`")

private fun needsConfirm(command: String): Boolean {
    val cmd = command.trim()
    if (cmd.isEmpty()) return true
    if (SPECIAL.any { cmd.contains(it) }) return true
    val first = cmd.split(Regex("\\s+")).firstOrNull()?.substringAfterLast('/') ?: return true
    return first !in READ_ONLY
}

private val ARABIC_RUN = Regex("[\u0600-\u06FF\u0750-\u077F]+")

/** Display only: a left-to-right mark after Arabic arguments so they do not visually swap. */
private fun forDisplay(command: String): String = ARABIC_RUN.replace(command) { it.value + "\u200E" }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val dark = isSystemInDarkTheme()
            val palette = if (dark) DarkPalette else LightPalette
            CompositionLocalProvider(LocalPalette provides palette) {
                MaterialTheme(colorScheme = if (dark) darkSchemeOf(palette) else schemeOf(palette)) {
                    App()
                }
            }
        }
    }
}

@Composable
private fun App() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()
    val turns = remember { mutableStateListOf<Turn>() }
    val jobs = remember { mutableMapOf<Long, Shell.Job>() }
    val listState = rememberLazyListState()
    val palette = LocalPalette.current

    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var slow by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var autoRun by remember { mutableStateOf(prefs.autoRun) }
    var nextId by remember { mutableStateOf(1L) }

    fun runNow(turnId: Long, command: String) {
        val index = turns.indexOfFirst { it.id == turnId }
        if (index < 0 || turns[index].running) return
        turns[index] = turns[index].copy(running = true, output = "", exitCode = null)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                Shell.run(command) { job -> jobs[turnId] = job }
            }
            jobs.remove(turnId)
            val now = turns.indexOfFirst { it.id == turnId }
            if (now >= 0) {
                var body = result.text
                if (result.truncated) body = body + "\n… (الناتج طويل، تقص)"
                if (body.isBlank()) body = "(ما كان حتى ناتج)"
                turns[now] = turns[now].copy(
                    running = false,
                    output = body,
                    exitCode = result.exit
                )
            }
        }
    }

    fun requestRun(turnId: Long, command: String) {
        if (needsConfirm(command)) {
            pending = turnId to command
        } else {
            runNow(turnId, command)
        }
    }

    fun stopRun(turnId: Long) {
        jobs[turnId]?.cancel()
    }

    fun sendPrompt(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || busy) return
        busy = true
        turns.add(Turn(id = nextId++, kind = Kind.USER, text = clean))
        val history = buildHistory(turns.dropLast(1))
        val key = prefs.apiKey
        val model = prefs.model
        val groqModel = prefs.groqModel
        val auto = prefs.autoRun
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { Llm.ask(key, model, groqModel, history, clean, prefs) }
                val id = nextId++
                turns.add(
                    Turn(
                        id = id,
                        kind = Kind.MODEL,
                        text = "",
                        explain = result.explain,
                        command = result.command,
                        provider = result.provider
                    )
                )
                busy = false
                val command = result.command
                if (auto && command != null) requestRun(id, command)
            } catch (e: Llm.LlmException) {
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

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                if (turns.isEmpty() && !busy) {
                    item(key = "empty") { EmptyState(onPick = { sendPrompt(it) }) }
                }
                items(turns, key = { it.id }) { turn ->
                    TurnRow(
                        turn = turn,
                        onRun = { id, command -> requestRun(id, command) },
                        onStop = { id -> stopRun(id) },
                        onRetry = { prompt -> sendPrompt(prompt) }
                    )
                }
                if (busy) {
                    item(key = "loading") { LoadingRow(slow = slow) }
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
            prefs = prefs,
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
private fun TopBar(scrolled: Boolean, onSettings: () -> Unit) {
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
private fun EmptyState(onPick: (String) -> Unit) {
    val p = LocalPalette.current
    Column(modifier = Modifier.fillMaxWidth().padding(top = 32.dp)) {
        Text(
            text = "اكتب طلبك، والتطبيق كيحولو لأمر ديال الشل.",
            style = Type.headline,
            color = p.text
        )
        Spacer(modifier = Modifier.height(20.dp))
        for (sample in SAMPLES) {
            Surface(
                color = p.surface,
                shape = RoundedCornerShape(20.dp),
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

@Composable
private fun TurnRow(
    turn: Turn,
    onRun: (Long, String) -> Unit,
    onStop: (Long) -> Unit,
    onRetry: (String) -> Unit
) {
    val p = LocalPalette.current
    when (turn.kind) {
        Kind.USER -> Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start
        ) {
            Surface(
                color = p.surface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.widthIn(max = 300.dp)
            ) {
                Text(
                    text = turn.text,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    style = Type.body.copy(textDirection = TextDirection.Rtl),
                    color = p.text
                )
            }
        }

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
                    text = turn.explain,
                    style = Type.body.copy(textDirection = TextDirection.Rtl),
                    color = p.text
                )
            }
            val command = turn.command
            if (command != null) {
                CommandBlock(turn = turn, command = command, onRun = onRun, onStop = onStop)
            }
            val output = turn.output
            if (output != null && output.isNotEmpty()) {
                OutputBlock(turnId = turn.id, output = output, ok = turn.exitCode == 0)
            }
            val provider = turn.provider
            if (provider != null) {
                Text(
                    text = "جاوب: " + provider,
                    style = Type.caption,
                    color = p.secondary
                )
            }
        }
    }
}

@Composable
private fun CommandBlock(
    turn: Turn,
    command: String,
    onRun: (Long, String) -> Unit,
    onStop: (Long) -> Unit
) {
    val p = LocalPalette.current
    val clipboard = LocalClipboardManager.current

    Column(modifier = Modifier.fillMaxWidth()) {
        Surface(color = p.codeSurface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(40.dp).padding(start = 14.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("الأمر", style = Type.caption, color = p.secondary, modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = { clipboard.setText(AnnotatedString(command)) },
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("نسخ", style = Type.caption, color = p.accent)
                    }
                }
                SelectionContainer {
                    Text(
                        text = forDisplay(command),
                        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                        style = Type.command.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left),
                        color = p.text
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Box(modifier = Modifier.height(48.dp), contentAlignment = Alignment.CenterStart) {
            when {
                turn.running -> OutlinedButton(
                    onClick = { onStop(turn.id) },
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, p.outline),
                    contentPadding = PaddingValues(horizontal = 18.dp),
                    modifier = Modifier.height(40.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = p.accent,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("وقّف", style = Type.button, color = p.text)
                }

                turn.exitCode != null -> OutlinedButton(
                    onClick = { onRun(turn.id, command) },
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, p.outline),
                    contentPadding = PaddingValues(horizontal = 18.dp),
                    modifier = Modifier.height(40.dp)
                ) {
                    Text("عاود شغّل", style = Type.button, color = p.text)
                }

                else -> Button(
                    onClick = { onRun(turn.id, command) },
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    contentPadding = PaddingValues(horizontal = 22.dp),
                    modifier = Modifier.height(40.dp)
                ) {
                    Text("شغّل", style = Type.button)
                }
            }
        }
    }
}

@Composable
private fun OutputBlock(turnId: Long, output: String, ok: Boolean) {
    val p = LocalPalette.current
    val lines = output.lines()
    val more = lines.size > 8
    var expanded by remember(turnId) { mutableStateOf(false) }
    val shown = if (more && !expanded) lines.take(8).joinToString("\n") else output

    Surface(color = p.codeSurface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 12.dp)) {
            Text(
                text = if (ok) "تم" else "ما خدمش",
                style = Type.caption,
                color = if (ok) p.accent else p.error
            )
            Spacer(modifier = Modifier.height(6.dp))
            SelectionContainer {
                Text(
                    text = shown,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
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
                    Text(if (expanded) "طوي" else "شوف كلشي", style = Type.caption, color = p.accent)
                }
            }
        }
    }
}

@Composable
private fun LoadingRow(slow: Boolean) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        PulsingDot(color = p.secondary)
        if (slow) {
            Spacer(modifier = Modifier.width(10.dp))
            Text("باقي كنفكر…", style = Type.caption, color = p.secondary)
        }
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
private fun InputBar(value: String, onValueChange: (String) -> Unit, busy: Boolean, onSend: () -> Unit) {
    val p = LocalPalette.current
    val canSend = !busy && value.isNotBlank()

    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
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
                        .size(40.dp)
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
        title = { Text("هاد الأمر ماشي غير قراية", style = Type.topBar, color = p.text) },
        text = {
            Column {
                Text(
                    "يمكن يبدل ولا يمسح شي حاجة. راجعو قبل ما تشغلو.",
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
private fun SettingsDialog(prefs: Prefs, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val p = LocalPalette.current
    var key by remember { mutableStateOf(prefs.apiKey) }
    var geminiModel by remember { mutableStateOf(prefs.model) }
    var groqModel by remember { mutableStateOf(prefs.groqModel) }
    var auto by remember { mutableStateOf(prefs.autoRun) }
    val isGroq = key.trim().startsWith("gsk_")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("الإعدادات", style = Type.topBar, color = p.text) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("التشغيل التلقائي", style = Type.body, color = p.text, modifier = Modifier.weight(1f))
                    Switch(checked = auto, onCheckedChange = { auto = it })
                }
                Text(
                    "إلا كان مفتوح، الأمر كيتنفذ بوحدو من بعد ما يجي. الأوامر اللي ماشي غير قراية كيسولك قبل.",
                    style = Type.caption,
                    color = p.secondary
                )
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("مفتاح Gemini (اختياري)", style = Type.caption) },
                    textStyle = Type.body,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "المفتاح اختياري: مفتاح Gemini كيبدا بـ AIza، ومفتاح Groq كيبدا بـ gsk_. إلا خليتيه خاوي كيخدم التطبيق بالسيرفرات المجانية.",
                    style = Type.caption,
                    color = p.secondary
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = if (isGroq) groqModel else geminiModel,
                    onValueChange = { if (isGroq) groqModel = it else geminiModel = it },
                    label = { Text(if (isGroq) "موديل Groq" else "موديل Gemini", style = Type.caption) },
                    textStyle = Type.body,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    if (isGroq) "كتب اسم الموديل اللي عطاك Groq، بحال ما هو." else "الموديل اللي كيتستعمل مع مفتاح Gemini.",
                    style = Type.caption,
                    color = p.secondary
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                prefs.apiKey = key.trim()
                prefs.model = geminiModel.trim()
                prefs.groqModel = groqModel.trim()
                prefs.autoRun = auto
                onSaved()
                onDismiss()
            }) { Text("حفظ", style = Type.button, color = p.accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء", style = Type.button, color = p.secondary) }
        }
    )
}
