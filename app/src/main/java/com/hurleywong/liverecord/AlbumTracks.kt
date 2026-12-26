package com.hurleywong.liverecord

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class Song(val title:String,val artist:String,val album:String) {
    val query=listOf(title,artist).filter(String::isNotBlank).joinToString(" ")
    fun intent(action:String=MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) = Intent(action).apply {
        putExtra(SearchManager.QUERY,query)
        putExtra(MediaStore.EXTRA_MEDIA_FOCUS,MediaStore.Audio.Media.ENTRY_CONTENT_TYPE)
        putExtra(MediaStore.EXTRA_MEDIA_TITLE,title)
        if(artist.isNotBlank()) putExtra(MediaStore.EXTRA_MEDIA_ARTIST,artist)
        if(album.isNotBlank()) putExtra(MediaStore.EXTRA_MEDIA_ALBUM,album)
    }
}

internal enum class Mode(val label:String) { PLAY("播放"), SEARCH("搜索"), COPY("复制并打开") }
internal data class Player(val label:String,val mode:Mode,val intent:Intent)

// Some players only declare their launcher. Offer an explicit copy-and-open option for those.
private val musicApps = setOf("com.netease.cloudmusic","com.tencent.qqmusic","com.kugou.android",
    "cn.kuwo.player","com.apple.android.music","com.spotify.music","com.google.android.apps.youtube.music",
    "com.heytap.music","com.oppo.music","com.luna.music")

internal fun players(pm:PackageManager,song:Song):List<Player> {
    val result=linkedMapOf<String,Player>()
    fun collect(intent:Intent,mode:Mode) {
        for(match in pm.queryIntentActivities(intent,PackageManager.MATCH_DEFAULT_ONLY)) {
            val info=match.activityInfo
            if(!info.exported || !info.enabled || info.permission!=null || info.packageName in result) continue
            result[info.packageName]=Player(info.applicationInfo.loadLabel(pm).toString(),mode,
                Intent(intent).setClassName(info.packageName,info.name))
        }
    }
    collect(song.intent(),Mode.PLAY)
    collect(song.intent(MediaStore.INTENT_ACTION_MEDIA_SEARCH),Mode.SEARCH)
    val music=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC)
    val packages=pm.queryIntentActivities(music,0).map { it.activityInfo.packageName } + musicApps
    for(pkg in packages.distinct()) {
        if(pkg in result) continue
        val launch=pm.getLaunchIntentForPackage(pkg) ?: continue
        collect(song.intent(Intent.ACTION_SEARCH).setPackage(pkg),Mode.SEARCH)
        if(pkg in result) continue
        val search=when(pkg) {
            "com.netease.cloudmusic" -> "orpheus://search" to "keyword"
            "com.tencent.qqmusic" -> "qqmusic://qq.com/ui/search" to "p"
            "com.apple.android.music" -> "https://music.apple.com/search" to "term"
            else -> null
        }
        if(search!=null) {
            val uri=search.first.toUri().buildUpon().appendQueryParameter(search.second,song.query).build()
            collect(Intent(Intent.ACTION_VIEW,uri).setPackage(pkg),Mode.SEARCH)
        }
        if(pkg !in result) {
            val name=launch.resolveActivityInfo(pm,0)?.applicationInfo?.loadLabel(pm) ?: continue
            result[pkg]=Player(name.toString(),Mode.COPY,launch)
        }
    }
    return result.values.sortedBy { it.mode }
}

private fun copySong(ctx:Context,song:Song) {
    ctx.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("歌曲和艺人",song.query))
}

private fun openPlayer(ctx:Context,song:Song,player:Player):Boolean {
    if(player.mode==Mode.COPY) copySong(ctx,song)
    try {
        ctx.startActivity(player.intent)
        return true
    } catch (_:ActivityNotFoundException) {
        // The player may have been removed since the list was opened.
    } catch (_:SecurityException) {
        // Some vendor players restrict access to the exported activity.
    }
    Toast.makeText(ctx,"音乐应用无法打开，请选择其他应用或复制歌名",Toast.LENGTH_SHORT).show()
    return false
}

@Composable fun AlbumTracks(entry:Entry) {
    val tracks=remember(entry.tracks) { entry.tracks.lines().map(String::trim).filter(String::isNotEmpty) }
    var song by remember { mutableStateOf<Song?>(null) }
    Block("曲目") {
        tracks.forEachIndexed { i,title ->
            Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClickLabel="在音乐应用中播放") {
                song=Song(title.take(512),entry.artist.trim().take(512),entry.title.trim().take(512))
            }.heightIn(min=50.dp).padding(horizontal=18.dp,vertical=9.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Text((i+1).toString(),Modifier.width(36.dp),color=colors.primary)
                Text(title,Modifier.weight(1f))
                Icon(Icons.Rounded.PlayCircle,null,Modifier.padding(start=10.dp).size(24.dp),tint=colors.primary)
            }
            if(i<tracks.lastIndex) Line(54)
        }
    }
    song?.let { selected -> PlayerPicker(selected){song=null} }
}

@Composable private fun PlayerPicker(song:Song,dismiss:()->Unit) {
    val ctx=LocalContext.current
    var options by remember(song) { mutableStateOf<List<Player>?>(null) }
    LaunchedEffect(song) {
        val matches=withContext(Dispatchers.IO) { players(ctx.packageManager,song) }
        val single=matches.singleOrNull()
        if(single!=null && single.mode!=Mode.COPY && openPlayer(ctx,song,single)) dismiss()
        else options=matches
    }
    val list=options ?: return
    AlertDialog(onDismissRequest=dismiss,shape=bubble,containerColor=colors.surfaceContainerHigh,
        title={Title(song.title)},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if(list.isEmpty()) Muted("没有找到支持播放或搜索的音乐应用。可以复制歌名和艺人后，在播放器中搜索。",lines=4)
                else {
                    if(song.artist.isNotBlank()) Muted(song.artist)
                    list.forEach { player ->
                        Cell(player.label,when(player.mode) {
                            Mode.PLAY -> Icons.Rounded.PlayCircle
                            Mode.SEARCH -> Icons.Rounded.Search
                            Mode.COPY -> Icons.Rounded.MusicNote
                        },value=player.mode.label) {
                            if(openPlayer(ctx,song,player)) dismiss()
                        }
                    }
                }
            }
        },confirmButton={TextButton({copySong(ctx,song);dismiss()}){Text("复制歌名和艺人")}},
        dismissButton={TextButton(dismiss){Text("取消")}})
}
