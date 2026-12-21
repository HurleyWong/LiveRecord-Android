package com.hurleywong.liverecord

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    private val vm by viewModels<Journal>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = vm.theme == 2 || (vm.theme == 0 && isSystemInDarkTheme())
            SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            MaterialTheme(colorScheme = if (dark) darkColorScheme(
                primary=Color(0xFFCDBBFF), background=Color(0xFF13121B), surface=Color(0xFF211F2C),
                surfaceVariant=Color(0xFF302C40), onSurfaceVariant=Color(0xFFCCC5D9)
            ) else lightColorScheme(
                primary=Color(0xFF603CBE), onSurface=Color(0xFF211A35), background=Color(0xFFF6F5FA),
                surface=Color.White, surfaceVariant=Color(0xFFEBE8F3), onSurfaceVariant=Color(0xFF68627B),
                secondaryContainer=Color(0xFFE6DCFF), onSecondaryContainer=Color(0xFF4E289F)
            )) {
                Surface(color=colors.background) { Home(vm) }
            }
        }
    }
}
val colors @Composable get() = MaterialTheme.colorScheme
val shape = RoundedCornerShape(20.dp)
@Composable fun Tool(icon: ImageVector, label: String, action: () -> Unit) {
    IconButton(onClick=action) { Icon(icon,label) }
}
@Composable fun Headline(text: String) {
    Text(text, fontSize=26.sp, fontWeight=FontWeight.Bold)
}
@Composable fun Muted(text: String, modifier: Modifier = Modifier, lines: Int = 1) {
    Text(text,modifier,color=colors.onSurfaceVariant,fontSize=13.sp,maxLines=lines,overflow=TextOverflow.Ellipsis)
}

@Composable private fun Home(vm: Journal) {
    val tabs = listOf("票夹","专辑","设置")
    val icons = listOf(Icons.Rounded.ConfirmationNumber,Icons.Rounded.Album,Icons.Rounded.Settings)
    var discard by remember { mutableStateOf(false) }
    val items = remember(vm.entries,vm.tab,vm.query,vm.filter,vm.ascending) {
        vm.entries.filter { it.album == vm.album && it.matches(vm.query) && (vm.filter.isEmpty() || it.status == vm.filter) }
            .let { if (vm.ascending) it.sortedBy(Entry::date) else it.sortedByDescending(Entry::date) }
    }
    val current = items.find { it.id == vm.selected }
    fun back() {
        if (vm.busy) return
        when {
            vm.draft != null -> discard = true
            vm.stats -> vm.stats = false
            vm.selected != null -> vm.selected = null
            else -> vm.switch(0)
        }
    }
    BackHandler(vm.draft != null || vm.selected != null || vm.stats || vm.tab != 0 || vm.busy) { back() }
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        val wide = maxWidth >= 660.dp
        val editing = vm.draft != null
        val detail = current != null || vm.stats
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (vm.tab == 2) Settings(vm)
                else {
                    if (wide || (!editing && !detail)) {
                        Box(Modifier.weight(if(wide) .48f else 1f)) {
                            Collection(vm,items,if(wide && !vm.stats) current ?: items.firstOrNull() else null)
                            if (editing) Surface(Modifier.fillMaxSize().clickable { back() }, color=colors.background.copy(alpha=.5f)) {}
                        }
                    }
                    if (wide || editing || detail) {
                        if (wide) VerticalDivider(color=colors.outlineVariant)
                        Box(Modifier.weight(.52f)) {
                            val focus = current ?: items.firstOrNull()
                            when {
                                editing -> Editor(vm,::back)
                                vm.stats -> Statistics(vm,::back)
                                focus != null -> Details(vm,focus,wide,::back)
                                else -> Statistics(vm,null)
                            }
                        }
                    }
                }
            }
            if (!editing && (wide || !detail)) {
                HorizontalDivider(color=colors.surfaceVariant)
                NavigationBar(containerColor=colors.surface, windowInsets=WindowInsets(0)) {
                    tabs.forEachIndexed { i,label ->
                        NavigationBarItem(selected=vm.tab == i,onClick={vm.switch(i)},
                            icon={Icon(icons[i],null)}, label={Text(label)})
                    }
                }
            }
        }
        if (vm.busy) {
            Surface(Modifier.fillMaxSize().clickable {},color=colors.background.copy(alpha=.36f)) {
                Box(contentAlignment=Alignment.Center) { CircularProgressIndicator() }
            }
        }
    }
    if (discard) Confirm("放弃本次编辑？","未保存的内容将丢失。","放弃",{discard=false}) {
        vm.edit(null); discard=false
    }
}

