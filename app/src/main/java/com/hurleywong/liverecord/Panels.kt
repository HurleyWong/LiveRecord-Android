package com.hurleywong.liverecord

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable private fun Page(modifier:Modifier=Modifier,bottom:Int=28,content:@Composable ColumnScope.()->Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(start=12.dp,end=12.dp,top=12.dp,bottom=bottom.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp),horizontalAlignment=Alignment.CenterHorizontally,content=content)
}

@Composable private fun Info(icon:ImageVector,label:String,value:String,openMap:(()->Unit)?=null) {
    if(value.isBlank()) return
    val link=if(openMap==null) Modifier else Modifier.clickable(
        role=Role.Button,onClickLabel="在地图中查看",onClick=openMap)
    Row(Modifier.fillMaxWidth().then(link).padding(horizontal=18.dp,vertical=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(17.dp)) {
        Icon(icon,null,tint=if(openMap==null)colors.onSurfaceVariant else colors.primary)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(value,fontSize=16.sp,color=if(openMap==null)colors.onSurface else colors.primary)
            Muted(label)
        }
    }
}

@Composable private fun AlbumSleeve(vm:Journal,e:Entry,zoom:()->Unit) {
    val slide=remember { Animatable(0f) }
    LaunchedEffect(Unit) { slide.animateTo(1f,tween(320)) }
    val jacket=RoundedCornerShape(12.dp)
    val label=colors.primary
    Box(Modifier.width(222.dp).padding(vertical=5.dp)
        .then(if(e.hasImage)Modifier.clickable(onClickLabel="查看专辑封面",onClick=zoom) else Modifier),
        contentAlignment=Alignment.CenterStart) {
        Canvas(Modifier.offset { IntOffset((82.dp.toPx()*slide.value).roundToInt(),0) }
            .size(140.dp).shadow(4.dp,CircleShape)) {
            val r=size.minDimension/2f
            val black=Color(0xFF11151C)
            val shine=Color(0xFF485261)
            drawCircle(Brush.sweepGradient(listOf(black,shine,black,black,shine,black,black)))
            repeat(24) { i ->
                drawCircle(Color.White.copy(if(i%6==0).18f else .08f),r*(.39f+.024f*i),style=Stroke(.55.dp.toPx()))
            }
            drawCircle(label,r*.34f)
            drawCircle(Color.White.copy(.5f),r*.28f,style=Stroke(.7.dp.toPx()))
            drawCircle(black,r*.054f)
        }
        Cover(vm,e,Modifier.size(148.dp).shadow(7.dp,jacket),shape=jacket,large=true)
    }
}

@Composable fun Details(vm:Journal,e:Entry,wide:Boolean,back:()->Unit) = key(e.album,e.id) {
    val context=LocalContext.current
    var delete by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Bar(if(e.album)"专辑详情" else "演出详情",if(wide)null else back) {
            Tool(Icons.Outlined.Share,"分享图片"){vm.share(e)}
            Tool(Icons.Outlined.Edit,"编辑"){vm.edit(e)}
            Tool(Icons.Outlined.Delete,"删除记录"){delete=true}
        }
        Box(Modifier.weight(1f)) {
            MusicPaper(Modifier.fillMaxSize())
            Page {
                Block {
                    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=16.dp),
                        horizontalAlignment=Alignment.CenterHorizontally) {
                        if(wide && e.album) {
                            AlbumSleeve(vm,e){zoom=true}
                        } else if(e.hasImage) {
                            Cover(vm,e,Modifier.width(if(e.album)144.dp else 118.dp)
                                .aspectRatio(if(e.album)1f else .74f).shadow(6.dp,bubble)
                                .clickable{zoom=true},shape=bubble,large=true)
                        } else Cover(vm,e,Modifier.size(84.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(e.title,fontSize=22.sp,lineHeight=29.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                        if(e.artist.isNotBlank()) Text(e.artist,Modifier.padding(top=4.dp),color=colors.onSurfaceVariant,
                            fontSize=15.sp,textAlign=TextAlign.Center)
                        Spacer(Modifier.height(7.dp))
                        Text(listOf(e.status,e.countdown()).filter(String::isNotBlank).joinToString("  ·  "),
                            color=colors.primary,fontWeight=FontWeight.Medium,fontSize=14.sp)
                        if(e.rating>0) Text("★".repeat(e.rating),Modifier.padding(top=5.dp),color=ColorStar,letterSpacing=2.sp)
                    }
                    if(e.whenText.isNotEmpty()) {
                        Line(16)
                        Info(Icons.Outlined.Event,if(e.album)"发行日期" else "演出时间",e.whenText)
                    }
                    if(!e.album) {
                        Info(Icons.Outlined.LocationOn,"地点 · 在地图中查看",e.location){openVenue(context,e)}
                        Info(Icons.Outlined.ConfirmationNumber,"座位",e.seat)
                        Info(Icons.Outlined.Category,"类型",e.category)
                    }
                }
                if(e.album && e.tracks.isNotBlank()) AlbumTracks(e)
                if(listOf(e.face,e.price,e.extra).any(String::isNotBlank)) Block("费用") {
                    if(e.face.isNotBlank()) Cell("票面价格",value="¥ "+e.face)
                    if(e.price.isNotBlank()) Cell("实付金额",value="¥ "+e.price)
                    if(e.extra.isNotBlank()) {
                        Cell("其他费用",value="¥ "+e.extra)
                        Line()
                        Cell("合计",value="¥ "+e.spent.toPlainString())
                    }
                }
                if(e.notes.isNotBlank()) Block("备注") {
                    Text(e.notes,Modifier.padding(horizontal=18.dp,vertical=10.dp),lineHeight=24.sp)
                }
                Block {
                    Cell("分享图片",Icons.Outlined.Share,action={vm.share(e)})
                    if(!e.album) Muted("不包含座位、费用和备注",Modifier.padding(start=51.dp,end=12.dp,bottom=10.dp),2)
                }
            }
        }
    }
    if(zoom) Dialog(onDismissRequest={zoom=false},properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable{zoom=false}) {
            Cover(vm,e,Modifier.fillMaxSize(),shape=RectangleShape,large=true,fit=true)
            Tool(Icons.Rounded.Close,"关闭",Color.White){zoom=false}
        }
    }
    if(delete) Confirm("删除这条记录？",e.title,"删除",{delete=false}){delete=false;vm.delete(e)}
}

