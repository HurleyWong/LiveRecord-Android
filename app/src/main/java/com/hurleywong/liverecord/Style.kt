package com.hurleywong.liverecord

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

val Day = lightColorScheme(
    primary=Color(0xFF087FC8), onPrimary=Color.White, primaryContainer=Color(0xFFE2F2FF),
    onPrimaryContainer=Color(0xFF0876BF), secondary=Color(0xFF138CDB),
    secondaryContainer=Color(0xFFE6F4FF), onSecondaryContainer=Color(0xFF087FC8),
    background=Color(0xFFF0F2F5), onBackground=Color(0xFF12181D),
    surface=Color.White, surfaceContainer=Color.White, surfaceContainerHigh=Color.White,
    surfaceContainerHighest=Color(0xFFF1F3F6), onSurface=Color(0xFF11181F),
    surfaceVariant=Color(0xFFF0F3F6), onSurfaceVariant=Color(0xFF6C7986),
    outline=Color(0xFF8D9AA6), outlineVariant=Color(0xFFE3E8ED),error=Color(0xFFD84242)
)
val Night = darkColorScheme(
    primary=Color(0xFF67BAF6), onPrimary=Color(0xFF112738), primaryContainer=Color(0xFF25465F),
    onPrimaryContainer=Color(0xFF80C8FA),secondary=Color(0xFF6DBCF8),
    secondaryContainer=Color(0xFF25465F),onSecondaryContainer=Color(0xFF78C3FF),
    background=Color(0xFF0E1621), onBackground=Color(0xFFF2F6FB),
    surface=Color(0xFF17212B), surfaceContainer=Color(0xFF1B2937),surfaceContainerHigh=Color(0xFF222F3D),
    surfaceContainerHighest=Color(0xFF243446), onSurface=Color(0xFFF3F6FA),
    surfaceVariant=Color(0xFF233445), onSurfaceVariant=Color(0xFF9AABBD),
    outline=Color(0xFF879EB3), outlineVariant=Color(0xFF2B3B4D),error=Color(0xFFFF7E77)
)
val colors @Composable get() = MaterialTheme.colorScheme
val night @Composable get() = colors.surface.luminance() < .4f
val bubble = RoundedCornerShape(18.dp)
val sky = Brush.linearGradient(listOf(Color(0xFF45C5FF),Color(0xFF0982DB)))
val ColorStar = Color(0xFFF3AA25)
val tones = listOf(0xFF25A4EE,0xFF9A73EC,0xFF2EBB92,0xFFFF9153,0xFFE86992,0xFF5B85F5,0xFF22B4C5).map { Color(it) }

@Composable fun Tool(icon:ImageVector,label:String,tint:Color=LocalContentColor.current,action:()->Unit) {
    IconButton(onClick=action) { Icon(icon,label,tint=tint) }
}

@Composable fun SectionBar(title:String,icon:ImageVector,rotation:Float=0f,
                           actions:@Composable RowScope.()->Unit={}) {
    Row(Modifier.fillMaxWidth().heightIn(min=58.dp).padding(start=14.dp,end=5.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).background(sky,CircleShape),contentAlignment=Alignment.Center) {
            Icon(icon,null,Modifier.size(20.dp).rotate(rotation),tint=Color.White)
        }
        Text(title,Modifier.weight(1f).padding(start=10.dp),
            fontSize=21.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
        actions()
    }
}

@Composable fun Bar(title:String,back:(()->Unit)?=null,actions:@Composable RowScope.()->Unit={}) {
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(horizontal=6.dp),
        verticalAlignment=Alignment.CenterVertically) {
        if(back!=null) Tool(Icons.AutoMirrored.Rounded.ArrowBack,"返回",action=back)
        Text(title,Modifier.weight(1f).padding(start=if(back!=null) 5.dp else 12.dp),fontSize=20.sp,
            fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
        actions()
    }
}

