package com.hurleywong.liverecord

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hurleywong.liverecord.picker.NumberPicker
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// Stored with the editor so resizing the window never commits or resets a pending choice.
class DateChoice(entry: Entry) {
    val album = entry.album
    var pending by mutableStateOf(entry.date ?: LocalDate.now().atStartOfDay())
    var calendar by mutableStateOf(album)
}

private val shortDay = DateTimeFormatter.ofPattern("M月d日 E",Locale.CHINA)
private val fullDay = DateTimeFormatter.ofPattern("yyyy年M月d日",Locale.CHINA)
private val clock = DateTimeFormatter.ofPattern("HH:mm",Locale.CHINA)
private val origin = LocalDate.of(1,1,1)
private fun LocalDate.index() = (toEpochDay()-origin.toEpochDay()).toInt()
private fun day(index: Int) = origin.plusDays(index.toLong())
private fun digits(i: Int) = i.toString().padStart(2,'0')

@Composable fun DateSheet(choice:DateChoice,cancel:()->Unit,done:(LocalDateTime)->Unit) {
    val moment=choice.pending
    val date=moment.toLocalDate()
    val title=when {
        choice.album -> "发行日期"
        choice.calendar -> "演出日期"
        else -> "演出时间"
    }
    val focus=LocalFocusManager.current
    LaunchedEffect(Unit){focus.clearFocus()}
    Dialog(onDismissRequest=cancel,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.BottomCenter) {
            val rows=if(maxHeight<435.dp)3 else 5
            val compact=maxHeight<305.dp
            Box(Modifier.fillMaxSize().clickable(interactionSource=null,indication=null,onClick=cancel))
            Surface(Modifier.widthIn(max=520.dp).fillMaxWidth().semantics { paneTitle=title },
                color=colors.surfaceContainerHigh,shape=RoundedCornerShape(topStart=24.dp,topEnd=24.dp),
                border=BorderStroke(1.dp,colors.outlineVariant)) {
                Column(Modifier.padding(horizontal=16.dp).padding(top=if(compact)0.dp else 10.dp,bottom=if(compact)8.dp else 18.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    if(!compact) Box(Modifier.size(36.dp,4.dp).background(colors.outlineVariant,CircleShape))
                    Row(Modifier.fillMaxWidth().heightIn(min=50.dp).padding(start=4.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(title,Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.SemiBold,letterSpacing=(-0.3).sp)
                        if(!choice.album) {
                            TextButton({choice.calendar=!choice.calendar},shape=pillShape) {
                                Text(if(choice.calendar)"返回时间" else "选择年月日",color=accentBlue,fontWeight=FontWeight.Medium)
                            }
                        }
                        Tool(Icons.Rounded.Close,"取消",colors.onSurfaceVariant,action=cancel)
                    }
                    key(choice.calendar,rows) {
                        Box(Modifier.fillMaxWidth().height((NumberPicker.DEFAULT_SIZE_PER_COUNT*rows).dp),
                            contentAlignment=Alignment.Center) {
                            Box(Modifier.fillMaxWidth().height(42.dp).background(colors.surfaceVariant,RoundedCornerShape(11.dp))
                                .border(0.8.dp,colors.outlineVariant,RoundedCornerShape(11.dp)))
                            Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically) {
                                if(choice.calendar) {
                                    Wheel("年",1,9999,date.year,rows,.4f,{"${it}年"}) {
                                        choice.pending=choice.pending.withYear(it)
                                    }
                                    Wheel("月",1,12,date.monthValue,rows,.3f,{"${it}月"},true) {
                                        choice.pending=choice.pending.withMonth(it)
                                    }
                                    Wheel("日",1,date.lengthOfMonth(),date.dayOfMonth,rows,.3f,{"${it}日"},true) {
                                        val value=choice.pending
                                        choice.pending=value.withDayOfMonth(it.coerceAtMost(value.toLocalDate().lengthOfMonth()))
                                    }
                                } else {
                                    val today=remember{LocalDate.now()}
                                    Wheel("日期",0,LocalDate.of(9999,12,31).index(),date.index(),rows,.56f,{
                                        val d=day(it)
                                        if(d==today)"今天" else shortDay.format(d)
                                    }) { choice.pending=day(it).atTime(choice.pending.toLocalTime()) }
                                    Wheel("小时",0,23,moment.hour,rows,.2f,::digits,true) {
                                        choice.pending=choice.pending.withHour(it)
                                    }
                                    Text(":",fontSize=18.sp,fontWeight=FontWeight.Bold)
                                    Wheel("分钟",0,59,moment.minute,rows,.2f,::digits,true) {
                                        choice.pending=choice.pending.withMinute(it)
                                    }
                                }
                            }
                        }
                    }
                    if(!compact) Spacer(Modifier.height(12.dp))
                    Button(onClick={
                        if(!choice.album && choice.calendar) choice.calendar=false
                        else done(choice.pending.withSecond(0).withNano(0))
                    },modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),shape=pillShape) {
                        Text(when {
                            choice.album -> "确定  "+fullDay.format(date)
                            choice.calendar -> "选择时间  "+fullDay.format(date)
                            else -> "确定  "+fullDay.format(date)+"  "+clock.format(moment)
                        },fontSize=15.5.sp,fontWeight=FontWeight.Medium,style=tnumStyle)
                    }
                }
            }
        }
    }
}

@Composable private fun RowScope.Wheel(
    label:String,min:Int,max:Int,selected:Int,rows:Int,weight:Float,
    format:(Int)->String,wrap:Boolean=false,onChange:(Int)->Unit
) {
    val ink=colors.onSurface.toArgb()
    val callback by rememberUpdatedState(onChange)
    AndroidView(modifier=Modifier.weight(weight).fillMaxHeight(),factory={ctx->
        NumberPicker(ctx,18).apply {
            contentDescription=label
            setItemCount(rows)
            setDrawDividers(false)
            setMinValue(min)
            setMaxValue(max)
            setValue(selected)
            setFormatter { format(it) }
            setOnValueChangedListener { _,_,value -> callback(value) }
        }
    },update={wheel->
        wheel.setTextColor(ink)
        if(wheel.maxValue!=max) wheel.setMaxValue(max)
        if(wrap) wheel.setAllItemsCount(max-min+1)
        wheel.setWrapSelectorWheel(wrap)
        if(wheel.value!=selected) wheel.setValue(selected)
    })
}