@Composable fun Statistics(vm:Journal,back:(()->Unit)?) {
    val list=vm.entries.filter { it.album==vm.album }
    val album=vm.album
    val groups=list.groupingBy { if(album)it.artist else it.city }.eachCount().toList().sortedByDescending{it.second}
    val segments=statuses(album).map { s->list.count{it.status==s} }
    val hues=listOf(tones[1],tones[0],tones[2])
    Column(Modifier.fillMaxSize()) {
        Bar(if(album)"专辑统计" else "演出统计",back)
        Page(Modifier.background(colors.background)) {
            Block("状态分布") {
                Box(Modifier.fillMaxWidth().padding(vertical=18.dp),contentAlignment=Alignment.Center) {
                    val track=colors.surfaceVariant
                    Canvas(Modifier.size(156.dp)) {
                        val stroke=Stroke(15.dp.toPx())
                        drawCircle(track,style=stroke)
                        var start=-90f
                        segments.forEachIndexed { i,n->
                            val sweep=360f*n/list.size.coerceAtLeast(1)
                            if(n>0) drawArc(hues[i],start,if(sweep==360f)sweep else (sweep-2f).coerceAtLeast(.7f),false,style=stroke)
                            start+=sweep
                        }
                    }
                    Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        Text(list.size.toString(),fontSize=36.sp,fontWeight=FontWeight.Bold)
                        Muted(if(album)"专辑总数" else "演出总数")
                    }
                }
                statuses(album).forEachIndexed { i,s->
                    Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(11.dp).background(hues[i],CircleShape))
                        Text(s,Modifier.weight(1f).padding(start=13.dp))
                        Title(segments[i].toString())
                    }
                }
            }
            Block("累计支出") {
                Text("¥ "+list.sumOf{it.spent}.toPlainString(),Modifier.padding(horizontal=18.dp),fontSize=30.sp,fontWeight=FontWeight.SemiBold)
                Muted("实付金额与其他费用之和",Modifier.padding(start=18.dp,top=5.dp,bottom=10.dp))
            }
            if(groups.isNotEmpty()) Block(if(album)"艺术家" else "城市足迹") {
                groups.forEach { (label,n) -> CountRow(label,n) }
            }
            if(!album && list.isNotEmpty()) Block("演出类型") {
                list.groupingBy {it.category}.eachCount().forEach { (label,n)->CountRow(label,n) }
            }
        }
    }
}

@Composable private fun CountRow(label:String,n:Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=12.dp)) {
        Text(label,Modifier.weight(1f))
        Text(n.toString(),color=colors.primary)
    }
}

