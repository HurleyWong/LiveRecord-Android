package com.hurleywong.liverecord

import android.content.*
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withRotation
import androidx.core.graphics.withTranslation
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.*

fun decode(bytes: ByteArray, limit: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    opts.inJustDecodeBounds = false
    opts.inSampleSize = 1
    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > limit)
        opts.inSampleSize *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

fun readPicture(ctx: Context, uri: Uri): ByteArray {
    val bitmap = readBitmap(ctx, uri, 1600)
    return ByteArrayOutputStream().use {
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it))
        it.toByteArray()
    }
}

internal fun readBitmap(ctx: Context, uri: Uri, limit: Int): Bitmap {
    return if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { decoder, info, _ ->
            val scale = maxOf(info.size.width, info.size.height) / limit.toFloat()
            if (scale > 1) decoder.setTargetSize((info.size.width / scale).toInt(), (info.size.height / scale).toInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        val bytes = checkNotNull(ctx.contentResolver.openInputStream(uri)).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                require(out.size() + n <= 24 * 1024 * 1024)
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
        checkNotNull(decode(bytes, limit))
    }
}

internal data class CardPalette(
    val bgTop: Int,
    val bgBottom: Int,
    val bgGlow: Int,
    val leafColor: Int,
    val cardTop: Int,
    val cardMid: Int,
    val cardBottom: Int,
    val stackTop: Int,
    val stackBottom: Int,
    val accent: Int
)

internal object CardDesign {
    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    internal fun rgbToHsv(argbColor: Int): FloatArray {
        val r = ((argbColor ushr 16) and 0xFF) / 255f
        val g = ((argbColor ushr 8) and 0xFF) / 255f
        val b = (argbColor and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val h = when {
            delta < 1e-5f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        val s = if (max < 1e-5f) 0f else delta / max
        return floatArrayOf(h, s, max)
    }

    internal fun hsvToArgb(h: Float, s: Float, v: Float, alpha: Int = 255): Int {
        val hue = ((h % 360f) + 360f) % 360f
        val sat = s.coerceIn(0f, 1f)
        val valC = v.coerceIn(0f, 1f)
        val c = valC * sat
        val x = c * (1f - abs((hue / 60f) % 2f - 1f))
        val m = valC - c
        val (r1, g1, b1) = when {
            hue < 60f -> Triple(c, x, 0f)
            hue < 120f -> Triple(x, c, 0f)
            hue < 180f -> Triple(0f, c, x)
            hue < 240f -> Triple(0f, x, c)
            hue < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return argb(
            alpha,
            ((r1 + m) * 255f).roundToInt().coerceIn(0, 255),
            ((g1 + m) * 255f).roundToInt().coerceIn(0, 255),
            ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        )
    }

    internal fun blend(c1: Int, c2: Int, ratio: Float, alpha: Int = 255): Int {
        val t = ratio.coerceIn(0f, 1f)
        val r = (((c1 ushr 16) and 0xFF) * (1f - t) + ((c2 ushr 16) and 0xFF) * t).roundToInt()
        val g = (((c1 ushr 8) and 0xFF) * (1f - t) + ((c2 ushr 8) and 0xFF) * t).roundToInt()
        val b = ((c1 and 0xFF) * (1f - t) + (c2 and 0xFF) * t).roundToInt()
        return argb(alpha, r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
    }

    internal fun blendHue(fromHue: Float, toHue: Float, ratio: Float): Float {
        val a = ((fromHue % 360f) + 360f) % 360f
        val b = ((toHue % 360f) + 360f) % 360f
        var diff = b - a
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        return ((a + diff * ratio.coerceIn(0f, 1f)) % 360f + 360f) % 360f
    }

    /** Extract a harmonious Damai-style dark backdrop + luminous pastel silk ticket palette from artwork samples. */
    fun extractPalette(samples: IntArray, album: Boolean): CardPalette {
        val bins = FloatArray(24)
        val satSum = FloatArray(24)
        val weightSum = FloatArray(24)
        for (px in samples) {
            if (((px ushr 24) and 0xFF) < 120) continue
            val hsv = rgbToHsv(px)
            val s = hsv[1]
            val v = hsv[2]
            if (v < 0.14f || (v > 0.94f && s < 0.09f)) continue
            val bucket = ((hsv[0] / 15f).toInt()).coerceIn(0, 23)
            // Favor vivid, luminous accents so coral/gold/cyan poster highlights drive the ticket glow.
            val w = (s * s + 0.08f) * (0.35f + 0.65f * v)
            bins[bucket] += w
            satSum[bucket] += s * w
            weightSum[bucket] += w
        }
        var best = -1
        var bestScore = 0.05f
        for (i in bins.indices) {
            if (bins[i] > bestScore) {
                bestScore = bins[i]
                best = i
            }
        }
        val primaryHue = if (best >= 0) best * 15f + 7.5f else if (album) 232f else 206f
        val avgSat = if (best >= 0 && weightSum[best] > 0f) satSum[best] / weightSum[best] else 0.52f
        // Secondary subtle hue shifts gently toward cool lavender/ice for the silk pearl bottom stub.
        val secondaryHue = (primaryHue + if (primaryHue in 0f..70f || primaryHue > 315f) 285f else 36f) % 360f
        // Circular shortest-arc blend toward deep midnight indigo (238 deg) so warm coral posters get plum-indigo, never olive!
        val bgHue = if (best >= 0) blendHue(primaryHue, 238f, 0.74f) else 234f

        val cardTopSat = (avgSat * 0.72f).coerceIn(0.32f, 0.56f)
        val cardTop = hsvToArgb(primaryHue, cardTopSat, 0.97f)
        val cardMid = hsvToArgb(primaryHue, 0.10f, 0.985f)
        val cardBottom = hsvToArgb(secondaryHue, 0.075f, 0.965f)

        val bgTop = hsvToArgb(bgHue, 0.36f, 0.19f)
        val bgBottom = hsvToArgb(bgHue, 0.42f, 0.095f)
        val bgGlow = hsvToArgb(primaryHue, 0.58f, 0.85f, alpha = 66)
        val leafColor = hsvToArgb(bgHue, 0.30f, 0.29f, alpha = 112)

        val stackTop = blend(cardTop, bgTop, 0.28f, alpha = 185)
        val stackBottom = blend(cardBottom, bgBottom, 0.24f, alpha = 165)
        val accent = hsvToArgb(primaryHue, avgSat.coerceIn(0.55f, 0.82f), 0.82f)

        return CardPalette(
            bgTop = bgTop,
            bgBottom = bgBottom,
            bgGlow = bgGlow,
            leafColor = leafColor,
            cardTop = cardTop,
            cardMid = cardMid,
            cardBottom = cardBottom,
            stackTop = stackTop,
            stackBottom = stackBottom,
            accent = accent
        )
    }

    /** Stable 6-digit souvenir serial derived from record id or content hash (never leaks sensitive data). */
    fun serial(e: Entry): String {
        val raw = if (e.id > 0L) e.id else {
            val seed = "${e.album}|${e.title}|${e.artist}|${e.whenText}".hashCode().toLong() and 0x7FFFFFFFL
            (seed % 999999L).coerceAtLeast(1L)
        }
        return (raw % 1_000_000L).toString().padStart(6, '0')
    }

    fun trackList(tracks: String): List<String> =
        tracks.lines().map(String::trim).filter(String::isNotEmpty)

    fun trackPreview(tracks: String, limit: Int = 3): String {
        val list = trackList(tracks)
        if (list.isEmpty()) return ""
        return list.take(limit).mapIndexed { i, name ->
            "${(i + 1).toString().padStart(2, '0')} $name"
        }.joinToString("  ·  ")
    }
}

// Use Android shaping and line breaking for mixed scripts, punctuation and emoji.
// Preserve the complete title, then grow the ticket and move the stub below it.
internal fun cardTitle(title: String): StaticLayout {
    val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(20, 20, 24)
        typeface = Typeface.DEFAULT_BOLD
    }
    val text = title.replace(Regex("""[\r\n]+"""), " ")
    var size = 54
    while (true) {
        ink.textSize = size.toFloat()
        val block = StaticLayout.Builder.obtain(text, 0, text.length, ink, 768)
            .apply {
                if (Build.VERSION.SDK_INT >= 29) {
                    setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED)
                }
            }
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setIncludePad(true)
            .setLineSpacing(6f, 1f)
            .build()
        if (block.lineCount <= 2 || size <= 38) return block
        size -= 4
    }
}

private fun samplePixels(bmp: Bitmap?): IntArray {
    if (bmp == null || bmp.width <= 0 || bmp.height <= 0) return IntArray(0)
    val sw = 24
    val sh = 24
    val tiny = Bitmap.createScaledBitmap(bmp, sw, sh, true)
    return try {
        IntArray(sw * sh).also { tiny.getPixels(it, 0, sw, 0, 0, sw, sh) }
    } finally {
        if (tiny !== bmp) tiny.recycle()
    }
}

private fun buildSouvenirCardPath(
    left: Float,
    top: Float,
    right: Float,
    tearY: Float,
    bottom: Float,
    topRadius: Float = 38f,
    notchRadius: Float = 22f,
    scallops: Int = 9
): Path {
    val path = Path()
    val w = right - left
    // Top-left to top-right
    path.moveTo(left + topRadius, top)
    path.lineTo(right - topRadius, top)
    path.quadTo(right, top, right, top + topRadius)
    // Right upper edge down to pinched tear notch
    path.lineTo(right, tearY - notchRadius)
    path.arcTo(
        RectF(right - notchRadius, tearY - notchRadius, right + notchRadius, tearY + notchRadius),
        270f,
        -180f,
        false
    )
    // Right stub edge down to bottom-right corner
    val botCorner = 28f
    path.lineTo(right, bottom - botCorner)
    path.quadTo(right, bottom, right - botCorner, bottom)

    // Bottom scalloped edge (semicircular upward cutouts from right to left)
    val edgeMargin = 42f
    val span = (w - edgeMargin * 2f).coerceAtLeast(100f)
    val step = span / scallops
    val scallopR = minOf(15f, step * 0.24f)
    for (i in scallops - 1 downTo 0) {
        val cx = left + edgeMargin + step * (i + 0.5f)
        path.lineTo(cx + scallopR, bottom)
        path.arcTo(
            RectF(cx - scallopR, bottom - scallopR, cx + scallopR, bottom + scallopR),
            0f,
            -180f,
            false
        )
    }
    path.lineTo(left + botCorner, bottom)
    path.quadTo(left, bottom, left, bottom - botCorner)

    // Left stub edge up to pinched tear notch
    path.lineTo(left, tearY + notchRadius)
    path.arcTo(
        RectF(left - notchRadius, tearY - notchRadius, left + notchRadius, tearY + notchRadius),
        90f,
        -180f,
        false
    )
    // Left upper edge back to top-left corner
    path.lineTo(left, top + topRadius)
    path.quadTo(left, top, left + topRadius, top)
    path.close()
    return path
}

private fun drawBackdropLeaves(canvas: Canvas, width: Float, height: Float, color: Int) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }
    fun leaf(cx: Float, cy: Float, len: Float, wid: Float, angle: Float) {
        canvas.withTranslation(cx, cy) {
            canvas.withRotation(angle) {
                val p = Path().apply {
                    moveTo(0f, 0f)
                    cubicTo(-wid, -len * 0.32f, -wid * 0.8f, -len * 0.78f, 0f, -len)
                    cubicTo(wid * 0.8f, -len * 0.78f, wid, -len * 0.32f, 0f, 0f)
                    close()
                }
                drawPath(p, paint)
            }
        }
    }
    // Left corner botanical silhouette
    leaf(46f, height - 10f, 165f, 36f, -14f)
    leaf(140f, height - 48f, 155f, 34f, 22f)
    leaf(18f, height - 185f, 150f, 33f, -26f)
    leaf(132f, height - 235f, 145f, 32f, 26f)
    leaf(84f, height - 365f, 130f, 28f, 6f)

    // Right corner mirrored botanical silhouette
    leaf(width - 46f, height - 10f, 165f, 36f, 14f)
    leaf(width - 140f, height - 48f, 155f, 34f, -22f)
    leaf(width - 18f, height - 185f, 150f, 33f, 26f)
    leaf(width - 132f, height - 235f, 145f, 32f, -26f)
    leaf(width - 84f, height - 365f, 130f, 28f, -6f)
}

private fun drawStubLaurel(canvas: Canvas, cx: Float, cy: Float, mirror: Boolean) {
    val dir = if (mirror) -1f else 1f
    val stemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(125, 175, 158, 210)
        style = Paint.Style.STROKE
        strokeWidth = 2.6f
        strokeCap = Paint.Cap.ROUND
    }
    val stem = Path().apply {
        moveTo(cx + dir * 24f, cy + 44f)
        quadTo(cx - dir * 18f, cy + 12f, cx + dir * 2f, cy - 48f)
    }
    canvas.drawPath(stem, stemPaint)

    val leafPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    fun sprigLeaf(x: Float, y: Float, len: Float, wid: Float, angle: Float, cTop: Int, cBot: Int) {
        canvas.withTranslation(x, y) {
            canvas.withRotation(angle) {
                leafPaint.shader = LinearGradient(0f, -len, 0f, 0f, cTop, cBot, Shader.TileMode.CLAMP)
                val p = Path().apply {
                    moveTo(0f, 0f)
                    cubicTo(-wid, -len * 0.35f, -wid * 0.72f, -len * 0.8f, 0f, -len)
                    cubicTo(wid * 0.72f, -len * 0.8f, wid, -len * 0.35f, 0f, 0f)
                    close()
                }
                drawPath(p, leafPaint)
            }
        }
    }
    // Progressive pastel rainbow laurel pairs (bottom peach-gold -> rose -> lilac -> top aqua-sky)
    val peach = Color.rgb(255, 198, 138)
    val coral = Color.rgb(255, 148, 168)
    val rose = Color.rgb(246, 152, 204)
    val lilac = Color.rgb(186, 152, 248)
    val sky = Color.rgb(122, 198, 255)
    val mint = Color.rgb(128, 228, 212)

    sprigLeaf(cx + dir * 10f, cy + 32f, 26f, 8.5f, dir * -64f, coral, peach)
    sprigLeaf(cx + dir * 14f, cy + 28f, 24f, 7.5f, dir * 18f, peach, coral)
    sprigLeaf(cx - dir * 2f, cy + 12f, 28f, 8.8f, dir * -54f, rose, coral)
    sprigLeaf(cx + dir * 4f, cy + 10f, 25f, 8f, dir * 24f, lilac, rose)
    sprigLeaf(cx - dir * 6f, cy - 10f, 27f, 8.5f, dir * -42f, sky, lilac)
    sprigLeaf(cx + dir * 1f, cy - 12f, 24f, 7.8f, dir * 30f, lilac, sky)
    sprigLeaf(cx - dir * 3f, cy - 30f, 25f, 7.8f, dir * -26f, mint, sky)
    sprigLeaf(cx + dir * 2f, cy - 38f, 23f, 7.2f, dir * 14f, sky, mint)
}

