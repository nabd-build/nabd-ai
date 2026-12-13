package com.nabd.ai

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val ArabicFamily = FontFamily(
    Font(R.font.ibm_plex_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_semibold, FontWeight.SemiBold)
)

val MonoFamily = FontFamily(Font(R.font.jetbrains_mono, FontWeight.Normal))

object Type {
    val headline = TextStyle(
        fontFamily = ArabicFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp, lineHeight = 34.sp, letterSpacing = 0.sp
    )
    val topBar = TextStyle(
        fontFamily = ArabicFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp, lineHeight = 24.sp, letterSpacing = 0.sp
    )
    val body = TextStyle(
        fontFamily = ArabicFamily, fontWeight = FontWeight.Normal,
        fontSize = 16.sp, lineHeight = 26.sp, letterSpacing = 0.sp
    )
    val userBody = TextStyle(
        fontFamily = ArabicFamily, fontWeight = FontWeight.Normal,
        fontSize = 15.sp, lineHeight = 24.sp, letterSpacing = 0.sp
    )
    val heading = TextStyle(
        fontFamily = ArabicFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp, lineHeight = 28.sp, letterSpacing = 0.sp
    )
    val button = TextStyle(
        fontFamily = ArabicFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp
    )
    val command = TextStyle(
        fontFamily = MonoFamily, fontWeight = FontWeight.Normal,
        fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.sp
    )
    val caption = TextStyle(
        fontFamily = ArabicFamily, fontWeight = FontWeight.Normal,
        fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.sp
    )
}
