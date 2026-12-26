package com.hurleywong.liverecord

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.*
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.resume

data class Preview(val label: String, val data: Parsed, val picture: ByteArray?, val screenshot:Boolean=false)

class OnlineImport(private val context: Context) {
    suspend fun load(source: Source,withImage:Boolean=true): Preview = withContext(Dispatchers.IO) {
        val parsed = when(source.platform) {
            Platform.APPLE -> optional { lookup(source) } ?: staticPage(source)
            Platform.SHOW -> optional { staticPage(source) } ?: rendered(source)
            Platform.DAMAI,Platform.MAOYAN,Platform.LIVELAB -> rendered(source,withImage)
            Platform.DOUBAN -> staticPage(source)
        } ?: throw IOException("No matching detail page")
        ensureActive()
        val image = optional {
            if (!withImage || !source.allowsImage(parsed.image)) return@optional null
            val bytes = fetch(parsed.image, 8*1024*1024,source)
            val bitmap = decode(bytes,1600) ?: return@optional null
            try {
                ByteArrayOutputStream().use {
                    if(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,it)) it.toByteArray() else null
                }
            } finally { bitmap.recycle() }
        }
        Preview(source.platform.label,parsed,image)
    }

    private inline fun <T> optional(action: () -> T): T? = try { action() }
        catch(e: CancellationException) { throw e }
        catch(_: Exception) { null }

    private suspend fun staticPage(source: Source): Parsed? =
        PageParser.read(source,fetch(source.page,5*1024*1024).toString(Charsets.UTF_8))

    private suspend fun lookup(source: Source): Parsed? {
        val url = "https://itunes.apple.com/lookup?id=${source.id}&entity=song&country=${source.country}&limit=200"
        return parseLookup(source,fetch(url,4*1024*1024).toString(Charsets.UTF_8))
    }

    internal fun parseLookup(source: Source, body: String): Parsed? {
        val results = JSONObject(body).getJSONArray("results")
        val rows = (0 until results.length()).map { results.getJSONObject(it) }
            .filter { it.optString("collectionId") == source.id }
        val album = rows.firstOrNull { it.optString("wrapperType")=="collection" } ?: return null
        val songs = rows.filter { it.optString("kind")=="song" }
            .sortedWith(compareBy({it.optInt("discNumber")},{it.optInt("trackNumber")}))
            .map { it.optString("trackName") }.filter(String::isNotBlank)
        return Parsed(album.getString("collectionName"),album.optString("artistName"),
            dateText=album.optString("releaseDate").take(10),tracks=songs,
            image=album.optString("artworkUrl100").replace("100x100bb","600x600bb"))
    }

    internal suspend fun findTrack(catalog:MusicCatalog,song:Song):String? = withContext(Dispatchers.IO) {
        for(query in listOf(song.query,song.title).distinct()) {
            val body=fetch(catalog.url(query),512*1024,referer=catalog.referer)
            catalog.match(song,body.toString(Charsets.UTF_8))?.let { return@withContext it }
        }
        null
    }

    private suspend fun fetch(address: String, max: Int, imageFor: Source? = null, referer:String? = null): ByteArray {
        var url = URL(address)
        repeat(4) {
            currentCoroutineContext().ensureActive()
            val connection = url.openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 6000
                connection.readTimeout = 8000
                connection.setRequestProperty("User-Agent","Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
                connection.setRequestProperty("Accept-Language","zh-CN,zh;q=0.9")
                (referer ?: imageFor?.page)?.let { connection.setRequestProperty("Referer",it) }
                when(connection.responseCode) {
                    in 301..308 -> {
                        val next = URL(url,connection.getHeaderField("Location") ?: throw IOException())
                        if (next.protocol!="https" || next.userInfo!=null || next.port !in listOf(-1,443) ||
                            (next.host != url.host && imageFor?.allowsImage(next.toString())!=true)) throw IOException()
                        url = next
                    }
                    200 -> {
                        if(connection.contentLengthLong>max) throw IOException()
                        return connection.inputStream.use { input ->
                            val out = ByteArrayOutputStream()
                            val buffer = ByteArray(16384)
                            while(true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buffer)
                                if(n<0) break
                                if(out.size()+n>max) throw IOException()
                                out.write(buffer,0,n)
                            }
                            out.toByteArray()
                        }
                    }
                    else -> throw IOException("HTTP ${connection.responseCode}")
                }
            } finally { connection.disconnect() }
        }
        throw IOException("Redirect limit")
    }

    // A disposable WebView renders ticket sites which provide only a JavaScript shell.
    // Never expose an Android bridge or load a caller-supplied URL.
    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun rendered(source: Source,withImage:Boolean=true): Parsed? = withContext(Dispatchers.Main) {
        val view = WebView(context.applicationContext)
        val host = URL(source.mobile).host
        val ticketPage = source.platform==Platform.MAOYAN || source.platform==Platform.LIVELAB
        var failed = false
        try {
            view.settings.apply {
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                javaScriptEnabled = true
                domStorageEnabled = true
                // Both sites insert the poster URL only once their lazy image finishes loading.
                loadsImagesAutomatically = ticketPage && withImage
            }
            view.webViewClient = object: WebViewClient() {
                override fun shouldInterceptRequest(v:WebView,req:WebResourceRequest):WebResourceResponse? {
                    val url=req.url
                    if (ticketPage && (url.scheme!="https" || url.port !in listOf(-1,443) ||
                            url.userInfo!=null || (req.requestHeaders["Accept"]?.startsWith("image/")==true &&
                                !source.allowsImage(url.toString())))) {
                        return WebResourceResponse("text/plain","UTF-8",null)
                    }
                    return null
                }
                override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean =
                    req.url.scheme!="https" || req.url.host!=host || req.url.port !in listOf(-1,443)
                override fun onReceivedError(v: WebView, req: WebResourceRequest, error: WebResourceError) {
                    if(req.isForMainFrame) failed=true
                }
                override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                    failed=true
                    return true
                }
            }
            view.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2200,View.MeasureSpec.EXACTLY))
            view.layout(0,0,1080,2200)
            view.loadUrl(source.mobile)
            var last: Parsed? = null
            var stable=0
            repeat(25) {
                delay(600)
                if(failed) return@withContext null
                val raw = suspendCancellableCoroutine<String?> { continuation ->
                    view.evaluateJavascript(if(ticketPage) TICKET else EXTRACT) { continuation.resume(it) }
                }
                if(raw.isNullOrEmpty() || raw=="null") return@repeat
                val result = withContext(Dispatchers.Default) parse@{
                    val fragment = JSONTokener(raw).nextValue() as? String ?: return@parse null
                    PageParser.read(source,fragment)
                } ?: return@repeat
                stable=if(result==last) stable+1 else 0
                if(stable>0 && result.dateText.isNotEmpty() && result.venue.isNotEmpty() &&
                    (!ticketPage || !withImage || result.image.isNotBlank() || stable>=5)) return@withContext result
                last=result
            }
            last
        } finally { view.destroy() }
    }

    private companion object {
        const val TICKET = """(function(){
          const head=document.querySelector('#projectInfo, #basic-info-wrap');
          if(!head) return null;
          const fields=document.querySelectorAll('.showTimeCon .show-time,.showAddressConDetail .left,.showAddressCon .left,.SingleArtistCardContainer .artistInfo,.roster-name');
          return [head,...Array.from(fields).slice(0,60)].map(n=>n.outerHTML.slice(0,22000)).join('').slice(0,140000);
        })()"""
        const val EXTRACT = """(function(){
          const q = '.title-container-title,.bui-show-title,.perform__title,.notice-overflow,.show-time,.bui-show-city-services-address-title,.bui-show-attention-card-title-desc,.dm-single-card-section-text,.pic-container-pic,.title,.time,.site-name,.name,.poster';
          const nodes = Array.from(document.querySelectorAll(q)).slice(0,60);
          if(!nodes.length) return null;
          return nodes.map(n=>{
            const copy=n.cloneNode(true);
            if(n.matches('.pic-container-pic,.poster')) {
              const el=n.querySelector('uni-image div')||n;
              copy.style.backgroundImage=getComputedStyle(el).backgroundImage;
            }
            return copy.outerHTML.slice(0,12000);
          }).join('').slice(0,180000);
        })()"""
    }
}
