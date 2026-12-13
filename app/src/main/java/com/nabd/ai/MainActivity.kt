package com.nabd.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Ink = Color(0xFF0E1116)
private val Accent = Color(0xFF4ADE80)
private val CodeSurface = Color(0xFF0E1116)
private val OutputSurface = Color(0xFF171D25)
private val CodeText = Color(0xFFE6E9EF)
private val CodeMuted = Color(0xFF9AA4B2)

private val SAMPLES = listOf(
    "وريني الملفات اللي فالمجلد الحالي",
    "شحال من مساحة باقية فالتليفون",
    "قلب على ملفات PDF فالتخزين"
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkScheme() else lightScheme()) {
                App()
            }
        }
    }
}

private fun lightScheme() = lightColorScheme(
    primary = Accent,
    onPrimary = Ink,
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF11161C),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF11161C),
    surfaceVariant = Color(0xFFF1F3F6),
    onSurfaceVariant = Color(0xFF4B5563),
    primaryContainer = Color(0xFFE9F8EF),
    onPrimaryContainer = Color(0xFF11161C),
    error = Color(0xFFB3261E)
)

private fun darkScheme() = darkColorScheme(
    primary = Accent,
    onPrimary = Ink,
    background = Ink,
    onBackground = Color(0xFFE6E9EF),
    surface = Ink,
    onSurface = Color(0xFFE6E9EF),
    surfaceVariant = Color(0xFF1A2028),
    onSurfaceVariant = Color(0xFFA8B1BD),
    primaryContainer = Color(0xFF1B2A22),
    onPrimaryContainer = Color(0xFFE6E9EF),
    error = Color(0xFFFFB4AB)
)

@Composable
private fun App() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()
    val turns = remember { mutableStateListOf<Turn>() }
    val listState = rememberLazyListState()

    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var autoRun by remember { mutableStateOf(prefs.autoRun) }
    var nextId by remember { mutableStateOf(1L) }

    fun runCommand(turnId: Long, command: String) {
        val index = turns.indexOfFirst { it.id == turnId }
        if (index < 0 || turns[index].running) return
        turns[index] = turns[index].copy(running = true, output = "", exitCode = null)
        scope.launch {
            val result = withContext(Dispatchers.IO) { Shell.run(command) }
            val now = turns.indexOfFirst { it.id == turnId }
            if (now >= 0) {
                val body = if (result.text.isBlank()) "(ما كان حتى ناتج)" else result.text
                turns[now] = turns[now].copy(running = false, output = body, exitCode = result.exit)
            }
        }
    }

    fun sendPrompt(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || busy) return
        busy = true
        turns.add(Turn(id = nextId++, kind = Kind.USER, text = clean))
        val history = buildHistory(turns.dropLast(1))
        val key = prefs.apiKey
        val model = prefs.model
        val auto = prefs.autoRun
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { Llm.ask(key, model, history, clean) }
                val id = nextId++
                turns.add(
                    Turn(
                        id = id,
                        kind = Kind.MODEL,
                        text = "",
                        explain = result.explain,
                        command = result.command
                    )
                )
                busy = false
                if (auto) runCommand(id, result.command)
            } catch (e: Llm.LlmException) {
                turns.add(Turn(id = nextId++, kind = Kind.ERROR, text = e.arabic, retryPrompt = clean))
                busy = false
            } catch (e: Exception) {
                turns.add(
                    Turn(
                        id = nextId++,
                        kind = Kind.ERROR,
                        text = "تعذر الاتصال. تحقق من الإنترنت وعاود المحاولة.",
                        retryPrompt = clean
                    )
                )
                busy = false
            }
        }
    }

    LaunchedEffect(turns.size) {
        if (turns.isNotEmpty()) {
            listState.animateScrollToItem(turns.size - 1)
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().imePadding()) {
                TopBar(onSettings = { showSettings = true })

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    if (turns.isEmpty()) {
                        item(key = "empty") { EmptyState(onPick = { sendPrompt(it) }) }
                    }
                    items(turns, key = { it.id }) { turn ->
                        TurnRow(
                            turn = turn,
                            autoRun = autoRun,
                            onRun = { id, command -> runCommand(id, command) },
                            onRetry = { prompt -> sendPrompt(prompt) }
                        )
                    }
                }

                Composer(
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
    }

    if (showSettings) {
        SettingsDialog(
            prefs = prefs,
            onDismiss = { showSettings = false },
            onSaved = { autoRun = prefs.autoRun }
        )
    }
}

private fun buildHistory(turns: List<Turn>): List<Pair<String, String>> {
    val pairs = ArrayList<Pair<String, String>>()
    for (turn in turns) {
        when (turn.kind) {
            Kind.USER -> pairs.add("user" to turn.text)
            Kind.MODEL -> pairs.add("model" to (turn.command ?: ""))
            else -> Unit
        }
    }
    return pairs.takeLast(6)
}

