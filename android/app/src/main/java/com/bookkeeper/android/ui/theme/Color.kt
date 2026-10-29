package com.bookkeeper.android.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Mirrors client/src/index.css; the neutral primary and violet brand have separate roles. */
@Immutable
data class BookKeeperColors(
    val background: Color,
    val foreground: Color,
    val card: Color,
    val popover: Color,
    val muted: Color,
    val mutedForeground: Color,
    val subtleForeground: Color,
    val accent: Color,
    val border: Color,
    val input: Color,
    val ring: Color,
    val primary: Color,
    val primaryForeground: Color,
    val brand: Color,
    val destructive: Color,
    val success: Color,
    val warning: Color,
    val highlight: Color,
    val insetHighlight: Color,
    val shadow: Color,
)

val LightBookKeeperColors = BookKeeperColors(
    background = Color(0xFFFFFFFF),
    foreground = Color(0xFF0A0A0A),
    card = Color(0xFFFFFFFF),
    popover = Color(0xFFFFFFFF),
    muted = Color(0xFFF4F4F5),
    mutedForeground = Color(0xFF71717A),
    subtleForeground = Color(0xFFA1A1AA),
    accent = Color(0xFFF4F4F5),
    border = Color.Black.copy(alpha = 0.08f),
    input = Color.Black.copy(alpha = 0.12f),
    ring = Color.Black.copy(alpha = 0.35f),
    primary = Color(0xFF0A0A0A),
    primaryForeground = Color(0xFFFAFAFA),
    brand = Color(0xFF5E5CE6),
    destructive = Color(0xFFDC2626),
    success = Color(0xFF16A34A),
    warning = Color(0xFFB45309),
    highlight = Color.Black.copy(alpha = 0.12f),
    insetHighlight = Color.White.copy(alpha = 0.8f),
    shadow = Color.Black.copy(alpha = 0.04f),
)

val DarkBookKeeperColors = BookKeeperColors(
    background = Color(0xFF08090A),
    foreground = Color(0xFFEDEDEF),
    card = Color(0xFF0F1011),
    popover = Color(0xFF141516),
    muted = Color(0xFF17181A),
    mutedForeground = Color(0xFF8A8F98),
    subtleForeground = Color(0xFF62666D),
    accent = Color(0xFF1B1C1E),
    border = Color.White.copy(alpha = 0.07f),
    input = Color.White.copy(alpha = 0.1f),
    ring = Color.White.copy(alpha = 0.35f),
    primary = Color(0xFFEDEDEF),
    primaryForeground = Color(0xFF08090A),
    brand = Color(0xFF7C7BF0),
    destructive = Color(0xFFF87171),
    success = Color(0xFF4ADE80),
    warning = Color(0xFFFBBF24),
    highlight = Color.White.copy(alpha = 0.16f),
    insetHighlight = Color.White.copy(alpha = 0.04f),
    shadow = Color.Black.copy(alpha = 0.4f),
)

val LocalBookKeeperColors = staticCompositionLocalOf { DarkBookKeeperColors }
