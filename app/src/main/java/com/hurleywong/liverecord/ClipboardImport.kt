package com.hurleywong.liverecord

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Keep only a supported, canonical detail URL or the short code needed for WeChat. */
internal data class ClipboardLink(val platform:Platform,val link:String,val mini:Boolean=false) {
    companion object {
        fun find(text:String):ClipboardLink? {
            val input=text.take(8192)
            Source.find(input)?.let { return ClipboardLink(it.platform,it.page) }
            val code=TicketText.miniLink(input)?.takeIf { it.length<=256 } ?: return null
            val platform=TicketText.platform(code) ?: return null
            return ClipboardLink(platform,code,mini=true)
        }
    }
}

internal data class ClipboardOffer(val item:ClipboardLink,val timestamp:Long)

internal class ClipboardLinks(private val prefs:SharedPreferences) {
    private var handledAt=prefs.getLong("clipboardHandledAt",0L)
    private var untimed:ClipboardLink?=null
    private var unrelatedAt=0L

    private fun eligible(description:ClipDescription):Boolean {
        // Use the same flag on Android versions before the constant was added in API 33.
        if(description.extras?.getBoolean("android.content.extra.IS_SENSITIVE")==true ||
            !description.hasMimeType("text/*")) return false
        val time=description.timestamp
        return time==0L || (time!=handledAt && time!=unrelatedAt)
    }

    fun read(clipboard:ClipboardManager):ClipboardOffer? {
        return try {
            val description=clipboard.primaryClipDescription ?: return null
            if(!eligible(description)) return null
            // The clipboard may change between reading the description and receiving its content.
            val clip=clipboard.primaryClip ?: return null
            inspect(clip)
        } catch(_:RuntimeException) {
            // Focus or clipboard access can be revoked while Android is serving the request.
            null
        }
    }

    internal fun inspect(clip:ClipData):ClipboardOffer? {
        if(!eligible(clip.description)) return null
        val time=clip.description.timestamp
        for(i in 0 until minOf(clip.itemCount,8)) {
            val entry=clip.getItemAt(i)
            // Never coerce content URIs or intents into text. Doing so can open other apps' data.
            val text=entry.text?.take(8192)?.toString()
            val item=text?.let(ClipboardLink::find) ?: entry.uri
                ?.takeIf { it.scheme in listOf("https","http","douban") }
                ?.let { ClipboardLink.find(it.toString()) } ?: continue
            if(time==0L && untimed==item) return null
            return ClipboardOffer(item,time)
        }
        unrelatedAt=time
        untimed=null
        return null
    }

    fun handled(offer:ClipboardOffer) {
        untimed=offer.item.takeIf { offer.timestamp==0L }
        if(offer.timestamp>0) record(offer.timestamp)
    }

    fun ignoreOwnCopy(clipboard:ClipboardManager) {
        val time=runCatching { clipboard.primaryClipDescription?.timestamp }.getOrNull()
        if(time!=null && time>0L) record(time)
    }

    private fun record(time:Long) {
        // A fresh copy of the same link should be eligible, even after an earlier dismissal.
        handledAt=time
        prefs.edit { putLong("clipboardHandledAt",time) }
    }
}

@Composable internal fun ClipboardImport(vm:Journal) {
    val clipboard=LocalContext.current.getSystemService(ClipboardManager::class.java) ?: return
    val view=LocalView.current
    var offer by remember { mutableStateOf<ClipboardOffer?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { offer=null }
    if(LocalWindowInfo.current.isWindowFocused && offer==null) {
        LifecycleResumeEffect(clipboard,view) {
            fun check() {
                if(view.hasWindowFocus() && offer==null) offer=vm.clipboardLinks.read(clipboard)
            }
            val listener=ClipboardManager.OnPrimaryClipChangedListener { check() }
            try {
                clipboard.addPrimaryClipChangedListener(listener)
            } catch(_:SecurityException) {
                // Some devices allow one-time reads but deny clipboard change notifications.
            }
            check()
            onPauseOrDispose { runCatching { clipboard.removePrimaryClipChangedListener(listener) } }
        }
    }
    val current=offer ?: return
    val item=current.item
    val album=item.platform.album
    val kind=if(album) "专辑" else "演出"
    val name=item.platform.label
    fun dismiss() {
        vm.clipboardLinks.handled(current)
        offer=null
    }
    AlertDialog(onDismissRequest=::dismiss,shape=dialogShape,tonalElevation=0.dp,containerColor=colors.surfaceContainerHigh,
        icon={Glyph(if(album) Icons.Rounded.Album else Icons.Rounded.ConfirmationNumber,
            if(album) tones[1] else tones[0],44.dp)},
        title={Title("新增"+kind+"？")},
        text={
            val message=if(item.mini) "剪贴板中有"+name+"小程序链接。\n请用微信中的演出详情页截图导入。"
                else "剪贴板中有 $name 的"+kind+"链接。\n确认后联网读取，预览后再保存。"
            Text(message,color=colors.onSurfaceVariant,textAlign=TextAlign.Center)
        },
        confirmButton={Button({dismiss();vm.addFromClipboard(item)},shape=pillShape) { Text("新增"+kind) }},
        dismissButton={OutlinedButton(::dismiss,shape=pillShape,border=BorderStroke(1.dp,colors.outlineVariant)) { Text("暂不新增",color=colors.onSurface) }})
}
