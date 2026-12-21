package com.hurleywong.liverecord

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.time.LocalDate

@Composable private fun ColumnScope.Page(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp),content=content)
}
@Composable private fun Info(k:String,v:String) {
    if(v.isNotBlank()) Row(Modifier.fillMaxWidth()) {
        Muted(k,Modifier.width(82.dp))
        Text(v,Modifier.weight(1f))
    }
}

@Composable fun Details(vm:Journal,e:Entry,wide:Boolean,back:()->Unit) = key(e.album,e.id) {
    var delete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
            if (!wide) Tool(Icons.AutoMirrored.Rounded.ArrowBack,"返回",back)
            Title(if(e.album)"专辑详情" else "演出详情",Modifier.weight(1f).padding(start=8.dp))
            Tool(Icons.Rounded.Share,"分享图片"){vm.share(e)}
            Tool(Icons.Rounded.Edit,"编辑"){vm.edit(e)}
            Tool(Icons.Rounded.DeleteOutline,"删除"){delete=true}
        }
        Page {
            Surface(shape=shape) {
                Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    if(e.hasImage) Cover(vm,e,Modifier.fillMaxWidth(.68f).align(Alignment.CenterHorizontally)
                        .aspectRatio(if(e.album)1f else .75f))
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Tag(e.status)
                        Muted(e.countdown(),Modifier.padding(start=10.dp))
                    }
                    Headline(e.title)
                    if(e.rating>0) Text("★".repeat(e.rating),color=ColorStar,fontSize=21.sp)
                    if(e.artist.isNotBlank()) Text(e.artist,color=colors.primary)
                    HorizontalDivider()
                    Info(if(e.album)"发行日期" else "演出时间",e.whenText)
                    if(!e.album) {
                        Info("类型",e.category)
                        Info("地点",e.location)
                        Info("座位",e.seat)
                    }
                }
            }
            if(e.tracks.isNotBlank()) Group("曲目") {Text(e.tracks)}
            if(listOf(e.face,e.price,e.extra).any(String::isNotBlank)) Group("费用") {
                if(e.face.isNotBlank()) Info("票面","¥ "+e.face)
                if(e.price.isNotBlank()) Info("实付","¥ "+e.price)
                if(e.extra.isNotBlank()) Info("其他","¥ "+e.extra)
                if(e.extra.isNotBlank()) Info("合计","¥ "+e.spent.toPlainString())
            }
            if(e.notes.isNotBlank()) Group("备注") {Text(e.notes)}
            OutlinedButton(onClick={vm.share(e)},Modifier.fillMaxWidth()) {Text("分享图片")}
            Muted("分享图片不包含座位、费用和备注",Modifier.align(Alignment.CenterHorizontally))
        }
    }
    if(delete) Confirm("删除这条记录？",e.title,"删除",{delete=false}) {delete=false;vm.delete(e)}
}

@Composable fun Statistics(vm:Journal,back:(()->Unit)?) {
    val list = vm.entries.filter { it.album==vm.album }
    val album = vm.album
    val groups = list.groupingBy { if(album) it.artist else it.city }.eachCount().toList().sortedByDescending {it.second}
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
            if(back!=null) Tool(Icons.AutoMirrored.Rounded.ArrowBack,"返回",back)
            Headline(if(album)"专辑统计" else "演出统计")
        }
        Page {
            Surface(shape=shape,color=Color(0xFF49329D),contentColor=Color.White) {
                Column(Modifier.fillMaxWidth().padding(22.dp)) {
                    Text(if(album)"收藏记录" else "演出记录",color=Color(0xFFE5DCFF))
                    Text(list.size.toString(),fontSize=48.sp,fontWeight=FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Text("累计支出  ¥ "+list.sumOf {it.spent}.toPlainString(),fontWeight=FontWeight.Bold)
                    Text("实付金额与其他费用之和",color=Color(0xFFE5DCFF),fontSize=12.sp)
                }
            }
            Group("状态分布") {
                statuses(album).forEach { s ->
                    val count = list.count {it.status==s}
                    Row {
                        Text(s,Modifier.weight(1f))
                        Text("$count")
                    }
                    LinearProgressIndicator(progress={count.toFloat()/list.size.coerceAtLeast(1)},modifier=Modifier.fillMaxWidth())
                }
            }
            if(groups.isNotEmpty()) Group(if(album)"艺术家" else "城市足迹") {
                groups.forEach { (label,n) ->
                    Row { Text(label,Modifier.weight(1f));Text(n.toString(),color=colors.primary) }
                }
            }
            if(!album && list.isNotEmpty()) Group("演出类型") {
                list.groupingBy {it.category}.eachCount().forEach { (label,n)-> Info(label,n.toString()) }
            }
        }
    }
}

@Composable fun Settings(vm: Journal) {
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {it?.let(vm::backup)}
    val merge = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {it?.let(vm::restore)}
    var confirm by remember {mutableStateOf(false)}
    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
        Column(Modifier.widthIn(max=620.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Headline("设置")
            Group("外观") {
                val modes = listOf("跟随系统","浅色","深色")
                Choices(modes,modes[vm.theme]) {vm.appearance(modes.indexOf(it))}
                Muted("票夹和专辑会分别记住上次使用的展示方式。",lines=3)
            }
            Group("本机数据") {
                Text("演出 ${vm.entries.count{!it.album}} 场   ·   专辑 ${vm.entries.count{it.album}} 张")
                Muted("卸载前请先备份。备份文件包含图片和个人记录，请妥善保存。",lines=4)
                Button({backup.launch("LiveRecord-${LocalDate.now()}.sqlite")},Modifier.fillMaxWidth()) {Text("导出备份")}
                OutlinedButton({confirm=true},Modifier.fillMaxWidth()) {Text("导入备份或 iOS 数据库")}
            }
            Group("LiveRecord   v"+BuildConfig.VERSION_NAME) {
                Text("记录看过的演出，收藏喜欢的专辑。")
                Muted("宽屏可同时浏览列表和详情。点击列表上方的图标切换海报墙、调整时间顺序或查看统计。",lines=5)
            }
        }
    }
    if(confirm) Confirm("合并记录","请选择可信的 LiveRecord .sqlite 文件。现有记录将保留，相同字段的记录会跳过。","选择文件",{confirm=false}) {
        confirm=false;merge.launch(arrayOf("*/*"))
    }
}
