package com.hurleywong.liverecord

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

val categories = listOf("无", "演唱会", "音乐节", "Livehouse", "话剧", "脱口秀", "展览", "音乐会", "音乐剧", "其他")
fun statuses(album: Boolean) = if (album) listOf("想要","拥有") else listOf("想看","待看","已看")
fun validPrice(s: String) = s.isBlank() || s.matches(Regex("""[0-9]{1,9}(\.[0-9]{1,2})?"""))

data class Entry(
    val album: Boolean, val id: Long = 0, val title: String = "",
    val city: String = "", val venue: String = "", val artist: String = "",
    val date: LocalDateTime? = if (album) null else LocalDate.now().atTime(19,30),
    val category: String = "演唱会", val status: String = statuses(album).first(),
    val rating: Int = 0, val face: String = "", val price: String = "", val extra: String = "",
    val seat: String = "", val tracks: String = "", val notes: String = "", val hasImage: Boolean = false
) {
    val table get() = if (album) "albums" else "records"
    val photo get() = if (album) "cover" else "poster"
    val location get() = listOf(city, venue).filter(String::isNotBlank).joinToString(" · ")
    val whenText get() = date?.let { if (album) it.toLocalDate().toString() else it.toString().replace('T',' ').take(16) }.orEmpty()
    fun countdown(today: LocalDate = LocalDate.now()): String {
        if (album || date == null) return ""
        val days = ChronoUnit.DAYS.between(today, date.toLocalDate())
        return when {
            days == 0L -> "今天"
            days > 0 -> "还有 ${days} 天"
            else -> "${-days} 天前"
        }
    }
    fun matches(query: String) = listOf(title, city, venue, artist, tracks, category, notes, whenText, seat)
        .any { it.contains(query.trim(), ignoreCase = true) }
    fun error(): String? = when {
        title.isBlank() -> "请填写名称"
        album && artist.isBlank() -> "请填写艺术家"
        !album && city.isBlank() -> "请填写城市"
        !listOf(face, price, extra).all(::validPrice) -> "金额须为非负数，最多两位小数、九位整数"
        else -> null
    }
    val spent get() = (price.toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO) +
        (extra.toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO)
}
