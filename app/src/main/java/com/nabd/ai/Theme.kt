package com.nabd.ai

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Neutrals plus one accent. Dynamic colour is deliberately off. */
@Immutable
data class Palette(
    val background: Color,
    val surface: Color,
    val codeSurface: Color,
    val bubble: Color,
    val text: Color,
    val secondary: Color,
    val outline: Color,
    val accent: Color,
    val onAccent: Color,
    val error: Color
)

val LightPalette = Palette(
    background = Color(0xFFF6F7F5),
    surface = Color(0xFFFFFFFF),
    codeSurface = Color(0xFFEDF0EE),
    bubble = Color(0xFFE4EFEB),
    text = Color(0xFF141715),
    secondary = Color(0xFF59635F),
    outline = Color(0xFFDCE2DE),
    accent = Color(0xFF176B56),
    onAccent = Color(0xFFFFFFFF),
    error = Color(0xFFB3261E)
)

val DarkPalette = Palette(
    background = Color(0xFF121416),
    surface = Color(0xFF1B1F22),
    codeSurface = Color(0xFF20262A),
    bubble = Color(0xFF29343A),
    text = Color(0xFFEDF1F2),
    secondary = Color(0xFFA6AFB3),
    outline = Color(0xFF343A3E),
    accent = Color(0xFF83C9B5),
    onAccent = Color(0xFF0E1512),
    error = Color(0xFFFF7777)
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

fun schemeOf(p: Palette) = lightColorScheme(
    primary = p.accent,
    onPrimary = p.onAccent,
    background = p.background,
    onBackground = p.text,
    surface = p.background,
    onSurface = p.text,
    surfaceVariant = p.surface,
    onSurfaceVariant = p.secondary,
    outline = p.outline,
    error = p.error,
    onError = p.onAccent,
    primaryContainer = p.surface,
    onPrimaryContainer = p.text
)

fun darkSchemeOf(p: Palette) = darkColorScheme(
    primary = p.accent,
    onPrimary = p.onAccent,
    background = p.background,
    onBackground = p.text,
    surface = p.background,
    onSurface = p.text,
    surfaceVariant = p.surface,
    onSurfaceVariant = p.secondary,
    outline = p.outline,
    error = p.error,
    onError = p.onAccent,
    primaryContainer = p.surface,
    onPrimaryContainer = p.text
)
