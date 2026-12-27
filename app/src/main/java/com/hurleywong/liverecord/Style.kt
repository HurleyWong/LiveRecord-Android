package com.hurleywong.liverecord

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

// OpenUI-inspired neutral ink & canvas palettes (light / dark), with crisp hairline borders.
val Day = lightColorScheme(
    primary = Color(0xFF0D0D0D), onPrimary = Color(0xFFFCFCFC),
    primaryContainer = Color(0xFFEDEDEF), onPrimaryContainer = Color(0xFF0D0D0D),
    secondary = Color(0xFF0285FF), onSecondary = Color.White,
    secondaryContainer = Color(0xFFF0F0F2), onSecondaryContainer = Color(0xFF0D0D0D),
    background = Color(0xFFF6F6F7), onBackground = Color(0xFF0D0D0D),
    surface = Color(0xFFFFFFFF), surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF), surfaceContainerHighest = Color(0xFFF3F3F5),
    onSurface = Color(0xFF0D0D0D), surfaceVariant = Color(0xFFF3F3F5),
    onSurfaceVariant = Color(0xFF66666B), outline = Color(0xFFA3A3AA),
    outlineVariant = Color(0xFFE6E6EA), error = Color(0xFFC82C37), onError = Color.White
)

val Night = darkColorScheme(
    primary = Color(0xFFFAFAFA), onPrimary = Color(0xFF121214),
    primaryContainer = Color(0xFF2B2B30), onPrimaryContainer = Color(0xFFFAFAFA),
    secondary = Color(0xFF4DA6FF), onSecondary = Color(0xFF0B1929),
    secondaryContainer = Color(0xFF27272B), onSecondaryContainer = Color(0xFFFAFAFA),
    background = Color(0xFF101012), onBackground = Color(0xFFFAFAFA),
    surface = Color(0xFF171719), surfaceContainer = Color(0xFF1B1B1E),
    surfaceContainerHigh = Color(0xFF1F1F23), surfaceContainerHighest = Color(0xFF26262B),
    onSurface = Color(0xFFFAFAFA), surfaceVariant = Color(0xFF232327),
    onSurfaceVariant = Color(0xFFA0A0A8), outline = Color(0xFF5A5A63),
    outlineVariant = Color(0xFF2C2C32), error = Color(0xFFF1838C), onError = Color(0xFF24090C)
)

val colors @Composable get() = MaterialTheme.colorScheme
val night @Composable get() = colors.surface.luminance() < .4f

// OpenUI semantic accents & chart tokens.
val accentBlue @Composable get() = if (night) Color(0xFF4DA6FF) else Color(0xFF0285FF)
val statusGreen @Composable get() = if (night) Color(0xFF7FE0B1) else Color(0xFF16794F)
val statusPurple @Composable get() = if (night) Color(0xFFC4B5FD) else Color(0xFF6D28D9)

val bubble = RoundedCornerShape(16.dp)
val dialogShape = RoundedCornerShape(20.dp)
val inputShape = RoundedCornerShape(12.dp)
val pillShape = CircleShape
val ColorStar = Color(0xFFF4A340)
val tones = listOf(0xFF0285FF, 0xFF8B5CF6, 0xFF00A67D, 0xFFF4A340, 0xFFE46D91, 0xFF4B9CA6, 0xFF52525B).map { Color(it) }
val tnumStyle = TextStyle(fontFeatureSettings = "tnum")

@Composable fun openUIFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedBorderColor = colors.outlineVariant,
    focusedBorderColor = colors.primary,
    unfocusedContainerColor = colors.surfaceVariant.copy(.65f),
    focusedContainerColor = colors.surface
)

@Composable fun Tool(icon: ImageVector, label: String, tint: Color = colors.onSurface, action: () -> Unit) {
    IconButton(onClick = action) { Icon(icon, label, Modifier.size(22.dp), tint = tint) }
}

@Composable fun SectionBar(
    title: String,
    icon: ImageVector,
    rotation: Float = 0f,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        Modifier.fillMaxWidth().background(colors.surface).heightIn(min = 58.dp)
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(34.dp)
                .background(colors.surfaceVariant, RoundedCornerShape(10.dp))
                .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, Modifier.size(18.dp).rotate(rotation), tint = colors.onSurface)
        }
        Text(
            title,
            Modifier.weight(1f).padding(start = 11.dp),
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.45).sp,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        actions()
    }
}

