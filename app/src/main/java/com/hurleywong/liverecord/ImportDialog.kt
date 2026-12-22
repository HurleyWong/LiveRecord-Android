package com.hurleywong.liverecord

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link

@Composable
fun ImportDialog(vm: Journal, draft: Entry) {
    val preview = vm.preview
    val keyboard = LocalSoftwareKeyboardController.current
    val album = draft.album
    AlertDialog(
        onDismissRequest=vm::closeImport,shape=RoundedCornerShape(23.dp),
        containerColor=colors.surfaceContainerHigh,
        icon={if(preview==null) Glyph(Icons.Rounded.Link,tones[0],44.dp)},
        title={ Title(if(preview==null) "导入链接" else "${preview.source.platform.label} · 预览") },
        text={
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                if(preview==null) {
                    Text(if(album) "支持豆瓣音乐、Apple Music 专辑链接" else "支持大麦、秀动演出链接")
                    OutlinedTextField(vm.link,{
                        vm.link=it.take(8192)
                        vm.linkError=""
                    },Modifier.fillMaxWidth(),minLines=3,maxLines=5,readOnly=vm.loadingLink,
                        label={Text("粘贴链接或分享文字")},shape=RoundedCornerShape(14.dp),
                        colors=OutlinedTextFieldDefaults.colors(unfocusedBorderColor=colors.outlineVariant,
                            focusedBorderColor=colors.primary,unfocusedContainerColor=colors.surfaceVariant))
                    if(vm.loadingLink) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("正在读取详情和图片…")
                    } else {
                        if(vm.linkError.isNotEmpty()) Text(vm.linkError,color=colors.error)
                        Muted(if(album) "可直接粘贴豆瓣 App 的专辑分享文字。点击解析后会联网读取专辑。"
                            else "点击解析后会联网访问对应平台。请使用公开详情页的完整链接。",lines=4)
                    }
                } else {
                    val data=preview.data
                    val art=remember(preview) { preview.picture?.let { decode(it,400)?.asImageBitmap() } }
                    if(art!=null) {
                        Image(art,"导入图片",Modifier.height(138.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)))
                        Row(Modifier.fillMaxWidth().toggleable(vm.useOnlineImage){vm.useOnlineImage=it},verticalAlignment=Alignment.CenterVertically) {
                            Switch(vm.useOnlineImage,null)
                            Text(if(album)"  使用此封面" else "  使用此海报")
                        }
                    } else Muted("未获取到图片，可在编辑页手动选择。",lines=2)
                    Text(data.title,style=MaterialTheme.typography.titleLarge)
                    if(data.artist.isNotBlank()) Text(data.artist)
                    val place = listOf(data.city,data.venue).filter(String::isNotBlank).joinToString(" · ")
                    if(place.isNotEmpty()) Text(place)
                    if(data.dateText.isNotBlank()) Text(data.dateText)
                    if(!album && (data.day==null || data.time==null)) {
                        Text(if(data.day==null) "未识别到完整日期，将保留原日期和时间，请手动核对。"
                            else "仅填入首个日期，保留原时间，请核对场次。",color=colors.error)
                    }
                    if(data.tracks.isNotEmpty()) {
                        HorizontalDivider()
                        Title("曲目 · ${data.tracks.size} 首")
                        Text(data.tracks.joinToString("\n"))
                    }
                    HorizontalDivider()
                    Muted("只替换以上已识别的字段。填入后仍可修改，点击保存才会写入记录。",lines=4)
                }
            }
        },
        confirmButton={
            if(preview!=null) Button({vm.applyPreview()}) { Text("填入表单") }
            else Button({keyboard?.hide(); vm.parseLink()},enabled=vm.link.isNotBlank()&&!vm.loadingLink) { Text("解析") }
        },
        dismissButton={
            if(preview!=null) TextButton({vm.preview=null}) { Text("重新输入") }
            else TextButton(vm::closeImport) { Text("取消") }
        }
    )
}