@Composable fun Title(text:String,modifier:Modifier=Modifier) {
    Text(text,modifier,fontSize=16.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
}

@Composable fun Muted(text:String,modifier:Modifier=Modifier,lines:Int=1) {
    Text(text,modifier,color=colors.onSurfaceVariant,fontSize=13.sp,lineHeight=18.sp,
        maxLines=lines,overflow=TextOverflow.Ellipsis)
}

@Composable fun Confirm(title:String,message:String,confirm:String,cancel:()->Unit,accept:()->Unit) {
    AlertDialog(onDismissRequest=cancel,shape=bubble,containerColor=colors.surfaceContainerHigh,
        title={Title(title)},text={Text(message)},confirmButton={
            TextButton(onClick=accept){Text(confirm,color=if(confirm=="选择文件") colors.primary else colors.error)}
        },dismissButton={TextButton(onClick=cancel){Text("取消")}})
}

@Composable fun Block(label:String="",content:@Composable ColumnScope.()->Unit) {
    Surface(shape=bubble,modifier=Modifier.fillMaxWidth(),color=colors.surface) {
        Column(Modifier.padding(vertical=4.dp)) {
            if(label.isNotBlank()) Text(label,Modifier.padding(start=18.dp,top=10.dp,bottom=4.dp),
                color=colors.primary,fontSize=14.sp,fontWeight=FontWeight.SemiBold)
            content()
        }
    }
}

@Composable fun Line(indent:Int=16) {
    HorizontalDivider(Modifier.padding(start=indent.dp),thickness=.6.dp,color=colors.outlineVariant)
}

@Composable fun Glyph(icon:ImageVector,tone:Color,size:Dp=31.dp) {
    Box(Modifier.size(size).background(Brush.verticalGradient(listOf(
        lerp(tone,Color.White,.17f),tone)),RoundedCornerShape(28)),contentAlignment=Alignment.Center) {
        Icon(icon,null,Modifier.fillMaxSize(.68f),tint=Color.White)
    }
}

@Composable fun Cell(label:String,icon:ImageVector?=null,value:String="",tone:Color?=null,
                     action:(()->Unit)?=null) {
    Row(Modifier.fillMaxWidth().then(if(action==null) Modifier else Modifier.clickable(onClick=action))
        .heightIn(min=52.dp).padding(horizontal=16.dp,vertical=9.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        if(icon!=null) {
            if(tone!=null) Glyph(icon,tone)
            else Icon(icon,null,Modifier.size(23.dp),tint=colors.onSurfaceVariant)
        }
        if(value.isBlank()) Text(label,Modifier.weight(1f),color=if(action!=null && tone==null) colors.primary else colors.onSurface)
        else {
            Text(label,fontSize=15.sp)
            Spacer(Modifier.weight(1f))
            Text(value,color=if(action!=null) colors.primary else colors.onSurfaceVariant,fontSize=15.sp)
        }
        if(action!=null) Icon(Icons.Rounded.ChevronRight,null,Modifier.size(19.dp),tint=colors.outline)
    }
}

@Composable fun Cover(vm:Journal,e:Entry,modifier:Modifier,edit:Boolean=false,
                      shape:Shape=CircleShape,large:Boolean=false,fit:Boolean=false) {
    val photo = if(edit) vm.newImage else null
    val removed = edit && vm.removePhoto
    val bmp by produceState<ImageBitmap?>(null,e.id,e.album,vm.revision,photo,removed,large) {
        value=null
        if (!removed && (photo!=null || e.hasImage)) value=withContext(Dispatchers.IO) {
            runCatching { (photo ?: vm.db.image(e))?.let { decode(it,if(large)1600 else 512)?.asImageBitmap() } }.getOrNull()
        }
    }
    val tone=tones[(e.title.hashCode().and(Int.MAX_VALUE))%tones.size]
    val brush=Brush.linearGradient(listOf(lerp(tone,Color.White,.27f),tone,lerp(tone,Color.Black,.10f)))
    Box(modifier.clip(shape).then(if(fit) Modifier else Modifier.background(brush)),contentAlignment=Alignment.Center) {
        val art=bmp
        if(art!=null) Image(art,e.title,Modifier.fillMaxSize(),contentScale=if(fit)ContentScale.Fit else ContentScale.Crop)
        else if(edit) Icon(Icons.Rounded.AddAPhoto,"选择图片",Modifier.fillMaxSize(.42f),tint=Color.White)
        else {
            val icon=when {
                e.album -> Icons.Rounded.Album
                e.category=="话剧" || e.category=="音乐剧" -> Icons.Rounded.TheaterComedy
                e.category=="音乐节" -> Icons.Rounded.GraphicEq
                e.category=="音乐会" -> Icons.Rounded.Piano
                e.category=="展览" -> Icons.Rounded.Palette
                e.category=="Livehouse" -> Icons.Rounded.Headphones
                e.category=="脱口秀" -> Icons.Rounded.Mic
                else -> Icons.Rounded.MusicNote
            }
            Icon(icon,null,Modifier.fillMaxSize(.54f),tint=Color.White)
        }
    }
}

// Original ticket and vinyl illustrations, drawn at the current screen density.
@Composable fun Emblem(album:Boolean,size:Dp) {
    Canvas(Modifier.size(size)) {
        val u=this.size.width/120f
        scale(u,u,Offset.Zero) {
            if(album) {
                drawCircle(Color(0xFF144987),48f,Offset(60f,60f))
                for(i in 0..6) drawCircle(Color(0xFF3673AF),26f+i*3f,Offset(60f,60f),style=Stroke(1.1f))
                drawCircle(Color(0xFF51C4FF),22f,Offset(60f,60f))
                drawCircle(Color.White,6f,Offset(60f,60f))
                drawArc(Color.White.copy(.42f),200f,45f,false,Offset(21f,21f),Size(78f,78f),style=Stroke(9f))
            } else {
                rotate(12f,Offset(60f,60f)) {
                    drawRoundRect(Color(0xFF9CE4FF),Offset(13f,24f),Size(96f,62f),CornerRadius(12f))
                }
                rotate(-15f,Offset(60f,60f)) {
                    val ticket=Path().apply {
                        moveTo(22f,32f);lineTo(98f,32f);quadraticTo(110f,32f,110f,44f);lineTo(110f,55f)
                        cubicTo(99f,56f,99f,70f,110f,71f);lineTo(110f,82f);quadraticTo(110f,94f,98f,94f)
                        lineTo(22f,94f);quadraticTo(10f,94f,10f,82f);lineTo(10f,71f)
                        cubicTo(21f,70f,21f,56f,10f,55f);lineTo(10f,44f);quadraticTo(10f,32f,22f,32f)
                    }
                    drawPath(ticket,Brush.linearGradient(listOf(Color(0xFF37C4FF),Color(0xFF0873D5)),Offset(27f,32f),Offset(69f,100f)))
                    repeat(7) { i->drawCircle(Color.White.copy(.75f),1.8f,Offset(80f,39f+i*8f)) }
                    listOf(10f,24f,37f,19f,27f,9f).forEachIndexed { i,h->
                        drawLine(Color.White,Offset(29f+7*i,63-h/2),Offset(29f+7*i,63+h/2),4f,StrokeCap.Round)
                    }
                }
            }
        }
    }
}

@Composable fun MusicPaper(modifier:Modifier=Modifier) {
    val ink = if(night) Color(0xFF7BACCD).copy(.13f) else Color(0xFF5699B7).copy(.17f)
    val bg = if(night) listOf(Color(0xFF11212D),Color(0xFF132B35)) else listOf(Color(0xFFDDEEFF),Color(0xFFD6F3E9))
    Canvas(modifier.clipToBounds().background(Brush.linearGradient(bg))) {
        val step=66.dp.toPx()
        val p=1.35.dp.toPx()
        for(y in 0..(size.height/step).toInt()+1) for(x in 0..(size.width/step).toInt()+1) {
            val c=Offset(x*step+(y%2)*step/2,y*step)
            val r=step*.135f
            rotate(if((x+y)%2==0) 20f else -24f,c) {
                when((x+3*y)%4) {
                    0 -> {
                        drawCircle(ink,r,c,style=Stroke(p))
                        drawCircle(ink,r*.32f,c,style=Stroke(p))
                    }
                    1 -> {
                        drawCircle(ink,r*.45f,c+Offset(-r*.5f,r*.65f),style=Stroke(p))
                        drawLine(ink,c+Offset(0f,r*.69f),c+Offset(0f,-r),p)
                        drawLine(ink,c+Offset(0f,-r),c+Offset(r*.8f,-r*.7f),p)
                    }
                    2 -> for(i in -2..2) {
                        val h=r*(1f-kotlin.math.abs(i)*.35f)
                        drawLine(ink,c+Offset(i*r*.5f,h),c+Offset(i*r*.5f,-h),p,StrokeCap.Round)
                    }
                    else -> {
                        drawRoundRect(ink,c-Offset(r,r*.7f),Size(2*r,1.4f*r),CornerRadius(3.dp.toPx()),style=Stroke(p))
                        drawLine(ink,c+Offset(r*.32f,-r*.65f),c+Offset(r*.32f,r*.65f),p)
                    }
                }
            }
            drawCircle(ink,p,c+Offset(step*.39f,step*.23f))
        }
    }
}