@Composable fun Bar(title: String, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(colors.surface).heightIn(min = 56.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (back != null) Tool(Icons.AutoMirrored.Rounded.ArrowBack, "返回", action = back)
        Text(
            title,
            Modifier.weight(1f).padding(start = if (back != null) 4.dp else 12.dp),
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.3).sp,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        actions()
    }
}

@Composable fun Title(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
        color = colors.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable fun Muted(text: String, modifier: Modifier = Modifier, lines: Int = 1) {
    Text(
        text,
        modifier,
        color = colors.onSurfaceVariant,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        style = tnumStyle,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable fun Badge(
    text: String,
    fg: Color = colors.onSurfaceVariant,
    bg: Color = colors.surfaceVariant,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = pillShape,
        color = bg,
        border = BorderStroke(0.6.dp, fg.copy(alpha = 0.16f))
    ) {
        Text(
            text,
            Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp),
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.Medium,
            color = fg,
            style = tnumStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable fun Confirm(title: String, message: String, confirm: String, cancel: () -> Unit, accept: () -> Unit) {
    val destructive = confirm != "选择文件"
    AlertDialog(
        onDismissRequest = cancel,
        shape = dialogShape,
        tonalElevation = 0.dp,
        containerColor = colors.surfaceContainerHigh,
        title = { Title(title) },
        text = { Text(message, fontSize = 14.sp, lineHeight = 21.sp, color = colors.onSurfaceVariant) },
        confirmButton = {
            Button(
                onClick = accept,
                shape = pillShape,
                colors = if (destructive) ButtonDefaults.buttonColors(
                    containerColor = colors.error,
                    contentColor = colors.onError
                ) else ButtonDefaults.buttonColors()
            ) { Text(confirm, fontWeight = FontWeight.Medium) }
        },
        dismissButton = {
            OutlinedButton(
                onClick = cancel,
                shape = pillShape,
                border = BorderStroke(1.dp, colors.outlineVariant)
            ) { Text("取消", color = colors.onSurface) }
        }
    )
}

@Composable fun Block(label: String = "", content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (label.isNotBlank()) {
            Text(
                label,
                Modifier.padding(start = 6.dp, bottom = 6.dp, top = 2.dp),
                color = colors.onSurfaceVariant,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.15.sp
            )
        }
        Surface(
            shape = bubble,
            modifier = Modifier.fillMaxWidth(),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outlineVariant)
        ) {
            Column(Modifier.padding(vertical = 3.dp), content = content)
        }
    }
}

@Composable fun Line(indent: Int = 16) {
    HorizontalDivider(Modifier.padding(start = indent.dp), thickness = 0.8.dp, color = colors.outlineVariant)
}

@Composable fun Glyph(icon: ImageVector, tone: Color, size: Dp = 32.dp) {
    val fg = if (night) lerp(tone, Color.White, .28f) else lerp(tone, Color.Black, .10f)
    val bg = tone.copy(alpha = if (night) .16f else .10f)
    val ring = tone.copy(alpha = if (night) .24f else .15f)
    val corner = RoundedCornerShape(if (size >= 40.dp) 13.dp else 9.dp)
    Box(
        Modifier.size(size).background(bg, corner).border(0.8.dp, ring, corner),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, Modifier.fillMaxSize(.58f), tint = fg)
    }
}

@Composable fun Cell(
    label: String,
    icon: ImageVector? = null,
    value: String = "",
    tone: Color? = null,
    action: (() -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (action == null) Modifier else Modifier.clickable(onClick = action))
            .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (icon != null) {
            if (tone != null) Glyph(icon, tone)
            else Icon(icon, null, Modifier.size(21.dp), tint = colors.onSurfaceVariant)
        }
        if (value.isBlank()) {
            Text(
                label,
                Modifier.weight(1f),
                fontSize = 15.sp,
                fontWeight = if (action != null && tone == null) FontWeight.Medium else FontWeight.Normal,
                color = colors.onSurface
            )
        } else {
            Text(label, fontSize = 15.sp, color = colors.onSurface)
            Spacer(Modifier.weight(1f))
            Text(
                value,
                color = if (action != null) accentBlue else colors.onSurfaceVariant,
                fontSize = 14.5.sp,
                fontWeight = if (action != null) FontWeight.Medium else FontWeight.Normal,
                style = tnumStyle
            )
        }
        if (action != null) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = colors.outline)
    }
}

