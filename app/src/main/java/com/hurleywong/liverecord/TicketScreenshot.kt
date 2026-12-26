package com.hurleywong.liverecord

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlin.math.abs

internal object TicketScreenshot {
    private data class Line(val text:String,val box:Rect)

    // Blocking call for the IO dispatcher. The Chinese model is bundled with the APK.
    fun recognize(bitmap:Bitmap):String {
        val reader=TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try {
            val page=Tasks.await(reader.process(InputImage.fromBitmap(bitmap,0)))
            val lines=page.textBlocks.flatMap { block ->
                block.lines.mapNotNull { line -> line.boundingBox?.let { Line(clean(line.text),it) } }
            }.sortedBy { it.box.centerY() }
            return details(lines,bitmap.width)
        } finally {
            reader.close()
        }
    }

    private fun clean(text:String)=text.trim().replace(Regex("""^[yY￥]\s*(?=\d)"""),"¥")
        .replace("休育馆","体育馆").replace("休育场","体育场")
        .replace(Regex("""(?<=\d)\s*([.:：/-])\s*(?=\d)"""),"$1")
        .trimEnd('>','〉',' ')

    private fun details(lines:List<Line>,width:Int):String {
        val date=lines.firstOrNull { TicketText.date.containsMatchIn(it.text) &&
            !it.text.contains("开售") && !it.text.contains("预售") }
        // Use the price closest to the show date, ignoring prominent numbers on the poster.
        val offers=lines.filter { TicketText.priceIn(it.text)!=null }
        val offer=if(date==null) offers.firstOrNull() else offers.minByOrNull {
            abs(it.box.centerY() - date.box.centerY())
        }
        val anchor=listOfNotNull(offer,date).minByOrNull { it.box.top }
        val title=anchor?.let { titleAbove(it,lines,width) }.orEmpty()
        val rows=lines.mapIndexed { index,line ->
            val next=lines.getOrNull(index+1)
            if(line==date && next!=null && !line.text.contains(':') && !line.text.contains('：') &&
                next.text.matches(Regex("""(?:周[一二三四五六日天]\s*)?\d{1,2}[:：]\d{2}""")) &&
                next.box.top-line.box.bottom<width/14) line.text+" "+next.text
            else if(line.text in listOf("¥","￥","Y","y") && next!=null &&
                next.box.top-line.box.bottom<width/14) "¥"+next.text
            else if(line.text.length in 2..6 && next!=null && next.box.left>line.box.right &&
                abs(next.box.centerY()-line.box.centerY())<line.box.height()/2 &&
                line.text.all { it in '\u4e00'..'\u9fff' } && next.text.contains(Regex("馆|场|院|中心|公园")))
                line.text+"|"+next.text
            else line.text
        }
        return buildList {
            if(title.isNotBlank()) add("演出名称："+title)
            if(offer!=null) add(offer.text)
            addAll(rows)
        }.joinToString("\n").take(8192)
    }

    // Both ticket apps often wrap the name into 2–3 lines to the right of a small poster.
    private fun titleAbove(anchor:Line,lines:List<Line>,width:Int):String {
        val parts=mutableListOf<String>()
        var top=anchor.box.top
        for(line in lines.asReversed()) {
            val box=line.box
            if(box.bottom>top+4 || abs(box.left-anchor.box.left)>width/14) continue
            if(top-box.bottom>width/(if(parts.isEmpty()) 4 else 14)) break
            if(box.height()<anchor.box.height()*0.65 || line.text.length<2) continue
            if(line.text.contains("://") || TicketText.priceIn(line.text)!=null ||
                TicketText.date.containsMatchIn(line.text) ||
                line.text in listOf("演出详情","项目详情","猫眼演出","纷玩岛","猫眼","演出","详情","分享")) break
            parts.add(0,line.text)
            top=box.top
            if(parts.size==4 || line.text.startsWith("【")) break
        }
        return parts.joinToString(" ").replace(Regex("""(?<=[\p{IsHan}])\s+(?=[\p{IsHan}])"""),"")
    }
}
