package com.nightaura.nighttuner

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/* ───────────────────────────── Luxury palettes ───────────────────────────── */

internal class Palette(
    val name: String,
    val light: Boolean,
    val bgTop: Color,
    val bgBottom: Color,
    val panel: Color,
    val ink: Color,
    val muted: Color,
    val goldLight: Color,
    val goldDark: Color,
    val good: Color,
    val onGold: Color
) {
    val accent: Color get() = if (light) goldDark else goldLight
    val hairline: Color get() = accent.copy(alpha = 0.30f)
    val goldBrush: Brush get() = Brush.horizontalGradient(listOf(goldLight, goldDark))
}

internal val palettes = listOf(
    // Black & 24k gold
    Palette(
        name = "Noir & Gold", light = false,
        bgTop = Color(0xFF151518), bgBottom = Color(0xFF050506), panel = Color(0xFF18181C),
        ink = Color(0xFFF6EFDD), muted = Color(0xFF9C9585),
        goldLight = Color(0xFFF2D98B), goldDark = Color(0xFFB8892B),
        good = Color(0xFF7ED3A0), onGold = Color(0xFF1A1405)
    ),
    // Deep navy & platinum
    Palette(
        name = "Midnight Sapphire", light = false,
        bgTop = Color(0xFF12203D), bgBottom = Color(0xFF060C1B), panel = Color(0xFF14233F),
        ink = Color(0xFFEAF0FA), muted = Color(0xFF8E9BB5),
        goldLight = Color(0xFFEFF3FB), goldDark = Color(0xFF9FB1D1),
        good = Color(0xFF7FD6C2), onGold = Color(0xFF0B1426)
    ),
    // Light champagne & antique gold
    Palette(
        name = "Champagne Ivory", light = true,
        bgTop = Color(0xFFFCF8EE), bgBottom = Color(0xFFEFE4CF), panel = Color(0xFFFFFDF8),
        ink = Color(0xFF2E2418), muted = Color(0xFF8A7B66),
        goldLight = Color(0xFFD9B66A), goldDark = Color(0xFF9C7425),
        good = Color(0xFF5E8B62), onGold = Color(0xFFFFFFFF)
    )
)

internal val RecordRed = Color(0xFFD64545)

/* ───────────────────────────── Reusable pieces ───────────────────────────── */

@Composable
internal fun Panel(p: Palette, title: String, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Column(
        Modifier.fillMaxSize().clip(shape).background(p.panel).border(1.dp, p.hairline, shape)
            .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(18.dp).height(1.dp).background(p.accent))
            Spacer(Modifier.width(8.dp))
            Text(title, color = p.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f).height(1.dp).background(p.hairline))
        }
        Spacer(Modifier.height(14.dp))
        content()
    }
}

@Composable
internal fun GoldButton(p: Palette, text: String, filled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier.fillMaxWidth().clip(shape)
            .then(if (filled) Modifier.background(p.goldBrush) else Modifier.border(1.dp, p.accent, shape))
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text, color = if (filled) p.onGold else p.accent,
            fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp
        )
    }
}

@Composable
internal fun PillButton(
    p: Palette,
    text: String,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier.clip(shape)
            .then(if (filled) Modifier.background(p.goldBrush) else Modifier.border(1.dp, p.hairline, shape))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text, color = if (filled) p.onGold else p.accent,
            fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, maxLines = 1
        )
    }
}

@Composable
internal fun TextAction(p: Palette, text: String, color: Color = p.accent, onClick: () -> Unit) {
    Text(
        text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp)
    )
}

@Composable
internal fun ChoiceChip(p: Palette, label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.clip(shape)
            .then(if (selected) Modifier.background(p.goldBrush) else Modifier.border(1.dp, p.hairline, shape))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label, color = if (selected) p.onGold else p.ink,
            fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
        )
    }
}

@Composable
internal fun RoundStepButton(p: Palette, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).border(1.dp, p.hairline, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = p.accent, fontSize = 24.sp)
    }
}

internal enum class Glyph { PLAY, PAUSE, STOP, RECORD }

