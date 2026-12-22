package com.hurleywong.liverecord

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime

@Composable fun Group(name: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape=shape,modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Title(name)
            content()
        }
    }
}

@Composable fun Choices(options:List<String>, selected:String, pick:(String)->Unit) {
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        options.forEach { s -> FilterChip(selected==s,{pick(s)},{Text(s)}) }
    }
}

@Composable private fun Field(label:String,value:String,multi:Boolean=false,amount:Boolean=false,set:(String)->Unit) {
    OutlinedTextField(value,set,Modifier.fillMaxWidth(),label={Text(label)},singleLine=!multi,
        minLines=if(multi)3 else 1,shape=RoundedCornerShape(12.dp),
        keyboardOptions=KeyboardOptions(keyboardType=if(amount)KeyboardType.Decimal else KeyboardType.Text),
        isError=amount && value.isNotEmpty() && !validPrice(value) && !value.endsWith("."))
}

@Composable fun Editor(vm:Journal,back:()->Unit) {
    val e = vm.draft ?: return
    if(vm.importOpen) ImportDialog(vm,e)
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(vm::pick) }
    val album = e.album
    val date = e.date?.toLocalDate() ?: LocalDate.now()
    val time = e.date?.toLocalTime() ?: LocalTime.MIDNIGHT
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick=back){Text("取消")}
            Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                Title((if(e.id==0L)"添加" else "编辑") + if(album)"专辑" else "演出")
            }
            Button(onClick=vm::save,enabled=!vm.busy){Text("保存")}
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)) {
            FilledTonalButton({vm.importOpen=true},Modifier.fillMaxWidth().heightIn(min=48.dp)) {
                Icon(Icons.Rounded.Link,null)
                Text("导入链接",Modifier.padding(start=8.dp))
            }
            Group(if(album)"专辑信息" else "演出信息") {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Cover(vm,e,Modifier.size(78.dp,if(album)78.dp else 100.dp).clickable{pick.launch("image/*")},true)
                    Column(Modifier.padding(start=10.dp)) {
                        TextButton({pick.launch("image/*")}) {Text(if(album)"选择封面" else "选择海报")}
                        if(vm.newImage!=null || (e.hasImage && !vm.removePhoto))
                            TextButton({vm.newImage=null;vm.removePhoto=true}){Text("移除图片")}
                    }
                }
                Field(if(album)"专辑名称 *" else "演出名称 *",e.title){ vm.draft=e.copy(title=it) }
                if(album) Field("艺术家 *",e.artist){vm.draft=e.copy(artist=it)}
                else {
                    Field("城市 *",e.city){vm.draft=e.copy(city=it)}
                    Field("场馆",e.venue){vm.draft=e.copy(venue=it)}
                    Field("演员 / 阵容",e.artist){vm.draft=e.copy(artist=it)}
                }
                Muted(if(album)"发行日期" else "演出时间")
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({
                        DatePickerDialog(ctx,{_,y,m,d->vm.draft=e.copy(date=LocalDate.of(y,m+1,d).atTime(time))},
                            date.year,date.monthValue-1,date.dayOfMonth).show()
                    }) {Text(e.date?.toLocalDate()?.toString()?:"选择日期")}
                    if(!album) OutlinedButton({
                        TimePickerDialog(ctx,{_,h,m->vm.draft=e.copy(date=date.atTime(h,m))},time.hour,time.minute,true).show()
                    }) {Text(time.toString().take(5))}
                    else if(e.date!=null) TextButton({vm.draft=e.copy(date=null)}){Text("清除日期")}
                }
                Choices(statuses(album),e.status){vm.draft=e.copy(status=it)}
            }
            if(!album) Group("演出类型") {
                Choices(categories,e.category){vm.draft=e.copy(category=it)}
            } else Group("曲目") {
                Field("每行一首",e.tracks,multi=true){vm.draft=e.copy(tracks=it)}
            }
            Group(if(album)"购买信息" else "票务信息") {
                if(!album) {
                    Field("座位号",e.seat){vm.draft=e.copy(seat=it)}
                    Field("售卖票价（元）",e.face,amount=true){vm.draft=e.copy(face=it)}
                }
                Field("实付金额（元）",e.price,amount=true){vm.draft=e.copy(price=it)}
                if(!album) Field("其他费用（元）",e.extra,amount=true){vm.draft=e.copy(extra=it)}
            }
            Group("我的评分") {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    (1..5).forEach { n ->
                        IconButton({vm.draft=e.copy(rating=if(e.rating==n)0 else n)}) {
                            Icon(if(n<=e.rating) Icons.Rounded.Star else Icons.Rounded.StarBorder,"$n 星",
                                tint=if(n<=e.rating) ColorStar else colors.outline)
                        }
                    }
                }
                Field("备注",e.notes,multi=true){vm.draft=e.copy(notes=it)}
            }
        }
    }
}
val ColorStar = androidx.compose.ui.graphics.Color(0xFFDE8626)
