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
import kotlinx.coroutines.CancellationException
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
internal data class Player(val label:String,val mode:Mode,val intent:Intent,val catalog:MusicCatalog?=null)

// Some players only declare their launcher. Offer an explicit copy-and-open option for those.
private val musicApps = setOf("com.kugou.android",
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
    // A standard media-search handler in these apps may only open their search screen.
    for(catalog in MusicCatalog.entries) {
        val launch=pm.getLaunchIntentForPackage(catalog.pkg) ?: continue
        val name=launch.resolveActivityInfo(pm,0)?.applicationInfo?.loadLabel(pm) ?: continue
        result[catalog.pkg]=Player(name.toString(),Mode.PLAY,catalog.search(song),catalog)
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

private fun openPlayer(ctx:Context,intent:Intent):Boolean {
    try {
        ctx.startActivity(intent)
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
                Text((i+1).toString(),Modifier.width(34.dp),color=colors.onSurfaceVariant,style=tnumStyle)
                Text(title,Modifier.weight(1f),color=colors.onSurface)
                Icon(Icons.Rounded.PlayCircle,null,Modifier.padding(start=10.dp).size(22.dp),tint=accentBlue)
            }
            if(i<tracks.lastIndex) Line(54)
        }
    }
    song?.let { selected -> PlayerPicker(selected){song=null} }
}

@Composable private fun PlayerPicker(song:Song,dismiss:()->Unit) {
    val ctx=LocalContext.current
    var options by remember(song) { mutableStateOf<List<Player>?>(null) }
    var pending by remember(song) { mutableStateOf<Player?>(null) }
    var failed by remember(song) { mutableStateOf<Player?>(null) }
    var message by remember(song) { mutableStateOf("") }
    fun select(player:Player) {
        if(player.catalog!=null) {
            failed=null
            pending=player
        } else {
            if(player.mode==Mode.COPY) copySong(ctx,song)
            if(openPlayer(ctx,player.intent)) dismiss()
        }
    }
    LaunchedEffect(song) {
        val matches=withContext(Dispatchers.IO) { players(ctx.packageManager,song) }
        options=matches
        matches.singleOrNull()?.takeIf { it.mode==Mode.PLAY }?.let(::select)
    }
    LaunchedEffect(pending) {
        val player=pending ?: return@LaunchedEffect
        val catalog=player.catalog ?: return@LaunchedEffect
        try {
            val id=OnlineImport(ctx.applicationContext).findTrack(catalog,song)
            if(id!=null && openPlayer(ctx,catalog.play(id))) {
                dismiss()
                return@LaunchedEffect
            }
            message=if(id==null) "没有匹配到唯一的同名、同艺人曲目。" else "播放器未接受播放请求。"
        } catch(e:CancellationException) {
            throw e
        } catch(_:Exception) {
            message="暂时无法查询曲库，请检查网络或稍后再试。"
        }
        failed=player
        pending=null
    }
    val list=options ?: return
    AlertDialog(onDismissRequest=dismiss,shape=dialogShape,tonalElevation=0.dp,containerColor=colors.surfaceContainerHigh,
        title={Title(song.title)},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if(song.artist.isNotBlank()) Muted(song.artist)
                val loading=pending
                if(loading!=null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical=16.dp))
                    Text("正在匹配"+loading.label+"的曲目…")
                } else if(list.isEmpty()) {
                    Muted("没有找到支持播放或搜索的音乐应用。可以复制歌名和艺人后，在播放器中搜索。",lines=4)
                } else {
                    failed?.let { player ->
                        Text(message,Modifier.padding(top=10.dp),color=colors.error)
                        TextButton({if(openPlayer(ctx,player.intent)) dismiss()},shape=pillShape) { Text("在"+player.label+"中搜索",color=accentBlue) }
                    }
                    list.forEach { player ->
                        Cell(player.label,when(player.mode) {
                            Mode.PLAY -> Icons.Rounded.PlayCircle
                            Mode.SEARCH -> Icons.Rounded.Search
                            Mode.COPY -> Icons.Rounded.MusicNote
                        },value=if(player==failed)"重试" else player.mode.label) { select(player) }
                    }
                }
            }
        },confirmButton={Button({copySong(ctx,song);dismiss()},shape=pillShape){Text("复制歌名和艺人")}},
        dismissButton={OutlinedButton(dismiss,shape=pillShape,border=BorderStroke(1.dp,colors.outlineVariant)){Text("取消",color=colors.onSurface)}})
}
