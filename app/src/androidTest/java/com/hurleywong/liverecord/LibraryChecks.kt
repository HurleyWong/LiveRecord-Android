package com.hurleywong.liverecord

import android.app.Activity
import android.app.Instrumentation
import android.net.Uri
import android.os.Bundle
import java.io.File

class LibraryChecks : Instrumentation() {
    private var online = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        online = arguments?.getString("online") == "true"
        start()
    }

    override fun onStart() {
        val ctx = targetContext
        val name = "checks.sqlite"
        val file = File.createTempFile("test",".sqlite",ctx.cacheDir)
        val db = Library(ctx,name)
        val result = runCatching {
            val importer = OnlineImport(ctx)
            val source = Source(Platform.APPLE,"123","us")
            val lookup = importer.parseLookup(source, """{"results":[
              {"collectionId":123,"wrapperType":"collection","collectionName":"Test","artistName":"Artist"},
              {"collectionId":123,"kind":"song","discNumber":2,"trackNumber":1,"trackName":"Second"},
              {"collectionId":456,"kind":"song","trackName":"Unrelated"},
              {"collectionId":123,"kind":"song","discNumber":1,"trackNumber":9,"trackName":"First"}]}""")
            check(lookup?.tracks == listOf("First","Second"))
            if(online) kotlinx.coroutines.runBlocking {
                val douban = checkNotNull(Source.find("https://www.douban.com/doubanapp/dispatch/music/25930767",true))
                val samples = listOf(douban, Source(Platform.APPLE,"1441164426","us"),
                    Source(Platform.SHOW,"250000"), Source(Platform.DAMAI,"1100550009990"))
                val failures = mutableListOf<Platform>()
                for (sample in samples) {
                    val report = runCatching {
                        val preview = importer.load(sample)
                        val data = preview.data
                        check(data.title.isNotBlank() && data.artist.isNotBlank())
                        if(sample==douban) {
                            val entry = data.applyTo(Entry(true))
                            check(entry.title=="吉姆餐厅" && entry.artist=="赵雷")
                            check(entry.whenText=="2014-10-19" && data.tracks.size==10)
                        }
                        if(sample.platform.album) check(data.tracks.isNotEmpty() && data.day!=null)
                        else check(data.dateText.isNotEmpty())
                        "${data.title}, city=${data.city}, venue=${data.venue}, artist=${data.artist}, date=${data.dateText}, tracks=${data.tracks.size}, image=${preview.picture?.size}"
                    }.getOrElse { failures.add(sample.platform); it.toString() }
                    sendStatus(1, Bundle().apply { putString("stream","""
${sample.platform} $report
""") })
                }
                check(failures.isEmpty()) { "Online samples failed: $failures" }
            }
            val bytes = ByteArray(2500000) { (it%253).toByte() }
            val live = Entry(false,title="演出",city="上海",artist="乐队",price="12.35",extra="4",rating=4)
            val id = db.save(live,bytes)
            val album = Entry(true,title="唱片",artist="乐队",tracks="A\nB",notes="测试")
            db.save(album,null)
            db.close()
            val saved = db.all().single { !it.album }
            check(saved.id==id && saved.artist==live.artist && saved.date==live.date)
            check(db.image(saved)!!.contentEquals(bytes))
            db.save(saved.copy(city="杭州"),null)
            db.exportTo(Uri.fromFile(file))
            db.all().forEach { db.delete(it) }
            check(db.all().isEmpty())
            check(db.merge(Uri.fromFile(file))==2)
            check(db.merge(Uri.fromFile(file))==0)
            val restored = db.all().single { !it.album }
            check(restored.city=="杭州" && restored.spent.toPlainString()=="16.35")
            check(db.image(restored)!!.contentEquals(bytes))
            check(db.all().single { it.album }.tracks == album.tracks)
            check(makeCard(ctx,restored,null).action == android.content.Intent.ACTION_CHOOSER)
            val venue = restored.copy(city=" 杭州 ",venue="大剧院 #1 & A+B")
            val targets = mapTargets(venue)
            check(targets.first().scheme=="geo")
            check(Uri.decode(targets.first().toString().substringAfter("?q="))=="杭州 大剧院 #1 & A+B")
            check(targets.last().host=="uri.amap.com" && targets.last().getQueryParameter("keyword")==venue.venue)
            check(Uri.decode(mapTargets(restored).first().toString().substringAfter("?q="))=="杭州")
            check(mapTargets(restored.copy(city="")).isEmpty())
            val fullName = "回声乐队「沿着海岸线寻找星光」2028 世界巡回演唱会 Echoes of the Night · 杭州站（特别加场）"
            val layout = cardTitle(fullName)
            check(layout.lineCount>=2 && layout.getLineEnd(layout.lineCount-1)==fullName.length)
            check((0 until layout.lineCount).all { layout.getEllipsisCount(it)==0 && layout.getLineWidth(it)<=849 })
            val card = makeCard(ctx,restored.copy(title=fullName,artist="回声乐队",venue="杭州大剧院",
                date=java.time.LocalDateTime.of(2028,2,29,19,30)),null)
            val png = File(ctx.cacheDir,"cards/" + checkNotNull(card.clipData?.getItemAt(0)?.uri?.lastPathSegment))
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
            android.graphics.BitmapFactory.decodeFile(png.path,bounds)
            check(bounds.outWidth==1080 && bounds.outHeight>1440)
            db.save(album,null)
            db.exportTo(Uri.fromFile(file))
            db.all().filter { it.album }.forEach { db.delete(it) }
            check(db.merge(Uri.fromFile(file))==2)
            check(db.merge(Uri.fromFile(file))==0)
            file.writeText("invalid")
            check(runCatching { db.merge(Uri.fromFile(file)) }.isFailure)
            check(db.all().size==3)
        }
        db.close()
        ctx.deleteDatabase(name)
        file.delete()
        finish(if(result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,Bundle().apply {
            putString("stream",result.exceptionOrNull()?.stackTraceToString() ?: "Library checks passed")
        })
    }
}