private fun drawHologramStamp(
    canvas: Canvas,
    cx: Float,
    cy: Float,
    radius: Float,
    album: Boolean,
    status: String
) {
    canvas.withTranslation(cx, cy) {
        canvas.withRotation(-14f) {
            val rainbow = intArrayOf(
                Color.argb(122, 134, 224, 255),
                Color.argb(132, 255, 194, 226),
                Color.argb(126, 255, 234, 166),
                Color.argb(122, 164, 255, 214),
                Color.argb(132, 202, 182, 255),
                Color.argb(122, 134, 224, 255)
            )
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = SweepGradient(0f, 0f, rainbow, null)
                style = Paint.Style.FILL
            }
            drawCircle(0f, 0f, radius, fillPaint)

            // Diagonal holographic light sheen stripe
            val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    -radius, -radius, radius, radius,
                    intArrayOf(
                        Color.argb(10, 255, 255, 255),
                        Color.argb(120, 255, 255, 255),
                        Color.argb(10, 255, 255, 255)
                    ),
                    floatArrayOf(0.22f, 0.5f, 0.78f),
                    Shader.TileMode.CLAMP
                )
            }
            drawCircle(0f, 0f, radius, sheen)

            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(130, 82, 108, 148)
                style = Paint.Style.STROKE
                strokeWidth = 2.4f
            }
            drawCircle(0f, 0f, radius - 3f, ringPaint)
            ringPaint.strokeWidth = 1.4f
            ringPaint.color = Color.argb(105, 82, 108, 148)
            drawCircle(0f, 0f, radius - 26f, ringPaint)

            // Curved circular text along top and bottom arcs
            val arcTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(190, 52, 72, 104)
                textSize = 15.5f
                typeface = Typeface.DEFAULT_BOLD
                letterSpacing = 0.14f
                textAlign = Paint.Align.CENTER
            }
            val textR = radius - 16f
            val topArc = Path().apply {
                addArc(RectF(-textR, -textR, textR, textR), 192f, 156f)
            }
            val topLabel = if (album) "VINYL EDITION" else "SOUVENIR TICKET"
            drawTextOnPath(topLabel, topArc, 0f, 4f, arcTextPaint)

            val botArc = Path().apply {
                addArc(RectF(-textR, -textR, textR, textR), 165f, -150f)
            }
            drawTextOnPath("LIVERECORD", botArc, 0f, 5f, arcTextPaint)

            // Center bold stamp typography
            val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(215, 36, 48, 72)
                textSize = 31f
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
            }
            val centerMain = status.ifBlank { if (album) "ALBUM" else "LIVE" }
            drawText(centerMain, 0f, 4f, mainPaint)

            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(180, 62, 78, 108)
                textSize = 18f
                typeface = Typeface.DEFAULT_BOLD
                letterSpacing = 0.16f
                textAlign = Paint.Align.CENTER
            }
            drawText(if (album) "ALBUM" else "LIVE", 0f, 30f, subPaint)
        }
    }
}

