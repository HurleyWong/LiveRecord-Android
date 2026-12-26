package com.hurleywong.liverecord

import android.content.*
import androidx.core.graphics.createBitmap
import android.graphics.*
import android.net.Uri
import androidx.core.graphics.withTranslation
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

fun decode(bytes: ByteArray, limit: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
    opts.inJustDecodeBounds = false
    opts.inSampleSize = 1
    while (maxOf(opts.outWidth,opts.outHeight) / opts.inSampleSize > limit)
        opts.inSampleSize *= 2
    return BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
}

fun readPicture(ctx: Context, uri: Uri): ByteArray {
    val bitmap = readBitmap(ctx,uri,1600)
    return ByteArrayOutputStream().use {
        check(bitmap.compress(Bitmap.CompressFormat.JPEG,90,it))
        it.toByteArray()
    }
}

internal fun readBitmap(ctx:Context,uri:Uri,limit:Int):Bitmap {
    return if (android.os.Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { decoder, info, _ ->
            val scale = maxOf(info.size.width,info.size.height)/limit.toFloat()
            if (scale > 1) decoder.setTargetSize((info.size.width/scale).toInt(), (info.size.height/scale).toInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        val bytes = checkNotNull(ctx.contentResolver.openInputStream(uri)).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                require(out.size()+n <= 24*1024*1024)
                out.write(buf,0,n)
            }
            out.toByteArray()
        }
        checkNotNull(decode(bytes,limit))
    }
}

// Use Android shaping and line breaking for mixed scripts, punctuation and emoji.
// Preserve the complete title, then grow the ticket and move the stub below it.
internal fun cardTitle(title: String): StaticLayout {
    val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(23,33,43)
        typeface = Typeface.DEFAULT_BOLD
    }
    val text = title.replace(Regex("""[\r\n]+""")," ")
    var size = 66
    while (true) {
        ink.textSize = size.toFloat()
        val block = StaticLayout.Builder.obtain(text,0,text.length,ink,848)
            .apply {
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED)
                }
            }
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setIncludePad(true)
            .setLineSpacing(4f,1f)
            .build()
        if (block.lineCount <= 2 || size <= 42) return block
        size -= 4
    }
}

// Only information printed on the card leaves the app. Omit seat, costs and notes.
fun makeCard(ctx: Context, e: Entry, bytes: ByteArray?): Intent {
    val title = cardTitle(e.title)
    val extra = (title.height - 88).coerceAtLeast(0)
    val bitmap = createBitmap(1080,1440 + extra)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val accent = Color.rgb(29,143,215)
    val ink = Color.rgb(23,33,43)
    canvas.drawColor(accent)
    paint.color = Color.rgb(255,255,255)
    canvas.drawRoundRect(60f,60f,1020f,1380f + extra,44f,44f,paint)
    fun line(s: String, y: Float, size: Float, color: Int = ink, bold: Boolean = false) {
        paint.color = color
        paint.textSize = size
        paint.isFakeBoldText = bold
        val t = s.replace('\n',' ')
        val n = paint.breakText(t,true,820f,null)
        canvas.drawText(t.take(n) + if (n < t.length) "…" else "",116f,y,paint)
    }
    line(if (e.album) "LiveRecord   /   ALBUM" else "LiveRecord",160f,38f,accent,true)
    val art = bytes?.let { decode(it,1600) } ?: BitmapFactory.decodeResource(ctx.resources,R.drawable.app_icon)
    val scale = minOf(844f/art.width,600f/art.height)
    val w = art.width*scale/2
    val h = art.height*scale/2
    canvas.drawBitmap(art,null,RectF(540-w,510-h,540+w,510+h),paint)
    canvas.withTranslation(116f,850f) { title.draw(this) }
    canvas.translate(0f,extra.toFloat())
    line(e.artist.ifBlank { e.category },995f,42f)
    paint.color = accent
    for (i in 0..40) canvas.drawCircle(120f+i*21,1060f,4f,paint)
    listOf(60f,1020f).forEach { canvas.drawCircle(it,1060f,28f,paint) }
    line(e.whenText,1165f,52f,accent,true)
    line(if(e.album) e.status else e.location,1242f,40f)
    line("★".repeat(e.rating),1320f,48f,accent)
    val folder = File(ctx.cacheDir,"cards").apply { mkdirs() }
    folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis()-86400000 }?.forEach { it.delete() }
    val file = File.createTempFile("LiveRecord-", ".png",folder)
    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
    val uri = FileProvider.getUriForFile(ctx,ctx.packageName+".share",file)
    return Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM,uri)
        clipData = ClipData.newRawUri("LiveRecord",uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    },"分享图片")
}
