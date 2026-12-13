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
    val text: Color,
    val secondary: Color,
    val outline: Color,
    val accent: Color,
    val onAccent: Color,
    val error: Color
)

val LightPalette = Palette(
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFF2F2F2),
    codeSurface = Color(0xFFF7F7F7),
    text = Color(0xFF171717),
    secondary = Color(0xFF5D5D5D),
    outline = Color(0xFFE3E3E3),
    accent = Color(0xFF0F6B5C),
    onAccent = Color(0xFFFFFFFF),
    error = Color(0xFFB3261E)
)

val DarkPalette = Palette(
    background = Color(0xFF171717),
    surface = Color(0xFF2A2A2A),
    codeSurface = Color(0xFF0E0E0E),
    text = Color(0xFFECECEC),
    secondary = Color(0xFFA8A8A8),
    outline = Color(0xFF383838),
    accent = Color(0xFF5FD0B8),
    onAccent = Color(0xFF171717),
    error = Color(0xFFF2B8B5)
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