@Composable fun Cover(
    vm: Journal,
    e: Entry,
    modifier: Modifier,
    edit: Boolean = false,
    shape: Shape = RoundedCornerShape(10.dp),
    large: Boolean = false,
    fit: Boolean = false
) {
    val photo = if (edit) vm.newImage else null
    val removed = edit && vm.removePhoto
    val initial = remember(e.id, e.album, e.hasImage, edit, photo, removed, large) {
        if (!removed && photo == null && e.hasImage) vm.cachedCover(e, large) else null
    }
    val bmp by produceState(initial, e.id, e.album, e.hasImage, vm.revision, photo, removed, large) {
        if (removed || (photo == null && !e.hasImage)) {
            value = null
            return@produceState
        }
        if (photo != null) {
            value = withContext(Dispatchers.IO) {
                runCatching { decode(photo, if (large) 1600 else 512)?.asImageBitmap() }.getOrNull()
            }
            return@produceState
        }
        val cached = vm.cachedCover(e, large)
        if (cached != null) {
            value = cached
            return@produceState
        }
        value = withContext(Dispatchers.IO) { vm.loadCover(e, large) }
    }
    val tone = tones[(e.title.hashCode().and(Int.MAX_VALUE)) % tones.size]
    val brush = Brush.linearGradient(listOf(lerp(tone, Color.White, .20f), tone, lerp(tone, Color.Black, .14f)))
    Box(
        modifier.clip(shape).then(if (fit) Modifier else Modifier.background(brush)),
        contentAlignment = Alignment.Center
    ) {
        val art = bmp
        if (art != null) Image(
            art,
            e.title,
            Modifier.fillMaxSize(),
            contentScale = if (fit) ContentScale.Fit else ContentScale.Crop
        ) else if (edit) {
            Icon(Icons.Rounded.AddAPhoto, "选择图片", Modifier.fillMaxSize(.40f), tint = Color.White)
        } else {
            val icon = when {
                e.album -> Icons.Rounded.Album
                e.category == "话剧" || e.category == "音乐剧" -> Icons.Rounded.TheaterComedy
                e.category == "音乐节" -> Icons.Rounded.GraphicEq
                e.category == "音乐会" -> Icons.Rounded.Piano
                e.category == "展览" -> Icons.Rounded.Palette
                e.category == "Livehouse" -> Icons.Rounded.Headphones
                e.category == "脱口秀" -> Icons.Rounded.Mic
                else -> Icons.Rounded.MusicNote
            }
            Icon(icon, null, Modifier.fillMaxSize(.48f), tint = Color.White.copy(.94f))
        }
    }
}

// Original ticket and vinyl illustrations, drawn at the current screen density.
@Composable fun Emblem(album: Boolean, size: Dp) {
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 120f
        scale(u, u, Offset.Zero) {
            if (album) {
                drawCircle(Color(0xFF18181B), 48f, Offset(60f, 60f))
                for (i in 0..6) drawCircle(Color(0xFF3F3F46), 26f + i * 3f, Offset(60f, 60f), style = Stroke(1.1f))
                drawCircle(Color(0xFF37C4FF), 22f, Offset(60f, 60f))
                drawCircle(Color.White, 6f, Offset(60f, 60f))
                drawArc(Color.White.copy(.35f), 200f, 45f, false, Offset(21f, 21f), Size(78f, 78f), style = Stroke(8f))
            } else {
                rotate(12f, Offset(60f, 60f)) {
                    drawRoundRect(Color(0xFF9CE4FF), Offset(13f, 24f), Size(96f, 62f), CornerRadius(12f))
                }
                rotate(-15f, Offset(60f, 60f)) {
                    val ticket = Path().apply {
                        moveTo(22f, 32f); lineTo(98f, 32f); quadraticTo(110f, 32f, 110f, 44f); lineTo(110f, 55f)
                        cubicTo(99f, 56f, 99f, 70f, 110f, 71f); lineTo(110f, 82f); quadraticTo(110f, 94f, 98f, 94f)
                        lineTo(22f, 94f); quadraticTo(10f, 94f, 10f, 82f); lineTo(10f, 71f)
                        cubicTo(21f, 70f, 21f, 56f, 10f, 55f); lineTo(10f, 44f); quadraticTo(10f, 32f, 22f, 32f)
                    }
                    drawPath(
                        ticket,
                        Brush.linearGradient(
                            listOf(Color(0xFF37C4FF), Color(0xFF0873D5)),
                            Offset(27f, 32f),
                            Offset(69f, 100f)
                        )
                    )
                    repeat(7) { i -> drawCircle(Color.White.copy(.75f), 1.8f, Offset(80f, 39f + i * 8f)) }
                    listOf(10f, 24f, 37f, 19f, 27f, 9f).forEachIndexed { i, h ->
                        drawLine(Color.White, Offset(29f + 7 * i, 63 - h / 2), Offset(29f + 7 * i, 63 + h / 2), 4f, StrokeCap.Round)
                    }
                }
            }
        }
    }
}