private fun drawCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF, paint: Paint) {
    val scale = maxOf(dst.width() / bmp.width, dst.height() / bmp.height)
    val sw = dst.width() / scale
    val sh = dst.height() / scale
    val sx = ((bmp.width - sw) / 2f).roundToInt().coerceAtLeast(0)
    val sy = ((bmp.height - sh) / 2f).roundToInt().coerceAtLeast(0)
    val src = Rect(sx, sy, (sx + sw).roundToInt().coerceAtMost(bmp.width), (sy + sh).roundToInt().coerceAtMost(bmp.height))
    canvas.drawBitmap(bmp, src, dst, paint)
}

private fun drawConcertArtwork(
    canvas: Canvas,
    ctx: Context,
    art: Bitmap?,
    dst: RectF,
    palette: CardPalette,
    paint: Paint
) {
    val clip = Path().apply { addRoundRect(dst, 24f, 24f, Path.Direction.CW) }
    canvas.withClip(clip) {
        if (art != null) {
            if (art.width > art.height * 1.18f) {
                // Wide landscape photo: draw atmospheric tinted wash behind clean fitCenter image
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        dst.left, dst.top, dst.right, dst.bottom,
                        palette.bgTop, palette.bgBottom, Shader.TileMode.CLAMP
                    )
                }
                drawRect(dst, bgPaint)
                val dim = Paint(paint).apply { alpha = 58 }
                drawCenterCrop(this, art, dst, dim)
                val scale = minOf((dst.width() - 48f) / art.width, (dst.height() - 48f) / art.height)
                val w = art.width * scale
                val h = art.height * scale
                val cx = dst.centerX()
                val cy = dst.centerY()
                val imgRect = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                val innerClip = Path().apply { addRoundRect(imgRect, 16f, 16f, Path.Direction.CW) }
                withClip(innerClip) { drawBitmap(art, null, imgRect, paint) }
            } else {
                drawCenterCrop(this, art, dst, paint)
            }
        } else {
            // Bespoke poster-less souvenir art with new LiveRecord icon
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    dst.left, dst.top, dst.right, dst.bottom,
                    intArrayOf(Color.rgb(22, 34, 62), Color.rgb(16, 48, 86), Color.rgb(13, 24, 46)),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            drawRect(dst, bgPaint)
            val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    dst.centerX(), dst.centerY() - 30f, dst.width() * 0.52f,
                    Color.argb(95, 55, 196, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
            }
            drawRect(dst, glow)
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(24, 255, 255, 255)
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }
            for (r in listOf(210f, 290f, 370f)) drawCircle(dst.centerX(), dst.centerY() - 30f, r, ring)

            val fallback = BitmapFactory.decodeResource(ctx.resources, R.drawable.app_icon)
            if (fallback != null) {
                val iconSize = 320f
                val cx = dst.centerX()
                val cy = dst.centerY() - 36f
                drawBitmap(fallback, null, RectF(cx - iconSize / 2f, cy - iconSize / 2f, cx + iconSize / 2f, cy + iconSize / 2f), paint)
            }
            val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(175, 224, 240, 255)
                textSize = 26f
                letterSpacing = 0.24f
                textAlign = Paint.Align.CENTER
            }
            drawText("LIVE SOUVENIR", dst.centerX(), dst.centerY() + 188f, sub)
        }
    }
    // Crisp hairline inner rim
    val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(55, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    canvas.drawRoundRect(dst, 24f, 24f, rim)
}

