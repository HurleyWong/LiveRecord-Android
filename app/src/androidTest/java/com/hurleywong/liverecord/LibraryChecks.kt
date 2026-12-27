package com.hurleywong.liverecord

import android.app.Activity
import android.app.Instrumentation
import android.content.ClipData
import android.os.PersistableBundle
import android.net.Uri
import androidx.core.net.toUri
import android.os.Bundle
import java.io.File

class LibraryChecks : Instrumentation() {
    private var online = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        online = arguments?.getString("online") == "true"
        start()
    }

    // Use synthetic ClipData only. The test must never read or modify a device's clipboard.
    private fun checkClipboard() {
        val links=ClipboardLinks(targetContext.getSharedPreferences("clipboard-checks",0))
        val url="https://music.douban.com/subject/25930767/"
        val sensitive=ClipData.newPlainText("sensitive",url)
        sensitive.description.extras=PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE",true) }
        check(links.inspect(sensitive)==null)
        check(links.inspect(ClipData.newRawUri("content", "content://photos/1".toUri()))==null)
        val mixed=ClipData.newPlainText("mixed","hello")
        mixed.addItem(ClipData.Item(url))
        val offer=checkNotNull(links.inspect(mixed))
        check(offer.item.platform==Platform.DOUBAN)
        links.handled(offer)
        check(links.inspect(mixed)==null)
        check(links.inspect(ClipData.newPlainText("other","unrelated"))==null)
        check(links.inspect(ClipData.newRawUri("url",url.toUri()))?.item==offer.item)
    }

    private fun checkUpdates() {
        val json="""{"tag_name":"v0.0.10","draft":false,"prerelease":false,"body":"release notes",
            "assets":[{"id":7,"name":"other.apk","state":"uploaded","size":400},
            {"id":8,"name":"LiveRecord-Android-0.0.10.apk.sha256","state":"uploaded","size":95},
            {"id":9,"name":"LiveRecord-Android-0.0.10.apk","state":"uploaded","size":32000,
             "digest":"sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}]}"""
        val release=GitHubReleases.parse(json)
        check(release.version=="0.0.10" && release.assetId==9L && release.digest?.length==64)
        check(release.fileName=="LiveRecord-Android-0.0.10.apk" && release.notes=="release notes")
        check(GitHubReleases.parse(json.replace("sha256:","unknown:")).digest==null)
        for(bad in listOf(json.replaceFirst("false","true"),json.replace("prerelease\":false","prerelease\":true"),
            json.replace("uploaded","starter"),json.replace("v0.0.10","v0.0.11"),json.replace("32000","0")))
            check(runCatching { GitHubReleases.parse(bad) }.exceptionOrNull() is UpdateError)
        val keyName="update-test-only"
        val access=UpdateAccess(targetContext,keyName)
        try {
            access.clear()
            check(!access.saved && access.read()==null)
            val dummy="test-only-data"
            access.save(dummy)
            check(UpdateAccess(targetContext,keyName).read()==dummy)
            check(targetContext.getSharedPreferences(keyName,0).getString("token","")!=dummy)
        } finally { access.clear() }
        check(!access.saved)
        val visionKey="vision-test-only"
        val vision=VisionAccess(targetContext,visionKey)
        try {
            vision.clearKey()
            check(!vision.saved && vision.readKey()==null)
            val dummy="sk-test-only-vision-key"
            vision.saveKey(dummy)
            check(VisionAccess(targetContext,visionKey).readKey()==dummy)
            check(targetContext.getSharedPreferences(visionKey,0).getString("key","")!=dummy)
        } finally { vision.clearKey() }
        check(!vision.saved)
    }

    private fun checkRecognition() {
        val bitmap=android.graphics.Bitmap.createBitmap(1080,1420,android.graphics.Bitmap.Config.ARGB_8888)
        val page=android.graphics.Canvas(bitmap)
        page.drawColor(android.graphics.Color.WHITE)
        val pen=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize=52f }
        page.drawText("夏夜巡回演唱会",340f,290f,pen)
        page.drawText("￥380-980",340f,470f,pen)
        page.drawText("2027.08.01 19:30",60f,630f,pen)
        page.drawText("杭州 | 星河剧场",60f,810f,pen)
        val lines=TicketScreenshot.recognize(bitmap)
        bitmap.recycle()
        val event=checkNotNull(TicketText.parse(lines,screenshot=true)) { lines }
        check(event.title.contains("演唱会") && event.day.toString()=="2027-08-01") { lines }
        check(event.ticketPrices==listOf("380","980")) { lines }
    }

    private fun checkPlayers() {
        val song=Song("约定","小岛","旅途")
        val netease=MusicCatalog.NETEASE
        val qq=MusicCatalog.QQ
        val response="""{"result":{"songs":[
            {"name":"约定","id":1,"artists":[{"name":"小岛"}],"album":{"name":"精选"}},
            {"name":"约定","id":2,"artists":[{"name":"小岛"}],"album":{"name":"旅途"}},
            {"name":"约定 (Live)","id":3,"artists":[{"name":"小岛"}],"album":{"name":"旅途"}}]}}"""
        check(netease.match(song,response)=="2")
        check(netease.match(song.copy(album="其他"),response)==null)
        check(netease.match(song.copy(artist="另一位歌手"),response)==null)
        val info="""{"data":{"song":{"itemlist":[{"name":"约定","mid":"00abcDEF12345","singer":"小岛"}]}}}"""
        check(qq.match(song,info)=="00abcDEF12345")
        check(qq.match(song.copy(artist="小"),info)==null)
        check(qq.match(song,info.replace("00abcDEF12345","id?x=untrusted"))==null)
        check(netease.play("123").dataString=="orpheus://song/123?switch=true")
        val intent=qq.play("00abcDEF12345")
        check(intent.action==android.content.Intent.ACTION_VIEW && intent.`package`=="com.tencent.qqmusic")
        val uri=checkNotNull(intent.data)
        check(uri.path=="/media/playSonglist")
        val command=org.json.JSONObject(checkNotNull(uri.getQueryParameter("p")))
        check(command.getString("action")=="play")
        check(command.getJSONArray("song").getJSONObject(0).getString("songmid")=="00abcDEF12345")
    }

    override fun onStart() {
        val ctx = targetContext
        val name = "checks.sqlite"
        val file = File.createTempFile("test",".sqlite",ctx.cacheDir)
        val db = Library(ctx,name)
        val result = runCatching {
            checkUpdates()
            checkClipboard()
            checkPlayers()
            checkRecognition()
            val song = Song("夏夜 & 风","乐队","专辑")
            val play = song.intent()
            check(play.action==android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            check(play.getStringExtra(android.app.SearchManager.QUERY)=="夏夜 & 风 乐队")
            check(play.getStringExtra(android.provider.MediaStore.EXTRA_MEDIA_TITLE)==song.title)
            check(play.getStringExtra(android.provider.MediaStore.EXTRA_MEDIA_ARTIST)==song.artist)
            check(play.getStringExtra(android.provider.MediaStore.EXTRA_MEDIA_ALBUM)==song.album)
            val importer = OnlineImport(ctx)
            val source = Source(Platform.APPLE,"123","us")
            val lookup = importer.parseLookup(source, """{"results":[
              {"collectionId":123,"wrapperType":"collection","collectionName":"Test","artistName":"Artist"},
              {"collectionId":123,"kind":"song","discNumber":2,"trackNumber":1,"trackName":"Second"},
              {"collectionId":456,"kind":"song","trackName":"Unrelated"},
              {"collectionId":123,"kind":"song","discNumber":1,"trackNumber":9,"trackName":"First"}]}""")
            check(lookup?.tracks == listOf("First","Second"))
            if(online) kotlinx.coroutines.runBlocking {
                val sampleSong=Song("吉姆餐厅","赵雷","吉姆餐厅")
                check(importer.findTrack(MusicCatalog.NETEASE,sampleSong)=="29567187")
                check(importer.findTrack(MusicCatalog.QQ,sampleSong)=="0044j24R389snv")
                val douban = checkNotNull(Source.find("https://www.douban.com/doubanapp/dispatch/music/25930767",true))
                val fen = checkNotNull(Source.find("https://m.livelab.com.cn/hppreview/pages/concert/detail?id=%2BKC%2B1QoVUxbszVZ59VM8E6jFsRsf2tj34PGNkAJF0rg%3D",false))
                val mao = checkNotNull(Source.find("https://show.maoyan.com/qqw#/detail/488799",false))
                val samples = listOf(fen,mao,douban, Source(Platform.APPLE,"1441164426","us"),
                    Source(Platform.SHOW,"250000"), Source(Platform.DAMAI,"1100550009990"))
                val failures = mutableListOf<Platform>()
                for (sample in samples) {
                    val report = runCatching {
                        val preview = importer.load(sample)
                        val data = preview.data
                        check(data.title.isNotBlank())
                        if(sample!=fen) check(data.artist.isNotBlank())
                        if(sample==fen || sample==mao) {
                            check(data.venue.isNotBlank() && data.city.isNotBlank() && data.day!=null)
                            check(data.ticketPrices.size>=2 && data.singlePrice==null)
                        }
                        if(sample==douban) {
                            val entry = data.applyTo(Entry(true))
                            check(entry.title=="吉姆餐厅" && entry.artist=="赵雷")
                            check(entry.whenText=="2014-10-19" && data.tracks.size==10)
                        }
                        if(sample.platform.album) check(data.tracks.isNotEmpty() && data.day!=null)
                        else check(data.dateText.isNotEmpty())
                        "${data.title}, city=${data.city}, venue=${data.venue}, artist=${data.artist}, date=${data.dateText}, ticket=${data.priceText}, tracks=${data.tracks.size}, image=${preview.picture?.size}"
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