@Composable fun Confirm(title:String, message:String, confirm:String, cancel:()->Unit, accept:()->Unit) {
    AlertDialog(onDismissRequest=cancel,title={Text(title)},text={Text(message)},
        confirmButton={TextButton(onClick=accept){Text(confirm,color=colors.error)}},
        dismissButton={TextButton(onClick=cancel){Text("取消")}})
}

@Composable private fun Collection(vm: Journal, list: List<Entry>, focus: Entry?) {
    val album = vm.album
    val add = if(album) "添加专辑" else "添加演出"
    val label = if(album) "专辑" else "票夹"
    val empty = vm.entries.none { it.album == album }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("LiveRecord",fontSize=13.sp,fontWeight=FontWeight.Bold,color=colors.primary,letterSpacing=1.sp)
                    Headline(label)
                }
                Tool(Icons.Rounded.BarChart,"统计"){vm.stats=true}
                Tool(if(vm.ascending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                    if(vm.ascending)"切换为倒序" else "切换为正序"){vm.ascending=!vm.ascending}
                Tool(if(vm.wall) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                    if(vm.wall)"列表" else if(album)"专辑墙" else "海报墙"){vm.toggleWall()}
            }
            if (empty) {
                Welcome(album) { vm.edit(Entry(album)) }
            } else {
                TextField(vm.query,{vm.query=it;vm.selected=null},Modifier.fillMaxWidth(),singleLine=true,
                    placeholder={Muted(if(album)"搜索专辑、艺术家或曲目" else "搜索演出、城市或演员")},
                    leadingIcon={Icon(Icons.Rounded.Search,null)},
                    trailingIcon={if(vm.query.isNotEmpty()) Tool(Icons.Rounded.Close,"清空搜索"){vm.query=""}},
                    shape=RoundedCornerShape(16.dp),
                    colors=TextFieldDefaults.colors(unfocusedContainerColor=colors.surface,focusedContainerColor=colors.surface,
                        focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent))
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    (listOf("")+statuses(album)).forEach { s ->
                        FilterChip(vm.filter==s,{vm.filter=s;vm.selected=null},{Text(s.ifBlank{"全部"})})
                    }
                }
                if (list.isEmpty()) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {Muted("没有匹配的记录")}
                key(vm.tab,vm.wall,vm.filter,vm.query,vm.ascending) {
                    LazyVerticalGrid(if(vm.wall) GridCells.Adaptive(134.dp) else GridCells.Fixed(1),
                        verticalArrangement=Arrangement.spacedBy(12.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),
                        contentPadding=PaddingValues(bottom=94.dp)) {
                        items(list,key={it.id}) { e ->
                            Surface(onClick={vm.selected=e.id;vm.stats=false},shape=shape,
                                border=if(e==focus) BorderStroke(2.dp,colors.primary) else null) {
                                if(vm.wall) Column(Modifier.padding(8.dp)) {
                                    Cover(vm,e,Modifier.fillMaxWidth().aspectRatio(if(album)1f else .75f))
                                    Title(e.title,Modifier.padding(top=8.dp))
                                    Muted(if(album)e.artist else e.whenText.take(10))
                                } else Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                                    Cover(vm,e,Modifier.size(76.dp,if(album)76.dp else 104.dp))
                                    Column(Modifier.padding(start=12.dp).weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                        Title(e.title)
                                        Muted(if(album)e.artist else e.location)
                                        if(e.whenText.isNotBlank()) Muted(e.whenText)
                                        Row(verticalAlignment=Alignment.CenterVertically) {
                                            Tag(e.status)
                                            Muted(if(album) "★".repeat(e.rating) else e.countdown(),Modifier.padding(start=8.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (!empty) FloatingActionButton(onClick={vm.edit(Entry(album))},Modifier.align(Alignment.BottomEnd).padding(20.dp),
            containerColor=colors.primary) {Icon(Icons.Rounded.Add,add)}
    }
}
@Composable fun Title(text:String,modifier:Modifier=Modifier) {
    Text(text,modifier,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
}
@Composable fun Tag(s:String) {
    Surface(color=colors.secondaryContainer,shape=RoundedCornerShape(8.dp)) {
        Text(s,Modifier.padding(horizontal=9.dp,vertical=3.dp),fontSize=12.sp,fontWeight=FontWeight.Medium)
    }
}

@Composable fun Cover(vm:Journal,e:Entry,modifier:Modifier,edit:Boolean=false) {
    val photo = if(edit) vm.newImage else null
    val removed = edit && vm.removePhoto
    val bmp by produceState<ImageBitmap?>(null,e.id,e.album,vm.revision,photo,removed) {
        value = null
        if (!removed && (photo!=null || e.hasImage)) value=withContext(Dispatchers.IO) {
            runCatching { (photo ?: vm.db.image(e))?.let { decode(it,if(edit || vm.selected==e.id)1600 else 768)?.asImageBitmap() } }.getOrNull()
        }
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(Color(0xFF483395),Color(0xFFB568DF)))),
        contentAlignment=Alignment.Center) {
        val art = bmp
        if (art!=null) Image(art,e.title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else Icon(if(e.album) Icons.Rounded.Album else Icons.Rounded.GraphicEq,null,Modifier.fillMaxSize(.55f),tint=Color.White)
    }
}

@Composable private fun ColumnScope.Welcome(album:Boolean,add:()->Unit) {
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=16.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        Box(Modifier.size(260.dp,206.dp),contentAlignment=Alignment.Center) {
            Box(Modifier.graphicsLayer{rotationZ=11f;translationY=-28f}.size(190.dp,112.dp)
                .background(Color(0xFFFFB580),shape))
            Row(Modifier.graphicsLayer{rotationZ=-9f}.size(208.dp,124.dp)
                .background(Brush.linearGradient(listOf(Color(0xFF4827A4),Color(0xFF9560ED))),shape),
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(start=18.dp)) {
                    Text(if(album)"FIRST PRESS" else "ADMIT ONE",color=Color.White,fontSize=12.sp,letterSpacing=2.sp)
                    Icon(if(album)Icons.Rounded.Album else Icons.Rounded.GraphicEq,null,Modifier.size(54.dp),tint=Color.White)
                    Text("LiveRecord",color=Color.White,fontSize=14.sp,fontWeight=FontWeight.Bold)
                }
                Canvas(Modifier.width(52.dp).fillMaxHeight()) {
                    repeat(14) {drawCircle(Color.White.copy(.6f),3f,androidx.compose.ui.geometry.Offset(0f,it*size.height/13))}
                    repeat(22) {i->
                        drawLine(Color.White,androidx.compose.ui.geometry.Offset(size.width*.28f,size.height*(.19f+i*.029f)),
                            androidx.compose.ui.geometry.Offset(size.width*.72f,size.height*(.19f+i*.029f)),(1+i%3).dp.toPx())
                    }
                }
            }
        }
        Headline(if(album)"收藏第一张专辑" else "记录第一场演出")
        Spacer(Modifier.height(10.dp))
        Muted(if(album)"把喜欢的封面、曲目和听后感放在一起" else "保存票根、座位和散场后的感想",lines=2)
        Spacer(Modifier.height(26.dp))
        Button(onClick=add,Modifier.heightIn(min=52.dp)) {
            Icon(Icons.Rounded.Add,null); Text(if(album)"添加专辑" else "添加演出",Modifier.padding(start=8.dp))
        }
    }
}