private fun drawAlbumArtwork(
    canvas: Canvas,
    ctx: Context,
    art: Bitmap?,
    dst: RectF,
    palette: CardPalette,
    paint: Paint
) {
    val clip = Path().apply { addRoundRect(dst, 24f, 24f, Path.Direction.CW) }
    canvas.withClip(clip) {
        // Atmospheric frosted vinyl stage matching the album cover
        val stageBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                dst.left, dst.top, dst.right, dst.bottom,
                intArrayOf(
                    CardDesign.blend(palette.bgTop, palette.cardTop, 0.28f),
                    CardDesign.blend(palette.bgBottom, palette.cardMid, 0.14f)
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        drawRect(dst, stageBg)
        val spot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                dst.centerX() - 40f, dst.centerY(), dst.width() * 0.62f,
                palette.bgGlow, Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
        }
        drawRect(dst, spot)

        // Realistic 12" vinyl record peeking smoothly from behind the right side of the album sleeve
        val sleeveSize = 504f
        val vinylR = 232f
        val sleeveLeft = dst.left + 36f
        val sleeveTop = dst.centerY() - sleeveSize / 2f
        val vinylCx = sleeveLeft + sleeveSize + 22f
        val vinylCy = dst.centerY()

        // Vinyl drop shadow
        val vShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(115, 0, 0, 0)
            maskFilter = BlurMaskFilter(24f, BlurMaskFilter.Blur.NORMAL)
        }
        drawCircle(vinylCx + 8f, vinylCy + 14f, vinylR, vShadow)

        // Glossy sweep-lit black vinyl disc
        val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = SweepGradient(
                vinylCx, vinylCy,
                intArrayOf(
                    Color.rgb(18, 20, 26), Color.rgb(74, 80, 94), Color.rgb(20, 22, 29),
                    Color.rgb(16, 18, 24), Color.rgb(62, 68, 82), Color.rgb(18, 20, 26)
                ),
                null
            )
        }
        drawCircle(vinylCx, vinylCy, vinylR, discPaint)

        // Concentric vinyl micro-grooves
        val groove = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.25f
        }
        for (i in 0 until 26) {
            groove.color = Color.argb(if (i % 5 == 0) 42 else 18, 255, 255, 255)
            drawCircle(vinylCx, vinylCy, vinylR * (0.40f + i * 0.022f), groove)
        }
        // Center paper label tinted with cover accent
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accent }
        drawCircle(vinylCx, vinylCy, vinylR * 0.35f, labelPaint)
        groove.color = Color.argb(130, 255, 255, 255)
        groove.strokeWidth = 1.8f
        drawCircle(vinylCx, vinylCy, vinylR * 0.29f, groove)
        val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(16, 18, 24) }
        drawCircle(vinylCx, vinylCy, 14f, holePaint)

        // Square LP jacket shadow cast onto the peeking vinyl
        val sleeveRect = RectF(sleeveLeft, sleeveTop, sleeveLeft + sleeveSize, sleeveTop + sleeveSize)
        val sShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(130, 0, 0, 0)
            maskFilter = BlurMaskFilter(28f, BlurMaskFilter.Blur.NORMAL)
        }
        drawRoundRect(
            RectF(sleeveRect.left + 8f, sleeveRect.top + 14f, sleeveRect.right + 12f, sleeveRect.bottom + 14f),
            20f, 20f, sShadow
        )

        // Square album sleeve artwork
        val sleeveClip = Path().apply { addRoundRect(sleeveRect, 20f, 20f, Path.Direction.CW) }
        withClip(sleeveClip) {
            if (art != null) {
                drawCenterCrop(this, art, sleeveRect, paint)
            } else {
                val emptyBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        sleeveRect.left, sleeveRect.top, sleeveRect.right, sleeveRect.bottom,
                        Color.rgb(32, 34, 46), Color.rgb(18, 20, 28), Shader.TileMode.CLAMP
                    )
                }
                drawRect(sleeveRect, emptyBg)
                val fallback = BitmapFactory.decodeResource(ctx.resources, R.drawable.app_icon)
                if (fallback != null) {
                    val iconS = 240f
                    drawBitmap(
                        fallback, null,
                        RectF(
                            sleeveRect.centerX() - iconS / 2f, sleeveRect.centerY() - iconS / 2f,
                            sleeveRect.centerX() + iconS / 2f, sleeveRect.centerY() + iconS / 2f
                        ),
                        paint
                    )
                }
            }
            // Subtle LP spine highlight on left edge
            val spine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    sleeveRect.left, 0f, sleeveRect.left + 16f, 0f,
                    intArrayOf(Color.argb(72, 255, 255, 255), Color.argb(0, 255, 255, 255)),
                    null, Shader.TileMode.CLAMP
                )
            }
            drawRect(sleeveRect.left, sleeveRect.top, sleeveRect.left + 16f, sleeveRect.bottom, spine)
        }
        val sleeveRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(70, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        drawRoundRect(sleeveRect, 20f, 20f, sleeveRim)
    }
}

