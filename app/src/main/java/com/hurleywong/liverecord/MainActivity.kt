package com.hurleywong.liverecord

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

class MainActivity : ComponentActivity() {
    private val vm by viewModels<Journal>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if(savedInstanceState==null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY==0)
            receiveImage(intent,initial=true)
        setContent {
            val dark=vm.theme==2 || (vm.theme==0 && isSystemInDarkTheme())
            SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).apply {
                    isAppearanceLightStatusBars=!dark
                    isAppearanceLightNavigationBars=!dark
                }
            }
            MaterialTheme(colorScheme=if(dark) Night else Day) {
                Surface(color=colors.surface) { Home(vm) }
            }
        }
    }

    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        receiveImage(intent)
    }

    private fun receiveImage(intent:Intent,initial:Boolean=false) {
        if(intent.action!=Intent.ACTION_SEND || intent.type?.startsWith("image/")!=true) return
        val uri=IntentCompat.getParcelableExtra(intent,Intent.EXTRA_STREAM,Uri::class.java)
            ?: intent.clipData?.takeIf { it.itemCount>0 }?.getItemAt(0)?.uri
        if(uri==null || uri.scheme!="content" || uri.authority==packageName+".share") {
            vm.notifyUser("请在添加演出时选择详情页截图")
            return
        }
        if(vm.draft!=null || vm.importOpen || vm.dateChoice!=null || vm.updates.screen!=null || (vm.busy && !initial)) {
            vm.notifyUser("请先完成当前操作，再分享演出截图")
            return
        }
        if(!initial) vm.switch(0)
        vm.edit(Entry(false))
        vm.readScreenshot(uri)
    }
}

@Composable private fun Home(vm:Journal) {
    var menu by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val items=remember(vm.entries,vm.tab,vm.query,vm.filter,vm.ascending) {
        vm.entries.filter { it.album==vm.album && it.matches(vm.query) && (vm.filter.isEmpty() || it.status==vm.filter) }
            .let { if(vm.ascending) it.sortedBy(Entry::date) else it.sortedByDescending(Entry::date) }
    }
    val current=items.find { it.id==vm.selected }
    fun back() {
        if(vm.busy) return
        when {
            menu -> menu=false
            vm.draft!=null -> discard=true
            vm.stats -> vm.stats=false
            vm.selected!=null -> vm.selected=null
            vm.searching -> vm.endSearch()
            else -> vm.switch(0)
        }
    }
    BackHandler(menu || vm.draft!=null || vm.selected!=null || vm.stats || vm.tab!=0 || vm.busy || vm.searching) { back() }
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        val wide=maxWidth>=660.dp
        val paneWidth=(maxWidth*.45f).coerceIn(314.dp,480.dp)
        val editing=vm.draft!=null
        val detail=current!=null || vm.stats
        val focus=current ?: items.firstOrNull()
        val showLeft=wide || (!editing && !detail)
        Row(Modifier.fillMaxSize()) {
            if(showLeft) {
                Box(if(wide) Modifier.width(paneWidth).fillMaxHeight().clipToBounds() else Modifier.fillMaxSize()) {
                    if(vm.tab==2) Settings(vm,wide)
                    else Collection(vm,items,wide,if(wide && !vm.stats && !editing) focus else null){menu=true}
                    if(!editing && !vm.searching) Dock(vm,Modifier.align(Alignment.BottomCenter))
                    if(editing) Surface(Modifier.fillMaxSize().clickable { back() },color=colors.background.copy(.55f)) {}
                }
            }
            if(wide || editing || detail) {
                if(wide) VerticalDivider(color=colors.outlineVariant)
                Box(Modifier.weight(1f)) {
                    when {
                        editing -> Editor(vm,::back)
                        vm.tab==2 -> About()
                        vm.stats -> Statistics(vm,::back)
                        focus!=null -> Details(vm,focus,wide,::back)
                        else -> IdlePane(vm.album)
                    }
                }
            }
        }
        if(menu) {
            // Keep this menu within the existing window when changing panes or tabs.
            Box(Modifier.fillMaxSize().background(Color.Black.copy(.10f))
                .clickable(interactionSource=null,indication=null,onClickLabel="关闭菜单"){menu=false})
            Box(if(wide) Modifier.width(paneWidth) else Modifier.fillMaxWidth()) {
                Options(vm,Modifier.align(Alignment.TopEnd).padding(top=48.dp,end=10.dp)){menu=false}
            }
        }
        if(vm.busy) Surface(Modifier.fillMaxSize().clickable {},color=colors.background.copy(.35f)) {
            Box(contentAlignment=Alignment.Center){CircularProgressIndicator()}
        }
    }
    if(vm.updates.screen!=null) UpdateDialog(vm.updates)
    else if(vm.clipboardEnabled && !vm.busy && !menu && !discard && vm.draft==null &&
        !vm.importOpen && vm.dateChoice==null) ClipboardImport(vm)
    if(discard) Confirm("放弃本次编辑？","未保存的内容将丢失。","放弃",{discard=false}) {
        vm.edit(null);discard=false
    }
}

