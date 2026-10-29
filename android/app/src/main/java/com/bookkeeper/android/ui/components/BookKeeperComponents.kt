package com.bookkeeper.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.error
import com.bookkeeper.android.ui.theme.BookKeeperShapes
import com.bookkeeper.android.ui.theme.BookKeeperSpacing
import com.bookkeeper.android.ui.theme.LocalBookKeeperColors
import com.bookkeeper.android.ui.theme.LocalThemePreference

@Composable
fun BookKeeperCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalBookKeeperColors.current
    Surface(
        modifier = modifier,
        color = colors.card,
        contentColor = colors.foreground,
        shape = BookKeeperShapes.card,
        border = BorderStroke(1.dp, colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) { Column(content = content) }
}

@Composable
fun BookKeeperButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    outlined: Boolean = false,
) {
    val colors = LocalBookKeeperColors.current
    val touchTarget = modifier.heightIn(min = BookKeeperSpacing.minimumTouchTarget)
    val padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    if (outlined) {
        OutlinedButton(
            onClick = onClick, modifier = touchTarget, enabled = enabled,
            shape = BookKeeperShapes.control,
            border = BorderStroke(1.dp, colors.input),
            contentPadding = padding,
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = colors.card, contentColor = colors.foreground,
                disabledContainerColor = colors.card, disabledContentColor = colors.foreground.copy(alpha = 0.5f),
            ),
        ) { Text(text, style = MaterialTheme.typography.labelLarge) }
    } else {
        Button(
            onClick = onClick, modifier = touchTarget, enabled = enabled,
            shape = BookKeeperShapes.control, contentPadding = padding,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary, contentColor = colors.primaryForeground,
                disabledContainerColor = colors.primary.copy(alpha = 0.5f),
                disabledContentColor = colors.primaryForeground.copy(alpha = 0.5f),
            ),
            elevation = null,
        ) { Text(text, style = MaterialTheme.typography.labelLarge) }
    }
}

/** The label stays outside the field, matching the website while retaining native text semantics. */
@Composable
fun BookKeeperTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    placeholder: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    minLines: Int = 1,
    maxLines: Int = Int.MAX_VALUE,
    errorMessage: String? = null,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
) {
    val colors = LocalBookKeeperColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val isDark = LocalThemePreference.current.isDark
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.alpha(if (enabled) 1f else 0.5f).semantics {
            contentDescription = label
            if (errorMessage != null) error(errorMessage)
        },
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        textStyle = textStyle.copy(color = colors.foreground),
        cursorBrush = SolidColor(colors.foreground),
        interactionSource = interaction,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        decorationBox = { input ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(label, color = colors.mutedForeground, style = MaterialTheme.typography.labelMedium)
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = BookKeeperSpacing.minimumTouchTarget)
                        .border(1.dp, if (errorMessage != null) colors.destructive else if (focused) colors.ring else colors.input, BookKeeperShapes.control)
                        .background(if (isDark) Color.White.copy(alpha = 0.02f) else Color.Transparent, BookKeeperShapes.control)
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty() && placeholder != null) {
                        Text(placeholder, color = colors.subtleForeground, style = MaterialTheme.typography.bodyMedium)
                    }
                    input()
                }
            }
        },
    )
}

@Composable
fun BookKeeperBadge(text: String, modifier: Modifier = Modifier) {
    val colors = LocalBookKeeperColors.current
    Text(
        text = text,
        color = colors.mutedForeground,
        style = MaterialTheme.typography.labelSmall,
        modifier = modifier.border(1.dp, colors.input, BookKeeperShapes.pill).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
fun CategoryDot(color: String?, modifier: Modifier = Modifier) {
    val parsed = remember(color) {
        runCatching { Color(android.graphics.Color.parseColor(color ?: "#6b7280")) }.getOrDefault(Color(0xFF6B7280))
    }
    val edge = if (LocalThemePreference.current.isDark) Color.White.copy(alpha = 0.1f) else Color.Black.copy(alpha = 0.1f)
    Box(modifier.size(8.dp).clip(CircleShape).background(parsed).border(1.dp, edge, CircleShape))
}

/** Code-native counterpart of the existing web LogoMark. */
@Composable
fun BookKeeperLogo(modifier: Modifier = Modifier) {
    val colors = LocalBookKeeperColors.current
    Canvas(modifier.size(24.dp)) {
        val scale = size.minDimension / 24f
        drawRoundRect(color = colors.primary, cornerRadius = CornerRadius(6f * scale))
        val glyph = 14f / 16f * scale
        fun point(x: Float, y: Float) = Offset(5f * scale + x * glyph, 5f * scale + y * glyph)
        for (line in listOf(Triple(4.5f, 3f, 13f), Triple(8f, 3f, 13f), Triple(11.5f, 3f, 9f))) {
            drawLine(
                color = colors.primaryForeground,
                start = point(line.second, line.first), end = point(line.third, line.first),
                strokeWidth = 1.75f * glyph, cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
fun BookKeeperEmptyState(title: String, description: String, modifier: Modifier = Modifier) {
    val colors = LocalBookKeeperColors.current
    Column(
        modifier = modifier.fillMaxWidth().drawBehind {
            drawRoundRect(
                color = colors.input, cornerRadius = CornerRadius(8.dp.toPx()),
                style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))),
            )
        }.padding(horizontal = 16.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = colors.foreground, textAlign = TextAlign.Center)
        Text(description, style = MaterialTheme.typography.bodyMedium, color = colors.mutedForeground, textAlign = TextAlign.Center)
    }
}

@Composable
fun BookKeeperLoadingState(message: String, modifier: Modifier = Modifier) {
    val colors = LocalBookKeeperColors.current
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 16.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = colors.mutedForeground, strokeWidth = 2.dp)
        Text(message, modifier = Modifier.weight(1f), color = colors.mutedForeground, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun BookKeeperErrorState(
    message: String,
    retryLabel: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalBookKeeperColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.destructive.copy(alpha = 0.07f),
        contentColor = colors.destructive,
        shape = BookKeeperShapes.medium,
        border = BorderStroke(1.dp, colors.destructive.copy(alpha = 0.25f)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            BookKeeperButton(text = retryLabel, onClick = onRetry, enabled = enabled, outlined = true)
        }
    }
}