private fun drawTruncatedText(
    canvas: Canvas,
    text: String,
    x: Float,
    y: Float,
    maxWidth: Float,
    paint: Paint
) {
    if (text.isBlank()) return
    val clean = text.replace('\n', ' ').trim()
    val count = paint.breakText(clean, true, maxWidth, null)
    val drawn = if (count < clean.length) clean.take((count - 1).coerceAtLeast(1)) + "…" else clean
    canvas.drawText(drawn, x, y, paint)
}

/** Render a Damai-inspired souvenir ticket (concert) or vinyl collector card (album). Never prints seat, price, or notes. */
internal fun renderCardBitmap(ctx: Context, e: Entry, bytes: ByteArray?): Bitmap {
    val art = bytes?.let { decode(it, 1600) }
    val palette = CardDesign.extractPalette(samplePixels(art), e.album)
    val titleLayout = cardTitle(e.title)
    val trackList = if (e.album) CardDesign.trackList(e.tracks) else emptyList()
    val trackPreview = if (e.album) CardDesign.trackPreview(e.tracks) else ""

    val width = 1080
    val cardLeft = 84f
    val cardRight = 980f
    val cardTop = 108f
    val artInset = 34f
    val artTop = cardTop + artInset
    val artHeight = if (e.album) 690f else 1030f
    val artBottom = artTop + artHeight

    val titleTop = artBottom + 44f
    val meta1Y = titleTop + titleLayout.height + 38f
    val meta2Y = meta1Y + 44f
    val hasTrackSnippet = e.album && trackPreview.isNotBlank()
    val trackY = meta2Y + 38f
    val tearY = (if (hasTrackSnippet) trackY + 62f else meta2Y + 68f)
        .coerceAtLeast(artBottom + 286f)
    val stubHeight = 204f
    val cardBottom = tearY + stubHeight
    val totalHeight = maxOf(1480, (cardBottom + 114f).roundToInt())

    val bitmap = createBitmap(width, totalHeight)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    // 1. Atmospheric cover-matched midnight backdrop + soft glow + corner laurel silhouettes
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, 0f, totalHeight.toFloat(), palette.bgTop, palette.bgBottom, Shader.TileMode.CLAMP)
    }
    canvas.drawRect(0f, 0f, width.toFloat(), totalHeight.toFloat(), bgPaint)
    val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            width * 0.5f, totalHeight * 0.36f, width * 0.68f,
            palette.bgGlow, Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, 0f, width.toFloat(), totalHeight.toFloat(), glowPaint)
    drawBackdropLeaves(canvas, width.toFloat(), totalHeight.toFloat(), palette.leafColor)

    // Subtle top header label
    val topLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(165, 255, 255, 255)
        textSize = 26f
        letterSpacing = 0.10f
        textAlign = Paint.Align.CENTER
    }
    canvas.drawText(if (e.album) "LiveRecord" else "LiveRecord · 演出纪念票", width / 2f, 68f, topLabelPaint)

    // 2. Stacked 3D secondary back card peeking on the right edge
    val backPath = buildSouvenirCardPath(
        left = cardLeft + 24f,
        top = cardTop + 26f,
        right = cardRight + 20f,
        tearY = tearY + 8f,
        bottom = cardBottom - 6f
    )
    val backPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, cardTop, 0f, cardBottom, palette.stackTop, palette.stackBottom, Shader.TileMode.CLAMP)
    }
    canvas.drawPath(backPath, backPaint)

    // 3. Soft ambient drop shadow behind the main front ticket
    val frontPath = buildSouvenirCardPath(cardLeft, cardTop, cardRight, tearY, cardBottom)
    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(135, 0, 0, 0)
        maskFilter = BlurMaskFilter(36f, BlurMaskFilter.Blur.NORMAL)
    }
    canvas.withTranslation(0f, 16f) { drawPath(frontPath, shadowPaint) }

    // 4. Main front ticket filled with 3-stop luminous silk gradient
    val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, cardTop, 0f, cardBottom,
            intArrayOf(palette.cardTop, palette.cardMid, palette.cardBottom),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawPath(frontPath, cardPaint)

    // Clip inner elements cleanly to the souvenir card contour (including the right edge of the hologram stamp)
    canvas.withClip(frontPath) {
        // Artwork showcase
        val artRect = RectF(cardLeft + artInset, artTop, cardRight - artInset, artBottom)
        if (e.album) drawAlbumArtwork(this, ctx, art, artRect, palette, paint)
        else drawConcertArtwork(this, ctx, art, artRect, palette, paint)

        // Title block
        val textX = cardLeft + 44f
        withTranslation(textX, titleTop) { titleLayout.draw(this) }

        // Metadata lines (leave breathing room on right for holographic seal)
        val maxMetaW = 615f
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(84, 86, 98)
            textSize = 27f
            fontFeatureSettings = "tnum"
        }
        val meta1 = if (e.album) {
            listOf(e.artist, e.whenText).filter(String::isNotBlank).joinToString("  |  ")
        } else {
            listOf(e.whenText, e.location).filter(String::isNotBlank).joinToString("  |  ")
        }
        drawTruncatedText(this, meta1, textX, meta1Y, maxMetaW, metaPaint)

        // Second metadata line + star rating (strictly omitting seat, price, and notes)
        val meta2Parts = if (e.album) {
            buildList {
                if (trackList.isNotEmpty()) add("收录 ${trackList.size} 首曲目")
                if (e.status.isNotBlank()) add(e.status)
            }
        } else {
            buildList {
                val artistDistinct = e.artist.trim().takeIf { it.isNotBlank() && !e.title.contains(it, ignoreCase = true) }
                if (artistDistinct != null) add(artistDistinct)
                if (e.category.isNotBlank()) add(e.category)
            }
        }
        val meta2Text = meta2Parts.joinToString("  ·  ")
        var starStartX = textX
        if (meta2Text.isNotBlank()) {
            val avail = if (e.rating > 0) maxMetaW - 180f else maxMetaW
            drawTruncatedText(this, meta2Text, textX, meta2Y, avail, metaPaint)
            starStartX = textX + minOf(metaPaint.measureText(meta2Text), avail) + 22f
        }
        if (e.rating > 0) {
            val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(229, 148, 26)
                textSize = 28f
                letterSpacing = 0.08f
            }
            drawText("★".repeat(e.rating), starStartX, meta2Y, starPaint)
        }

        if (hasTrackSnippet) {
            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(118, 120, 134)
                textSize = 22.5f
                fontFeatureSettings = "tnum"
            }
            drawTruncatedText(this, trackPreview, textX, trackY, 585f, trackPaint)
        }

        // Iridescent holographic circular seal sitting cleanly above the tear line & flush at right edge
        drawHologramStamp(
            canvas = this,
            cx = cardRight - 76f,
            cy = tearY - 98f,
            radius = 86f,
            album = e.album,
            status = e.status
        )

        // Perforated tear-line dots across the pinched waist
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(165, 72, 74, 88)
            style = Paint.Style.FILL
        }
        var dx = cardLeft + 34f
        while (dx <= cardRight - 34f) {
            drawCircle(dx, tearY, 4.2f, dotPaint)
            dx += 22f
        }

        // Bottom detachable stub: pastel holographic laurels + LiveRecord brand + serial number
        val stubCy = tearY + stubHeight * 0.47f
        val centerX = (cardLeft + cardRight) / 2f
        drawStubLaurel(this, centerX - 224f, stubCy, mirror = false)
        drawStubLaurel(this, centerX + 224f, stubCy, mirror = true)

        val stubTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(20, 20, 24)
            textSize = 36f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.02f
        }
        drawText("LiveRecord", centerX, stubCy - 8f, stubTitlePaint)

        val serialPrefix = if (e.album) "专属典藏编号：" else "专属纪念编号："
        val stubSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(96, 98, 112)
            textSize = 24f
            fontFeatureSettings = "tnum"
            textAlign = Paint.Align.CENTER
        }
        drawText(serialPrefix + CardDesign.serial(e), centerX, stubCy + 34f, stubSubPaint)
    }

    // Crisp outer specular rim along the ticket edge
    val cardRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(95, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    canvas.drawPath(frontPath, cardRim)

    return bitmap
}

