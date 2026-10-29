package com.bookkeeper.android.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.bookkeeper.android.R

val GeistFontFamily = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
    Font(R.font.geist_bold, FontWeight.Bold),
)

val GeistMonoFontFamily = FontFamily(
    Font(R.font.geist_mono_regular, FontWeight.Normal),
    Font(R.font.geist_mono_medium, FontWeight.Medium),
)

private fun sans(size: Int, lineHeight: Int, weight: FontWeight = FontWeight.Normal, tracking: Float = 0f) = TextStyle(
    fontFamily = GeistFontFamily,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = tracking.sp,
    fontFeatureSettings = "cv11, ss01",
)

val BookKeeperMaterialTypography = Typography(
    displayLarge = sans(36, 44, FontWeight.SemiBold, -0.72f),
    displayMedium = sans(32, 40, FontWeight.SemiBold, -0.64f),
    displaySmall = sans(28, 36, FontWeight.SemiBold, -0.56f),
    headlineLarge = sans(24, 32, FontWeight.SemiBold, -0.48f),
    headlineMedium = sans(20, 28, FontWeight.SemiBold, -0.4f),
    headlineSmall = sans(18, 26, FontWeight.SemiBold, -0.36f),
    titleLarge = sans(18, 26, FontWeight.SemiBold, -0.36f),
    titleMedium = sans(14, 20, FontWeight.Medium, -0.14f),
    titleSmall = sans(13, 20, FontWeight.Medium),
    bodyLarge = sans(14, 22),
    bodyMedium = sans(13, 20),
    bodySmall = sans(12, 18),
    labelLarge = sans(13, 20, FontWeight.Medium),
    labelMedium = sans(12, 18, FontWeight.Medium),
    labelSmall = sans(11, 16, FontWeight.Medium),
)

/** Financial and ledger styles use the same monospace figures as the website. */
object BookKeeperTypography {
    val metric = TextStyle(
        fontFamily = GeistMonoFontFamily, fontSize = 18.sp, lineHeight = 26.sp,
        fontWeight = FontWeight.Medium, letterSpacing = (-0.45).sp, fontFeatureSettings = "tnum",
    )
    val amount = TextStyle(
        fontFamily = GeistMonoFontFamily, fontSize = 13.sp, lineHeight = 20.sp,
        fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum",
    )
    val date = TextStyle(
        fontFamily = GeistMonoFontFamily, fontSize = 12.sp, lineHeight = 18.sp,
        fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum",
    )
    val count = date.copy(fontSize = 11.sp)
    val pageTitle = sans(22, 30, FontWeight.SemiBold, -0.44f)
    val sectionTitle = sans(14, 20, FontWeight.Medium, -0.14f)
}
