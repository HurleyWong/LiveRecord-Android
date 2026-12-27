package com.hurleywong.liverecord

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable fun Collection(vm:Journal,list:List<Entry>,wide:Boolean,focus:Entry?,pickBatch:()->Unit,openMenu:()->Unit) {
    val album=vm.album
    val library=remember(vm.entries,album){vm.entries.filter{ it.album==album }}
    val focusManager=LocalFocusManager.current
    Column(Modifier.fillMaxSize()) {
        if(vm.searching) SearchBar(vm)
        else Top(vm,openMenu)
        if(library.isNotEmpty()) Filters(vm,library)
        Line(0)
        when {
            library.isEmpty() -> Welcome(vm,pickBatch)
            list.isEmpty() -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.SearchOff,null,Modifier.size(62.dp),tint=colors.outline)
                Spacer(Modifier.height(12.dp))
                Title("没有匹配的记录")
                TextButton({vm.filter="";vm.endSearch()}){Text("查看全部")}
            }
            else -> key(vm.tab,vm.wall,vm.filter,vm.query,vm.ascending) {
                val state=rememberLazyGridState()
                LaunchedEffect(state.isScrollInProgress) {
                    if(state.isScrollInProgress && vm.searching) focusManager.clearFocus()
                }
                LaunchedEffect(vm.selected) {
                    val index=list.indexOfFirst {it.id==vm.selected}
                    if(index>=0 && state.layoutInfo.visibleItemsInfo.none { it.index==index }) state.scrollToItem(index)
                }
                val albumWall=wide && album && vm.wall
                val inset=if(albumWall)8.dp else 0.dp
                val gap=if(albumWall)4.dp else 0.dp
                val columns=when {
                    albumWall -> GridCells.Adaptive(104.dp)
                    vm.wall -> GridCells.Adaptive(112.dp)
                    else -> GridCells.Fixed(1)
                }
                LazyVerticalGrid(columns,state=state,modifier=Modifier.weight(1f),
                    horizontalArrangement=Arrangement.spacedBy(gap),
                    verticalArrangement=Arrangement.spacedBy(gap),
                    contentPadding=PaddingValues(start=inset,end=inset,top=inset,bottom=if(vm.searching)18.dp else 100.dp)) {
                    items(list,key={it.id}) { e ->
                        val selected=e==focus
                        val tap={
                            focusManager.clearFocus()
                            vm.selected=e.id
                            vm.stats=false
                        }
                        when {
                            albumWall -> AlbumTile(vm,e,selected,tap)
                            vm.wall -> Tile(vm,e,selected,tap)
                            else -> ListItem(vm,e,selected,tap)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun Top(vm:Journal,openMenu:()->Unit) {
    SectionBar(if(vm.album)"我的专辑" else "我的票夹",
        if(vm.album) Icons.Rounded.Album else Icons.Rounded.ConfirmationNumber,
        rotation=if(vm.album)0f else -24f) {
        Tool(Icons.Rounded.Search,"搜索"){ vm.searching=true }
        Tool(Icons.Rounded.MoreVert,"更多",action=openMenu)
    }
}

@Composable fun Options(vm:Journal,modifier:Modifier,pickBatch:()->Unit,dismiss:()->Unit) {
    Surface(modifier.width(210.dp),shape=bubble,color=colors.surfaceContainerHigh,shadowElevation=8.dp) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical=6.dp)) {
            if(!vm.album) {
                DropdownMenuItem(text={Text("联网搜索演出")},
                    leadingIcon={Icon(Icons.Rounded.TravelExplore,null)},
                    onClick={dismiss();vm.openConcertSearch(posterOnly=false)})
                DropdownMenuItem(text={Text("批量识别历史截图")},
                    leadingIcon={Icon(Icons.Rounded.PhotoLibrary,null)},
                    onClick={dismiss();pickBatch()})
                HorizontalDivider(Modifier.padding(vertical=4.dp),thickness=.6.dp,color=colors.outlineVariant)
            }
            DropdownMenuItem(text={Text(if(vm.wall)"切换列表" else if(vm.album)"专辑墙" else "海报墙")},
                leadingIcon={Icon(if(vm.wall)Icons.AutoMirrored.Rounded.ViewList else Icons.Outlined.GridView,null)},
                onClick={dismiss();vm.toggleWall()})
            DropdownMenuItem(text={Text(if(vm.ascending)"日期从新到旧" else "日期从旧到新")},
                leadingIcon={Icon(if(vm.ascending)Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,null)},
                onClick={dismiss();vm.ascending=!vm.ascending})
            DropdownMenuItem(text={Text(if(vm.album)"专辑统计" else "演出统计")},
                leadingIcon={Icon(Icons.Outlined.BarChart,null)},onClick={dismiss();vm.stats=true})
        }
    }
}

@Composable private fun SearchBar(vm:Journal) {
    val requester=remember { FocusRequester() }
    Row(Modifier.fillMaxWidth().heightIn(min=58.dp).padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
        Tool(Icons.AutoMirrored.Rounded.ArrowBack,"退出搜索"){vm.endSearch()}
        BasicTextField(vm.query,{vm.query=it;vm.selected=null},
            Modifier.weight(1f).focusRequester(requester).background(colors.surfaceVariant,CircleShape)
                .padding(horizontal=16.dp,vertical=11.dp),
            singleLine=true,textStyle=TextStyle(color=colors.onSurface,fontSize=16.sp),
            cursorBrush=SolidColor(colors.primary),decorationBox={field->
                Box {
                    if(vm.query.isEmpty()) Muted(if(vm.album)"专辑、艺术家或曲目" else "演出、城市或演员")
                    field()
                }
            })
        if(vm.query.isNotBlank()) Tool(Icons.Rounded.Close,"清空搜索"){vm.query="";vm.selected=null}
        Spacer(Modifier.width(6.dp))
    }
    LaunchedEffect(Unit){ requester.requestFocus() }
}

@Composable private fun Filters(vm:Journal,all:List<Entry>) {
    val options=listOf("")+statuses(vm.album)
    val counts=remember(all){all.groupingBy { it.status }.eachCount()}
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=6.dp)) {
        val width=maxWidth/options.size
        val index=options.indexOf(vm.filter).coerceAtLeast(0)
        val start by animateDpAsState(width*index+width*.2f,label="filter")
        Row {
            options.forEach { option->
                val selected=vm.filter==option
                val count=if(option.isEmpty()) all.size else counts[option] ?: 0
                Row(Modifier.width(width).heightIn(min=46.dp).selectable(selected,role=Role.Tab) {
                    vm.filter=option;vm.selected=null
                },horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                    Text(option.ifEmpty{"全部"},fontWeight=FontWeight.SemiBold,
                        color=if(selected)colors.primary else colors.onSurfaceVariant,fontSize=14.sp)
                    if(count>0 && width>=76.dp) {
                        Spacer(Modifier.width(5.dp))
                        Box(Modifier.background(if(selected)colors.primary else colors.surfaceVariant,CircleShape)
                            .defaultMinSize(18.dp,18.dp).padding(horizontal=5.dp),contentAlignment=Alignment.Center) {
                            Text(if(count>99)"99+" else "$count",fontWeight=FontWeight.SemiBold,fontSize=11.sp,lineHeight=16.sp,
                                color=if(selected)colors.onPrimary else colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomStart).offset { IntOffset(start.roundToPx(),0) }.width(width*.6f).height(3.dp)
            .background(colors.primary,RoundedCornerShape(topStart=3.dp,topEnd=3.dp)))
    }
}

@Composable private fun ListItem(vm:Journal,e:Entry,selected:Boolean,tap:()->Unit) {
    val accent=when(e.status) {
        "已看","拥有" -> if(night)Color(0xFF60D6A0) else Color(0xFF16885A)
        "待看" -> colors.primary
        else -> colors.onSurfaceVariant
    }
    Row(Modifier.fillMaxWidth().background(if(selected)colors.primaryContainer else colors.surface)
        .selectable(selected,onClick=tap),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.width(14.dp),contentAlignment=Alignment.CenterStart) {
            if(selected && e.album) Spacer(Modifier.size(4.dp,40.dp).background(colors.primary,CircleShape))
        }
        Cover(vm,e,Modifier.size(56.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Column(Modifier.padding(end=14.dp,top=10.dp,bottom=10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Title(e.title,Modifier.weight(1f).padding(end=6.dp))
                    Muted(if(e.album)e.whenText else e.countdown())
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if(e.album)e.artist else e.location,fontSize=14.sp,color=colors.onSurfaceVariant,
                            maxLines=1,overflow=TextOverflow.Ellipsis)
                        if(!e.album) Muted(e.whenText.replace("-","/"))
                        else if(e.rating>0) Text("★".repeat(e.rating),color=ColorStar,fontSize=13.sp)
                        else if(e.tracks.isNotBlank()) Muted(e.tracks.replace("\n"," · "))
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(e.status,Modifier.background(accent.copy(.12f),CircleShape)
                        .padding(horizontal=9.dp,vertical=3.dp),fontSize=12.sp,lineHeight=16.sp,color=accent,fontWeight=FontWeight.Medium)
                }
            }
            Line(0)
        }
    }
}

// The entire sleeve and caption form the selection, keeping the artwork unobstructed.
@Composable private fun AlbumTile(vm:Journal,e:Entry,selected:Boolean,tap:()->Unit) {
    val fill by animateColorAsState(
        if(selected) (if(night) colors.primary else colors.onPrimaryContainer) else colors.surface,
        tween(150),label="album selection")
    val ink=if(selected) colors.onPrimary else colors.onSurface
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(fill)
        .selectable(selected,onClick=tap).padding(4.dp)) {
        Cover(vm,e,Modifier.fillMaxWidth().aspectRatio(1f),shape=RoundedCornerShape(11.dp))
        Column(Modifier.padding(start=5.dp,end=5.dp,top=6.dp,bottom=4.dp)) {
            Text(e.title,color=ink,fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold,
                maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(e.artist.ifBlank { e.whenText },color=if(selected)ink.copy(.93f) else colors.onSurfaceVariant,
                fontSize=12.sp,lineHeight=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable private fun Tile(vm:Journal,e:Entry,selected:Boolean,tap:()->Unit) {
    Box(Modifier.padding(1.dp).fillMaxWidth().aspectRatio(if(e.album)1f else .73f)
        .then(if(selected)Modifier.border(3.dp,colors.primary) else Modifier).clickable(onClick=tap)) {
        Cover(vm,e,Modifier.fillMaxSize(),shape=RectangleShape)
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(.74f))))
            .padding(start=9.dp,end=8.dp,top=30.dp,bottom=9.dp)) {
            Text(e.title,fontSize=14.sp,color=Color.White,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(if(e.album)e.artist else e.whenText.take(10),fontSize=12.sp,color=Color.White.copy(.9f),maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        if(selected) Icon(Icons.Rounded.CheckCircle,"当前选择",Modifier.align(Alignment.TopEnd).padding(7.dp)
            .background(colors.primary,CircleShape),tint=Color.White)
    }
}

@Composable private fun ColumnScope.Welcome(vm:Journal,pickBatch:()->Unit) {
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom=88.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        Emblem(vm.album,142.dp)
        Text(if(vm.album)"收藏第一张专辑" else "记录第一场演出",fontSize=21.sp,fontWeight=FontWeight.SemiBold)
        Spacer(Modifier.height(9.dp))
        Muted(if(vm.album)"保存曲目、封面和听后感" else "把演出票根和散场后的感想留在这里",lines=2)
        Spacer(Modifier.height(19.dp))
        if(!vm.album) {
            TextButton(onClick={vm.openConcertSearch(posterOnly=false)}) {
                Icon(Icons.Rounded.TravelExplore,null,Modifier.size(21.dp))
                Text("联网搜索演出与海报",Modifier.padding(start=7.dp),fontSize=15.sp)
            }
            TextButton(onClick=pickBatch) {
                Icon(Icons.Rounded.PhotoLibrary,null,Modifier.size(21.dp))
                Text("批量识别历史截图",Modifier.padding(start=7.dp),fontSize=15.sp)
            }
        }
        TextButton(onClick={vm.edit(Entry(vm.album));vm.importOpen=true}) {
            Icon(Icons.Rounded.Link,null,Modifier.size(21.dp))
            Text("从链接导入",Modifier.padding(start=7.dp),fontSize=15.sp)
        }
        TextButton({vm.edit(Entry(vm.album))}){Text(if(vm.album)"手动添加专辑" else "手动添加演出")}
    }
}