@Composable private fun Dock(vm:Journal,modifier:Modifier) {
    val names=listOf("票夹","专辑","设置")
    val icons=listOf(Icons.Outlined.ConfirmationNumber,Icons.Outlined.Album,Icons.Outlined.Settings)
    val active=listOf(Icons.Rounded.ConfirmationNumber,Icons.Rounded.Album,Icons.Rounded.Settings)
    val glow=if(vm.tab==2) colors.background else colors.surface
    Box(modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,glow.copy(.94f)))),
        contentAlignment=Alignment.Center) {
        Row(Modifier.widthIn(max=440.dp).fillMaxWidth().padding(horizontal=16.dp,vertical=13.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            BoxWithConstraints(Modifier.weight(1f).height(66.dp).shadow(5.dp,CircleShape)
                .background(colors.surface.copy(.975f),CircleShape)
                .border(.6.dp,colors.outlineVariant.copy(.7f),CircleShape).padding(5.dp)) {
                val width=maxWidth/3
                val left by animateDpAsState(width*vm.tab,spring(stiffness=490f),label="tab")
                Box(Modifier.offset { IntOffset(left.roundToPx(),0) }.width(width).fillMaxHeight().background(colors.primaryContainer,CircleShape))
                Row(Modifier.fillMaxSize()) {
                    names.forEachIndexed { i,name ->
                        val selected=vm.tab==i
                        val tint by animateColorAsState(if(selected) colors.primary else colors.onSurfaceVariant,label="icon")
                        Column(Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                            .selectable(selected,role=Role.Tab){vm.switch(i)},
                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                            Icon(if(selected)active[i] else icons[i],null,Modifier.size(25.dp),tint=tint)
                            Text(name,color=tint,fontSize=11.sp,lineHeight=16.sp,fontWeight=FontWeight.Medium)
                        }
                    }
                }
            }
            AnimatedVisibility(vm.tab!=2,enter=scaleIn()+fadeIn(),exit=scaleOut()+fadeOut()) {
                Box(Modifier.size(58.dp).shadow(4.dp,CircleShape).background(sky,CircleShape).clip(CircleShape)
                    .clickable(role=Role.Button){vm.edit(Entry(vm.album))},contentAlignment=Alignment.Center) {
                    Icon(Icons.Rounded.Edit,if(vm.album)"添加专辑" else "添加演出",Modifier.size(26.dp),tint=Color.White)
                }
            }
        }
    }
}

@Composable private fun IdlePane(album:Boolean) {
    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
        MusicPaper(Modifier.fillMaxSize())
        Surface(shape=CircleShape,color=Color(0x660F405B)) {
            Text(if(album)"选择一张专辑查看详情" else "选择一场演出查看详情",
                Modifier.padding(horizontal=18.dp,vertical=8.dp),color=Color.White,fontSize=14.sp)
        }
    }
}
