package com.simplemodding.adbtool

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Tokens from the Simple Modding ADB Tool design system (same values as the Windows app).
val Ink = Color(0xFF111214)
val Surface100 = Color(0xFF1F2123)
val Surface200 = Color(0xFF2C2F32)
val Surface300 = Color(0xFF3A3D41)
val Surface400 = Color(0xFF54585D)
val TextPrimary = Color(0xFFD0D2D5)
val TextMuted = Color(0xFFB4B7BC)
val Accent = Color(0xFF3DDC84)
val AccentPress = Color(0xFF2EB86B)
val Info = Color(0xFF5AA9F0)
val Warn = Color(0xFFFFC83D)
val Danger = Color(0xFFFF7A5C)

private val Scheme = darkColorScheme(
    primary = Accent,
    onPrimary = Ink,
    background = Ink,
    onBackground = TextPrimary,
    surface = Surface100,
    onSurface = TextPrimary,
    surfaceVariant = Surface200,
    onSurfaceVariant = TextMuted,
    outline = Surface400,
    error = Danger,
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}

val Mono = FontFamily.Monospace

val ButtonShape = RoundedCornerShape(8.dp)

@Composable
fun fieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedBorderColor = Accent,
    unfocusedBorderColor = Surface400,
    cursorColor = Accent,
    focusedContainerColor = Surface100,
    unfocusedContainerColor = Surface100,
    focusedLabelColor = Accent,
    unfocusedLabelColor = TextMuted,
)

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(48.dp),
        shape = ButtonShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Accent,
            contentColor = Ink,
            disabledContainerColor = Surface300,
            disabledContentColor = Surface400,
        ),
    ) {
        Text(text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(44.dp),
        shape = ButtonShape,
        border = BorderStroke(1.dp, if (danger) Danger else Surface400),
        contentPadding = PaddingValues(horizontal = 14.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = if (danger) Danger else TextPrimary,
            disabledContentColor = Surface400,
        ),
    ) {
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

/** The rectangular status label: square dot, rounded corners (not a pill). */
@Composable
fun StatusLabel(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).background(color, RoundedCornerShape(1.dp)))
        Text(
            text,
            modifier = Modifier.padding(start = 6.dp),
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
        )
    }
}

/** The logo's four slanted stripes, drawn as hard-stop bands. */
fun Modifier.stripes(): Modifier = drawBehind {
    val stops = arrayOf(
        0f to Surface100, 0.25f to Surface100,
        0.25f to Surface200, 0.5f to Surface200,
        0.5f to Surface300, 0.75f to Surface300,
        0.75f to Surface400, 1f to Surface400,
    )
    drawRect(Brush.linearGradient(*stops, start = Offset.Zero, end = Offset(size.width, size.width * 0.208f)))
}

fun kindColor(kind: Kind): Color = when (kind) {
    Kind.Info -> TextMuted
    Kind.Ok -> Accent
    Kind.Warn -> Warn
    Kind.Error -> Danger
}

@Composable
fun LogBox(lines: List<LogLine>, modifier: Modifier = Modifier) {
    if (lines.isEmpty()) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Ink, RoundedCornerShape(8.dp))
            .border(1.dp, Surface300, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        lines.takeLast(12).forEach {
            Text(it.text, color = kindColor(it.kind), fontFamily = Mono, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Text(
        text,
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(if (selected) Accent else Surface200, shape)
            .border(1.dp, if (selected) Accent else Surface400, shape)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        color = if (selected) Ink else TextPrimary,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
    )
}
