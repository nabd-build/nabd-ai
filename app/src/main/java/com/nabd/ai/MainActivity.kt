package com.nabd.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CodeBg = Color(0xFF1B1B1F)
private val CodeFg = Color(0xFFE8E8E8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF4ADE80),
                    onPrimary = Color(0xFF0E1116)
                )
            ) {
                App()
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
    val listState = rememberLazyListState()

    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var hasKey by remember { mutableStateOf(prefs.usingGemini) }
    var nextId by remember { mutableStateOf(1L) }

    fun runCommand(turnId: Long, command: String) {
        val index = turns.indexOfFirst { it.id == turnId }
        if (index < 0 || turns[index].running) return
        turns[index] = turns[index].copy(running = true, output = "")
        scope.launch {
            val result = withContext(Dispatchers.IO) { Shell.run(command) }
            val now = turns.indexOfFirst { it.id == turnId }
            if (now >= 0) {
                val body = if (result.text.isBlank()) "(ما كان حتى ناتج)" else result.text
                turns[now] = turns[now].copy(running = false, output = body)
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
                TopBar(
                    providerLabel = if (hasKey) "Gemini" else "مجاني بلا مفتاح",
                    onSettings = { showSettings = true }
                )

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (turns.isEmpty()) {
                        item(key = "hint") { IntroCard() }
                    }
                    items(turns, key = { it.id }) { turn ->
                        TurnRow(
                            turn = turn,
                            onRun = { id, command -> runCommand(id, command) },
                            onRetry = { prompt -> sendPrompt(prompt) }
                        )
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
    }

    if (showSettings) {
        SettingsDialog(
            prefs = prefs,
            onDismiss = { showSettings = false },
            onSaved = { hasKey = prefs.usingGemini }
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
private fun TopBar(providerLabel: String, onSettings: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primary) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "AI Terminal",
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = providerLabel,
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 12.sp
                )
            }
            TextButton(onClick = onSettings) {
                Text("الإعدادات", color = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
private fun IntroCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("كتب طلبك بالدارجة، بالعربية، ولا بالإنجليزية.", fontSize = 15.sp)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "التطبيق كيقلب الطلب لأمر ديال الشل، كيوريك الأمر وشنو كيدير، ومن بعد كتقرر واش تشغلو.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TurnRow(turn: Turn, onRun: (Long, String) -> Unit, onRetry: (String) -> Unit) {
    when (turn.kind) {
        Kind.USER -> Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(0.92f)
            ) {
                Text(
                    text = turn.text,
                    modifier = Modifier.padding(12.dp),
                    fontSize = 16.sp,
                    style = TextStyle(textDirection = TextDirection.Content)
                )
            }
        }

        Kind.ERROR -> Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFE9E6))
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(turn.text, fontSize = 14.sp, color = Color(0xFF8A1C0B))
                val prompt = turn.retryPrompt
                if (prompt != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = { onRetry(prompt) }) {
                        Text("عاود المحاولة")
                    }
                }
            }
        }

        Kind.MODEL -> CommandCard(turn, onRun)
    }
}

@Composable
private fun CommandCard(turn: Turn, onRun: (Long, String) -> Unit) {
    val command = turn.command ?: return
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = turn.explain ?: "",
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Surface(color = CodeBg, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = command,
                    modifier = Modifier.padding(10.dp),
                    color = CodeFg,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    style = TextStyle(textDirection = TextDirection.Ltr),
                    textAlign = TextAlign.Left
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { onRun(turn.id, command) }, enabled = !turn.running) {
                    Text(if (turn.running) "كيتنفذ..." else "شغل")
                }
                if (turn.running) {
                    Spacer(modifier = Modifier.width(12.dp))
                    CircularProgressIndicator(modifier = Modifier.width(18.dp).height(18.dp))
                }
            }
            val output = turn.output
            if (output != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text("الناتج", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(4.dp))
                Surface(
                    color = CodeBg,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = output,
                        modifier = Modifier
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                        color = CodeFg,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        style = TextStyle(textDirection = TextDirection.Ltr),
                        textAlign = TextAlign.Left
                    )
                }
            }
        }
    }
}

@Composable
private fun InputBar(value: String, onValueChange: (String) -> Unit, busy: Boolean, onSend: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text("شنو بغيتي ندير؟") },
                maxLines = 4,
                textStyle = TextStyle(fontSize = 16.sp, textDirection = TextDirection.Content),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() })
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(onClick = onSend, enabled = !busy && value.isNotBlank()) {
                Text(if (busy) "..." else "صيفط")
            }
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
