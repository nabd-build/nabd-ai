package com.nabd.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test

class ScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(softButtons = false),
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    private val userTurn = Turn(id = 1, kind = Kind.USER, text = "وريني الملفات اللي فالمجلد الحالي")
    private val modelTurn = Turn(
        id = 2,
        kind = Kind.MODEL,
        text = "",
        explain = "هاد الأمر كيعرض ليك الملفات اللي كاينين فالمجلد الحالي.",
        command = "ls -la",
        provider = "Groq",
        exitCode = 0
    )
    private val modelWithOutput = modelTurn.copy(
        id = 3,
        output = "total 24\ndrwx------ 3 u0_a231 u0_a231 4096 Dec 13 09:10 .\ndrwx------ 4 u0_a231 u0_a231 4096 Dec 13 09:10 ..\n-rw------- 1 u0_a231 u0_a231  120 Dec 13 09:11 notes.txt"
    )

    @Composable
    private fun Frame(content: @Composable ColumnScope.() -> Unit) {
        val palette = DarkPalette
        CompositionLocalProvider(
            LocalPalette provides palette,
            LocalLayoutDirection provides LayoutDirection.Rtl
        ) {
            MaterialTheme(colorScheme = darkSchemeOf(palette)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.background)
                        .padding(horizontal = 16.dp)
                ) { content() }
            }
        }
    }

    @Test
    fun chat() {
        paparazzi.snapshot {
            Frame {
                TopBar(scrolled = false, onSettings = {})
                StatusStrip(toolsReady = true, allFiles = true)
                Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    TurnRow(turn = userTurn, isNewest = false, onRun = { _, _ -> }, onStop = {}, onRetry = {})
                    Column(modifier = Modifier.padding(top = 24.dp)) {
                        TurnRow(turn = modelTurn, isNewest = true, onRun = { _, _ -> }, onStop = {}, onRetry = {})
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                InputBar(value = "وريني شحال من مساحة باقية", onValueChange = {}, busy = false, onSend = {})
            }
        }
    }

    @Test
    fun chatAfterRun() {
        paparazzi.snapshot {
            Frame {
                TopBar(scrolled = true, onSettings = {})
                StatusStrip(toolsReady = true, allFiles = false)
                Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    TurnRow(turn = userTurn, isNewest = false, onRun = { _, _ -> }, onStop = {}, onRetry = {})
                    Column(modifier = Modifier.padding(top = 24.dp)) {
                        TurnRow(turn = modelWithOutput, isNewest = true, onRun = { _, _ -> }, onStop = {}, onRetry = {})
                    }
                }
            }
        }
    }

    private val failedTurn = modelTurn.copy(
        id = 5,
        command = "ls -la /sdcard/نبد",
        exitCode = 127,
        output = "/system/bin/sh: ls: not found\n"
    )

    @Test
    fun chatAfterFailure() {
        paparazzi.snapshot {
            Frame {
                TopBar(scrolled = true, onSettings = {})
                StatusStrip(toolsReady = false, allFiles = false)
                Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    TurnRow(turn = userTurn, isNewest = false, onRun = { _, _ -> }, onStop = {}, onRetry = {})
                    Column(modifier = Modifier.padding(top = 24.dp)) {
                        TurnRow(turn = failedTurn, isNewest = true, onRun = { _, _ -> }, onStop = {}, onRetry = {})
                    }
                }
            }
        }
    }

    @Test
    fun empty() {
        paparazzi.snapshot {
            Frame {
                TopBar(scrolled = false, onSettings = {})
                StatusStrip(toolsReady = true, allFiles = true)
                Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    EmptyState(onPick = {})
                }
            }
        }
    }

    @Test
    fun videoStage() {
        paparazzi.snapshot {
            Frame {
                TopBar(scrolled = false, onSettings = {})
                StatusStrip(toolsReady = true, allFiles = true)
                Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    TurnRow(turn = userTurn.copy(text = "دير ليا فيديو على طنجة"), isNewest = false, onRun = { _, _ -> }, onStop = {}, onRetry = {})
                    Column(modifier = Modifier.padding(top = 24.dp)) {
                        StageRow(text = "كنركب المشهد 2 من 4…", onCancel = {})
                    }
                }
            }
        }
    }

    @Test
    fun settings() {
        paparazzi.snapshot {
            Frame {
                SettingsBody(
                    version = "1.7.1",
                    toolsReady = true,
                    toolsBusy = false,
                    toolsNote = null,
                    allFiles = false,
                    onInstallTools = {},
                    onOpenAllFiles = {},
                    key = "gsk_9f2c",
                    onKey = {},
                    showKey = false,
                    onToggleShowKey = {},
                    isGroq = true,
                    keyHelper = "هاد المفتاح ديال Groq.",
                    model = "",
                    onModel = {},
                    auto = true,
                    onAuto = {},
                    confirm = true,
                    onConfirm = {}
                )
            }
        }
    }

    @Test
    fun fallbackWaiting() {
        paparazzi.snapshot {
            Frame {
                TopBar(scrolled = false, onSettings = {})
                StatusStrip(toolsReady = false, allFiles = false)
                Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    TurnRow(turn = userTurn, isNewest = false, onRun = { _, _ -> }, onStop = {}, onRetry = {})
                    Column(modifier = Modifier.padding(top = 24.dp)) {
                        LoadingRow(slow = true, notice = "السيرفر مشغول. كنتسنى 25 ثانية وعاود نجرب…")
                    }
                    Column(modifier = Modifier.padding(top = 24.dp)) {
                        TurnRow(
                            turn = modelTurn.copy(id = 9, provider = "OVH", fallback = true, exitCode = null),
                            isNewest = false,
                            onRun = { _, _ -> },
                            onStop = {},
                            onRetry = {}
                        )
                    }
                }
            }
        }
    }
}
