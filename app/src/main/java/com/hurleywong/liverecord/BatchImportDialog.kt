package com.hurleywong.liverecord

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

internal data class ImportCandidate(
    val id: String = java.util.UUID.randomUUID().toString(),
    val data: Parsed,
    val picture: ByteArray? = null,
    val imageUrl: String = "",
    val sourceLabel: String = "截图识别",
    val tag: String = "",
    val duplicate: Boolean = false,
    val defaultSelected: Boolean = true
)

internal data class BatchImportState(
    val title: String,
    val items: List<ImportCandidate> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val running: Boolean = false,
    val enriching: Boolean = false,
    val saving: Boolean = false,
    val progressText: String = "",
    val error: String = "",
    val failedCount: Int = 0
)

@Composable
internal fun BatchImportScreen(vm: Journal, state: BatchImportState, close: () -> Unit) {
    val busy = state.running || state.enriching || state.saving
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        Bar(state.title, back = { if (!busy) close() }) {
            if (!busy && state.items.isNotEmpty() && state.items.any { it.picture == null && it.imageUrl.isBlank() }) {
                TextButton(vm::enrichBatchCandidates, shape = pillShape) { Text("匹配海报", color = accentBlue) }
            }
        }
        Line(0)
        Column(
            Modifier.weight(1f).background(colors.background).verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (busy) {
                Block {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(state.progressText.ifBlank { "正在处理…" })
                    }
                }
            }
            if (state.error.isNotBlank()) {
                Block {
                    Text(state.error, Modifier.padding(16.dp), color = colors.error)
                }
            }
            if (!state.running && state.items.isNotEmpty()) {
                Block {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "识别出 ${state.items.size} 场演出，已选 ${state.selectedIds.size} 场",
                            fontWeight = FontWeight.SemiBold
                        )
                        val note = buildString {
                            append("已自动标记疑似重复或已退款项。")
                            if (state.failedCount > 0) append("另有 ${state.failedCount} 张截图未识别出有效场次。")
                            if (!vm.visionConfig.active) append("如需更高准确度，可在设置中配置 AI 视觉识别。")
                        }
                        Muted(note, lines = 4)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton({
                                vm.selectBatchCandidates(
                                    state.items.filter { it.defaultSelected && !it.duplicate }.map { it.id }.toSet()
                                )
                            }, enabled = !busy) { Text("仅选新记录") }
                            TextButton({
                                vm.selectBatchCandidates(state.items.map { it.id }.toSet())
                            }, enabled = !busy) { Text("全选") }
                            TextButton({
                                vm.selectBatchCandidates(emptySet())
                            }, enabled = !busy) { Text("全不选") }
                            if (!vm.visionConfig.active) {
                                TextButton({ vm.visionDialogOpen = true }, enabled = !busy) { Text("AI 设置") }
                            }
                        }
                    }
                }
                Block("识别结果") {
                    state.items.forEachIndexed { index, item ->
                        val checked = item.id in state.selectedIds
                        val data = item.data
                        val thumb = remember(item.id, item.picture) {
                            item.picture?.let { decode(it, 240)?.asImageBitmap() }
                        }
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = !busy) {
                                vm.toggleBatchCandidate(item.id)
                            }.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            if (thumb != null) {
                                Image(
                                    thumb,
                                    "海报",
                                    Modifier.size(44.dp, 58.dp).clip(RoundedCornerShape(6.dp))
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(data.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                if (data.artist.isNotBlank()) Muted(data.artist, lines = 1)
                                val place = listOf(data.city, data.venue).filter(String::isNotBlank).joinToString(" · ")
                                if (place.isNotBlank()) Muted(place, lines = 2)
                                val details = buildList {
                                    if (data.dateText.isNotBlank()) add(data.dateText)
                                    if (data.seat.isNotBlank()) add(data.seat)
                                    if (data.paidPrice.isNotBlank()) add("实付 ¥${data.paidPrice}")
                                    else if (data.priceText.isNotBlank()) add("票价 ${data.priceText}")
                                }.joinToString("  ·  ")
                                if (details.isNotBlank()) Muted(details, lines = 2)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Badge(
                                        item.sourceLabel,
                                        fg = accentBlue,
                                        bg = accentBlue.copy(alpha = if (night) .16f else .10f)
                                    )
                                    if (data.status.isNotBlank()) Badge(data.status)
                                    if (item.tag.isNotBlank()) Badge(item.tag, fg = colors.error, bg = colors.error.copy(.12f))
                                    if (item.duplicate) Badge("票夹已有")
                                    if (data.city.isBlank()) Badge("缺城市（导入后可补填）", fg = colors.error, bg = colors.error.copy(.12f))
                                }
                            }
                        }
                        if (index < state.items.lastIndex) Line(14)
                    }
                }
            }
        }
        Line(0)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = close,
                enabled = !busy,
                shape = pillShape,
                border = BorderStroke(1.dp, colors.outlineVariant)
            ) { Text("取消", color = colors.onSurface) }
            Button(
                onClick = vm::saveSelectedBatch,
                enabled = !busy && state.selectedIds.isNotEmpty(),
                modifier = Modifier.weight(1f),
                shape = pillShape
            ) { Text("导入已选 (${state.selectedIds.size})") }
        }
    }
}