@Composable fun MusicPaper(modifier: Modifier = Modifier) {
    val ink = colors.onSurface.copy(alpha = if (night) .048f else .042f)
    val bg = colors.background
    Spacer(
        modifier.clipToBounds().drawWithCache {
            val step = 70.dp.toPx()
            val p = 1.25.dp.toPx()
            val strokePath = Path()
            val dotPath = Path()
            val strokeStyle = Stroke(p, cap = StrokeCap.Round)
            fun addRotLine(cx: Float, cy: Float, cosA: Float, sinA: Float, x1: Float, y1: Float, x2: Float, y2: Float) {
                strokePath.moveTo(cx + x1 * cosA - y1 * sinA, cy + x1 * sinA + y1 * cosA)
                strokePath.lineTo(cx + x2 * cosA - y2 * sinA, cy + x2 * sinA + y2 * cosA)
            }
            val rows = (size.height / step).toInt() + 1
            val cols = (size.width / step).toInt() + 1
            for (y in 0..rows) for (x in 0..cols) {
                val cx = x * step + (y % 2) * step / 2f
                val cy = y * step
                val r = step * .125f
                val deg = if ((x + y) % 2 == 0) 18.0 else -22.0
                val rad = Math.toRadians(deg)
                val cosA = kotlin.math.cos(rad).toFloat()
                val sinA = kotlin.math.sin(rad).toFloat()
                when ((x + 3 * y) % 4) {
                    0 -> {
                        strokePath.addOval(Rect(cx - r, cy - r, cx + r, cy + r))
                        val r2 = r * .32f
                        strokePath.addOval(Rect(cx - r2, cy - r2, cx + r2, cy + r2))
                    }
                    1 -> {
                        val nx = -r * .5f
                        val ny = r * .65f
                        val rnx = cx + nx * cosA - ny * sinA
                        val rny = cy + nx * sinA + ny * cosA
                        val nr = r * .45f
                        strokePath.addOval(Rect(rnx - nr, rny - nr, rnx + nr, rny + nr))
                        addRotLine(cx, cy, cosA, sinA, 0f, r * .69f, 0f, -r)
                        addRotLine(cx, cy, cosA, sinA, 0f, -r, r * .8f, -r * .7f)
                    }
                    2 -> for (i in -2..2) {
                        val h = r * (1f - kotlin.math.abs(i) * .35f)
                        val bx = i * r * .5f
                        addRotLine(cx, cy, cosA, sinA, bx, h, bx, -h)
                    }
                    else -> {
                        val hw = r
                        val hh = r * .7f
                        addRotLine(cx, cy, cosA, sinA, -hw, -hh, hw, -hh)
                        addRotLine(cx, cy, cosA, sinA, hw, -hh, hw, hh)
                        addRotLine(cx, cy, cosA, sinA, hw, hh, -hw, hh)
                        addRotLine(cx, cy, cosA, sinA, -hw, hh, -hw, -hh)
                        addRotLine(cx, cy, cosA, sinA, r * .32f, -r * .65f, r * .32f, r * .65f)
                    }
                }
                val dx = cx + step * .39f
                val dy = cy + step * .23f
                val dr = p * .85f
                dotPath.addOval(Rect(dx - dr, dy - dr, dx + dr, dy + dr))
            }
            onDrawBehind {
                drawRect(bg)
                drawPath(strokePath, ink, style = strokeStyle)
                drawPath(dotPath, ink)
            }
        }
    )
}