@Composable
internal fun GlyphIcon(glyph: Glyph, color: Color, iconSize: Dp = 18.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = this.size.width
        val h = this.size.height
        when (glyph) {
            Glyph.PLAY -> {
                val path = Path().apply {
                    moveTo(w * 0.22f, h * 0.10f)
                    lineTo(w * 0.92f, h * 0.50f)
                    lineTo(w * 0.22f, h * 0.90f)
                    close()
                }
                drawPath(path = path, color = color)
            }
            Glyph.PAUSE -> {
                drawRoundRect(
                    color = color, topLeft = Offset(w * 0.15f, h * 0.10f),
                    size = Size(w * 0.26f, h * 0.80f), cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
                )
                drawRoundRect(
                    color = color, topLeft = Offset(w * 0.59f, h * 0.10f),
                    size = Size(w * 0.26f, h * 0.80f), cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
                )
            }
            Glyph.STOP -> {
                drawRoundRect(
                    color = color, topLeft = Offset(w * 0.15f, h * 0.15f),
                    size = Size(w * 0.70f, h * 0.70f), cornerRadius = CornerRadius(w * 0.12f, w * 0.12f)
                )
            }
            Glyph.RECORD -> {
                drawCircle(color = color, radius = w * 0.40f, center = Offset(w / 2f, h / 2f))
            }
        }
    }
}

@Composable
internal fun Thumb(
    p: Palette,
    path: String?,
    modifier: Modifier = Modifier,
    maxSide: Int = 300,
    glyph: String = "♪"
) {
    val shape = RoundedCornerShape(14.dp)
    val bmp = rememberBitmap(path, maxSide)
    Box(
        modifier.clip(shape).border(1.dp, p.hairline, shape)
            .background(Brush.linearGradient(listOf(p.goldLight.copy(alpha = 0.18f), p.goldDark.copy(alpha = 0.08f)))),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(glyph, color = p.accent, fontSize = 22.sp)
        }
    }
}

@Composable
internal fun LuxuryDialog(
    p: Palette,
    title: String,
    onDismiss: () -> Unit,
    dismissible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = dismissible, dismissOnClickOutside = dismissible)
    ) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(p.panel).border(1.dp, p.hairline, shape)
                .verticalScroll(rememberScrollState()).padding(20.dp)
        ) {
            Text(title, color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
internal fun LuxuryTextField(p: Palette, value: String, onValueChange: (String) -> Unit, hint: String) {
    val shape = RoundedCornerShape(14.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = p.ink, fontSize = 15.sp, fontFamily = FontFamily.Serif),
        cursorBrush = SolidColor(p.accent),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().clip(shape).border(1.dp, p.hairline, shape)
                    .background(p.bgBottom.copy(alpha = 0.35f))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                if (value.isEmpty()) Text(hint, color = p.muted, fontSize = 15.sp)
                inner()
            }
        }
    )
}

@Composable
internal fun ConfirmDialog(
    p: Palette,
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    LuxuryDialog(p, title, onDismiss) {
        Text(message, color = p.ink, fontSize = 14.sp)
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(p, "CANCEL", Modifier.weight(1f), onClick = onDismiss)
            PillButton(p, confirmLabel, Modifier.weight(1f), filled = true, onClick = onConfirm)
        }
    }
}

@Composable
internal fun NameDialog(
    p: Palette,
    title: String,
    initial: String,
    hint: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(initial) }
    LuxuryDialog(p, title, onDismiss) {
        LuxuryTextField(p, text, { text = it }, hint)
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(p, "CANCEL", Modifier.weight(1f), onClick = onDismiss)
            PillButton(p, "SAVE", Modifier.weight(1f), filled = true) {
                if (text.isNotBlank()) onConfirm(text.trim())
            }
        }
    }
}

internal fun formatDuration(ms: Long): String {
    val total = (ms / 1000).toInt()
    val m = total / 60
    val s = total % 60
    return String.format(java.util.Locale.US, "%02d:%02d", m, s)
}

@Composable
internal fun EllipsisText(text: String, color: Color, fontSize: Float, weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier) {
    Text(text, color = color, fontSize = fontSize.sp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}
