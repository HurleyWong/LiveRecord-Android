package com.hurleywong.liverecord

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import android.widget.Toast

// Use only the public location, never notes, seat numbers or the device's location.
internal fun mapTargets(e: Entry): List<Uri> {
    val city = e.city.trim()
    val venue = e.venue.trim()
    val query = listOf(city,venue).filter(String::isNotBlank).distinct().joinToString(" ")
    if(query.isEmpty()) return emptyList()
    val word = venue.ifBlank { city }
    val amap = "https://uri.amap.com/search".toUri().buildUpon()
        .appendQueryParameter("keyword", word)
        .appendQueryParameter("city",city)
        .appendQueryParameter("view","map")
        .appendQueryParameter("callnative","1").build()
    return listOf(
        ("geo:0,0?q="+Uri.encode(query)).toUri(),
        "androidamap://poi".toUri().buildUpon().appendQueryParameter("sourceApplication","LiveRecord")
            .appendQueryParameter("keywords",query).build(),
        "baidumap://map/place/search".toUri().buildUpon().appendQueryParameter("query",word)
            .appendQueryParameter("region",city).appendQueryParameter("src","LiveRecord").build(),
        "qqmap://map/search".toUri().buildUpon().appendQueryParameter("keyword",query).build(),
        amap
    )
}

fun openVenue(context: Context, e: Entry) {
    for (uri in mapTargets(e)) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW,uri))
            return
        } catch (_: ActivityNotFoundException) {
            // Android package visibility can hide a handler from a preflight query.
        } catch (_: SecurityException) {
            // A disabled or restricted app should not block the remaining choices.
        }
    }
    Toast.makeText(context,"请安装地图应用或浏览器后重试",Toast.LENGTH_SHORT).show()
}