@Composable fun Settings(vm:Journal,wide:Boolean,pickBatch:()->Unit) {
    val backup=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){it?.let(vm::backup)}
    val merge=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let(vm::restore)}
    var confirm by remember {mutableStateOf(false)}
    Column(Modifier.fillMaxSize()) {
        SectionBar("设置",Icons.Rounded.Settings)
        Page(Modifier.background(colors.background),bottom=106) {
            if(!wide) {
                Emblem(false,86.dp)
                Title("LiveRecord")
            }
            Muted("演出 ${vm.entries.count{!it.album}} 场    ·    专辑 ${vm.entries.count{it.album}} 张")
            Block("应用更新") {
                Cell("检查更新",Icons.Rounded.SystemUpdate,"v"+BuildConfig.VERSION_NAME,tones[0]) { vm.updates.check() }
                Line(60)
                Cell("GitHub 授权",Icons.Outlined.Key,if(vm.updates.authorized) "已保存" else "未设置",tones[2]) {
                    vm.updates.configure()
                }
            }
            Block("外观") {
                val icons=listOf(Icons.Outlined.BrightnessAuto,Icons.Outlined.LightMode,Icons.Outlined.DarkMode)
                listOf("跟随系统","浅色","深色").forEachIndexed { i,mode->
                    Row(Modifier.fillMaxWidth().clickable{vm.appearance(i)}.heightIn(min=52.dp).padding(horizontal=16.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Glyph(icons[i],listOf(tones[0],tones[3],tones[1])[i])
                        Text(mode,Modifier.weight(1f).padding(start=14.dp))
                        if(vm.theme==i) Icon(Icons.Rounded.Check,"已选",tint=colors.primary)
                    }
                    if(i<2) Line(60)
                }
            }
            Block("导入") {
                Row(Modifier.fillMaxWidth().toggleable(vm.clipboardEnabled,role=Role.Switch,
                    onValueChange=vm::toggleClipboard).padding(horizontal=16.dp,vertical=10.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Glyph(Icons.Outlined.ContentPaste,tones[1])
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text("自动识别剪贴板链接")
                        Muted("仅在前台提示新增演出或专辑，确认后再联网。",lines=4)
                    }
                    Switch(checked=vm.clipboardEnabled,onCheckedChange=null)
                }
                Line(60)
                Cell("联网搜索演出与海报",Icons.Rounded.TravelExplore,tone=tones[0]) {
                    vm.openConcertSearch(posterOnly=false)
                }
                Line(60)
                Cell("AI 视觉识别",Icons.Rounded.AutoAwesome,vm.visionConfig.summary,tones[1]) {
                    vm.visionDialogOpen=true
                }
                Line(60)
                Cell("批量识别历史截图",Icons.Rounded.PhotoLibrary,tone=tones[3]) {
                    pickBatch()
                }
                Line(60)
                Cell("同步猫眼网页订单",Icons.Rounded.CloudSync,tone=tones[2]) {
                    vm.maoyanSyncOpen=true
                }
            }
            Block("本机数据") {
                Cell("导出备份",Icons.Outlined.CloudDownload,tone=tones[2]){backup.launch("LiveRecord-${LocalDate.now()}.sqlite")}
                Line(60)
                Cell("导入备份或 iOS 数据库",Icons.Outlined.FolderOpen,tone=tones[0]){confirm=true}
            }
            Muted("卸载前请先备份。备份文件包含图片和个人记录，请妥善保存。",Modifier.fillMaxWidth().padding(horizontal=12.dp),4)
            if(!wide) Help()
            if(!wide) Muted("LiveRecord Android  v"+BuildConfig.VERSION_NAME)
        }
    }
    if(confirm) Confirm("合并记录","请选择可信的 LiveRecord .sqlite 文件。现有记录将保留，相同字段的记录会跳过。","选择文件",{confirm=false}) {
        confirm=false;merge.launch(arrayOf("*/*"))
    }
}

@Composable fun About() {
    Column(Modifier.fillMaxSize()) {
        Bar("关于 LiveRecord")
        Box(Modifier.weight(1f)) {
            MusicPaper(Modifier.fillMaxSize())
            Page {
                Block {
                    Column(Modifier.fillMaxWidth().padding(22.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Emblem(false,120.dp)
                        Text("LiveRecord",fontWeight=FontWeight.Bold,fontSize=23.sp)
                        Muted("Android  v"+BuildConfig.VERSION_NAME,Modifier.padding(top=6.dp))
                    }
                }
                Help()
            }
        }
    }
}

@Composable private fun Help() {
    Block("使用提示") {
        Info(Icons.Outlined.Edit,"添加记录","轻触底部铅笔，手动填写或导入链接。")
        Info(Icons.Outlined.Link,"支持的平台","演出支持纷玩岛、猫眼、大麦和秀动，专辑支持豆瓣音乐和 Apple Music。")
        Info(Icons.Outlined.TravelExplore,"联网搜索补全","不限购票平台，输入歌手、名称、城市或年份即可联网检索在售与历史演唱会，自动补全信息并挑选官方海报。")
        Info(Icons.Outlined.DocumentScanner,"截图与海报","添加演出时也可点「在线搜海报」单独补齐海报，或用截图识别与 AI 视觉识别导入。")
        Info(Icons.Outlined.PlayCircle,"播放歌曲","点曲目后，网易云音乐和 QQ 音乐会按歌名与艺人联网匹配，实际播放由播放器决定。")
        Info(Icons.Outlined.GridView,"浏览方式","点右上角菜单切换视图、调整排序或查看统计。")
        Info(Icons.Outlined.ViewWeek,"折叠屏","展开时可在列表旁查看和编辑记录。")
    }
}