internal fun saveCardFile(ctx: Context, bitmap: Bitmap): File {
    val folder = File(ctx.cacheDir, "cards").apply { mkdirs() }
    folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000 }?.forEach { it.delete() }
    val file = File.createTempFile("LiveRecord-", ".png", folder)
    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    return file
}

internal fun cardShareIntent(ctx: Context, file: File): Intent {
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".share", file)
    return Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri("LiveRecord", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, "分享图片")
}

internal fun saveCardToGallery(ctx: Context, file: File, e: Entry): Boolean {
    if (Build.VERSION.SDK_INT < 29 || !file.exists()) return false
    val safeName = e.title.replace(Regex("""[^\p{L}\p{N}_-]+"""), "_").trim('_').take(32).ifBlank { "LiveRecord" }
    val displayName = "LiveRecord_${safeName}_${System.currentTimeMillis()}.png"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LiveRecord")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = ctx.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    return try {
        val out = resolver.openOutputStream(uri) ?: error("No output stream")
        out.use { dst -> file.inputStream().use { src -> src.copyTo(dst) } }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        true
    } catch (_: Exception) {
        runCatching { resolver.delete(uri, null, null) }
        false
    }
}

// Only information printed on the card leaves the app. Omit seat, costs and notes.
fun makeCard(ctx: Context, e: Entry, bytes: ByteArray?): Intent {
    val bitmap = renderCardBitmap(ctx, e, bytes)
    val file = saveCardFile(ctx, bitmap)
    return cardShareIntent(ctx, file)
}