@Composable
private fun TopBar(onSettings: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "AI Terminal",
            modifier = Modifier.weight(1f),
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground
        )
        IconButton(onClick = onSettings) {
            Text("⚙", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EmptyState(onPick: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 40.dp)) {
        Text(
            text = "اكتب طلبك، والتطبيق كيحولو لأمر ديال الشل.",
            fontSize = 16.sp,
            lineHeight = 24.sp,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(22.dp))
        for (sample in SAMPLES) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clickable { onPick(sample) }
            ) {
                Text(
                    text = sample,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun TurnRow(
    turn: Turn,
    autoRun: Boolean,
    onRun: (Long, String) -> Unit,
    onRetry: (String) -> Unit
) {
    when (turn.kind) {
        Kind.USER -> Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.widthIn(max = 320.dp)
            ) {
                Text(
                    text = turn.text,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    fontSize = 16.sp,
                    lineHeight = 24.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = TextStyle(textDirection = TextDirection.Content)
                )
            }
        }

        Kind.ERROR -> {
            val prompt = turn.retryPrompt
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = turn.text,
                    modifier = Modifier.weight(1f),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (prompt != null) {
                    TextButton(onClick = { onRetry(prompt) }) {
                        Text("عاود", fontSize = 13.sp)
                    }
                }
            }
        }

        Kind.MODEL -> Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = turn.explain ?: "",
                fontSize = 16.sp,
                lineHeight = 25.sp,
                color = MaterialTheme.colorScheme.onBackground
            )
            val command = turn.command
            if (command != null) {
                Spacer(modifier = Modifier.height(10.dp))
                CodeBlock(turn = turn, command = command, autoRun = autoRun, onRun = onRun)
            }
        }
    }
}

@Composable
private fun CodeBlock(turn: Turn, command: String, autoRun: Boolean, onRun: (Long, String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Surface(color = CodeSurface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            SelectionContainer {
                Text(
                    text = command,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    color = CodeText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    style = TextStyle(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                turn.running -> Text(
                    "كيتنفذ...",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                turn.exitCode != null -> Text(
                    text = if (turn.exitCode == 0) "تنفذ · نجح" else "تنفذ · كود الخروج ${turn.exitCode}",
                    fontSize = 12.sp,
                    color = if (turn.exitCode == 0) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.error
                )

                !autoRun -> TextButton(onClick = { onRun(turn.id, command) }) {
                    Text("شغل", fontSize = 13.sp)
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = { clipboard.setText(AnnotatedString(command)) }) {
                Text("نسخ", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val output = turn.output
        if (output != null && output.isNotEmpty()) {
            OutputBlock(turnId = turn.id, output = output)
        }
    }
}

@Composable
private fun OutputBlock(turnId: Long, output: String) {
    val lines = output.lines()
    val isLong = lines.size > 6 || output.length > 420
    var expanded by remember(turnId) { mutableStateOf(!isLong) }

    Column(modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Surface(color = OutputSurface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                if (expanded) {
                    SelectionContainer {
                        Text(
                            text = output,
                            modifier = Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                            color = CodeText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            style = TextStyle(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left)
                        )
                    }
                } else {
                    Text(
                        text = summaryOf(lines),
                        fontSize = 12.sp,
                        color = CodeMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontFamily = FontFamily.Monospace,
                        style = TextStyle(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left)
                    )
                }
            }
        }
        if (isLong) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(
                    text = if (expanded) "طوي" else "عرض الكل · ${lines.size} سطر",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun summaryOf(lines: List<String>): String {
    val first = lines.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    val head = if (first.length > 52) first.take(52) + "…" else first
    return if (lines.size > 1) "$head  ·  ${lines.size} سطر" else head
}

@Composable
private fun Composer(value: String, onValueChange: (String) -> Unit, busy: Boolean, onSend: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.weight(1f)
        ) {
            TextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("شنو بغيتي ندير؟", fontSize = 15.sp) },
                maxLines = 5,
                textStyle = TextStyle(fontSize = 16.sp, textDirection = TextDirection.Content),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() })
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        FilledIconButton(
            onClick = onSend,
            enabled = !busy && value.isNotBlank(),
            modifier = Modifier.size(46.dp)
        ) {
            Text("↑", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SettingsDialog(prefs: Prefs, onDismiss: () -> Unit, onSaved: () -> Unit) {
    var key by remember { mutableStateOf(prefs.apiKey) }
    var model by remember { mutableStateOf(prefs.model) }
    var auto by remember { mutableStateOf(prefs.autoRun) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("الإعدادات") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("التشغيل التلقائي", modifier = Modifier.weight(1f), fontSize = 15.sp)
                    Switch(checked = auto, onCheckedChange = { auto = it })
                }
                Text(
                    "إلا كان مفتوح، الأمر كيتنفذ بوحدو من بعد ما يجي، بلا ما تضغط على زر التشغيل.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("مفتاح Gemini (اختياري)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "خليه خاوي وغادي يخدم التطبيق بالسيرفرات المجانية بلا مفتاح. إلا كانو مشغولين، المفتاح هو الحل الأخير.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("موديل Gemini") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                prefs.apiKey = key.trim()
                prefs.model = model.trim()
                prefs.autoRun = auto
                onSaved()
                onDismiss()
            }) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}
