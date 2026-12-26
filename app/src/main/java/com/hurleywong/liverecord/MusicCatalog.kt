package com.hurleywong.liverecord

import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/** Look up catalog metadata only. Playback and account permissions stay with the installed app. */
internal enum class MusicCatalog(val pkg:String, val referer:String, private val endpoint:String) {
    NETEASE("com.netease.cloudmusic","https://music.163.com/",
        "https://music.163.com/api/search/get/web?type=1&offset=0&limit=10&s="),
    QQ("com.tencent.qqmusic","https://y.qq.com/",
        "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?format=json&key=");

    fun url(query:String) = endpoint + Uri.encode(query)

    private fun normalized(value:String) = Normalizer.normalize(value,Normalizer.Form.NFKC)
        .lowercase().filterNot { it.isWhitespace() }

    private fun artists(value:String) = value.split(Regex("""\s*(?:、|/|,|，|&|;|；)\s*"""))
        .map(::normalized).filter(String::isNotEmpty).toSet()

    fun match(song:Song,body:String):String? {
        val json=JSONObject(body)
        val items=when(this) {
            NETEASE -> json.optJSONObject("result")?.optJSONArray("songs")
            QQ -> json.optJSONObject("data")?.optJSONObject("song")?.optJSONArray("itemlist")
        } ?: return null
        val title=normalized(song.title)
        val wanted=artists(song.artist)
        if(title.isEmpty() || wanted.isEmpty()) return null
        val matches=mutableListOf<Pair<String,String>>()
        for(index in 0 until items.length()) {
            val item=items.optJSONObject(index) ?: continue
            if(normalized(item.optString("name"))!=title) continue
            val artist=when(this) {
                NETEASE -> {
                    val singers=item.optJSONArray("artists") ?: continue
                    (0 until singers.length()).joinToString("/") { singers.optJSONObject(it)?.optString("name").orEmpty() }
                }
                QQ -> item.optString("singer")
            }
            if(!artists(artist).containsAll(wanted)) continue
            val id=when(this) {
                NETEASE -> item.optString("id").takeIf { it.matches(Regex("[1-9][0-9]{0,18}")) }
                QQ -> item.optString("mid").takeIf { it.matches(Regex("[a-zA-Z0-9]{8,32}")) }
            } ?: continue
            val album=item.optJSONObject("album")?.optString("name").orEmpty()
            matches += id to normalized(album)
        }
        val exact=matches.filter { it.second.isNotBlank() && it.second==normalized(song.album) }
        return exact.ifEmpty { matches }.map { it.first }.distinct().singleOrNull()
    }

    fun play(id:String):Intent {
        val uri=when(this) {
            NETEASE -> "orpheus://song".toUri().buildUpon().appendPath(id)
                .appendQueryParameter("switch","true").build()
            QQ -> {
                val track=JSONObject().put("type","0").put("songid","").put("songmid",id)
                val command=JSONObject().put("song",JSONArray().put(track)).put("action","play")
                "qqmusic://qq.com/media/playSonglist".toUri().buildUpon()
                    .appendQueryParameter("p",command.toString())
                    .appendQueryParameter("source","https://i.y.qq.com/v8/playsong.html").build()
            }
        }
        return Intent(Intent.ACTION_VIEW,uri).setPackage(pkg)
    }

    fun search(song:Song):Intent {
        val uri=when(this) {
            NETEASE -> "orpheus://search".toUri().buildUpon().appendQueryParameter("keyword",song.query)
            QQ -> "qqmusic://qq.com/ui/search".toUri().buildUpon().appendQueryParameter("p",song.query)
        }
        return Intent(Intent.ACTION_VIEW,uri.build()).setPackage(pkg)
    }
}
