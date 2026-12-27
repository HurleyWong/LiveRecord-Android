package com.hurleywong.liverecord

import android.app.Application
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*

class Journal(app: Application) : AndroidViewModel(app) {
    val db = Library(app)
    internal val updates=AppUpdates(app,viewModelScope)
    private val prefs = app.getSharedPreferences("appearance",0)
    internal val clipboardLinks=ClipboardLinks(prefs)
    var clipboardEnabled by mutableStateOf(prefs.getBoolean("clipboardEnabled",true))
        private set

    fun toggleClipboard(enabled:Boolean) {
        clipboardEnabled=enabled
        prefs.edit().putBoolean("clipboardEnabled",enabled).apply()
    }

    internal fun addFromClipboard(item:ClipboardLink) {
        if(busy || draft!=null || importOpen || !clipboardEnabled) return
        switch(if(item.platform.album) 1 else 0)
        edit(Entry(item.platform.album))
        link=item.link
        importOpen=true
        if(!item.mini) parseLink()
    }

    var theme by mutableIntStateOf(prefs.getInt("theme",0))
    var tab by mutableIntStateOf(0)
    val album get() = tab == 1
    var wall by mutableStateOf(prefs.getBoolean("wall0", false))
    var ascending by mutableStateOf(false)
    var searching by mutableStateOf(false)
    fun endSearch() {
        searching = false
        query = ""
    }
    var query by mutableStateOf("")
    var filter by mutableStateOf("")
    var selected by mutableStateOf<Long?>(null)
    var entries by mutableStateOf(emptyList<Entry>())
    var dateChoice by mutableStateOf<DateChoice?>(null)
    var draft by mutableStateOf<Entry?>(null)
    var newImage by mutableStateOf<ByteArray?>(null)
    var removePhoto by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var revision by mutableIntStateOf(0)
    var stats by mutableStateOf(false)

    init { runJob { reload() } }

    fun appearance(i: Int) {
        theme = i
        prefs.edit().putInt("theme",i).apply()
    }
    fun toggleWall() {
        wall = !wall
        prefs.edit().putBoolean("wall$tab",wall).apply()
    }
    fun switch(i: Int) {
        if (busy || draft != null) return
        tab = i
        selected = null
        stats = false
        endSearch()
        filter = ""
        wall = prefs.getBoolean("wall$i",false)
    }
    var importOpen by mutableStateOf(false)
    var link by mutableStateOf("")
    var preview by mutableStateOf<Preview?>(null)
    var linkError by mutableStateOf("")
    var loadingLink by mutableStateOf(false)
    var readingScreenshot by mutableStateOf(false)
    var useOnlineImage by mutableStateOf(false)
    var importFace by mutableStateOf("")
    var priceOnly by mutableStateOf(false)
    private var linkJob: Job? = null
    private var priceFallback=false

    fun resetPreview() {
        preview=null
        if(priceFallback) priceOnly=false
        priceFallback=false
    }

    fun closeImport() {
        linkJob?.cancel()
        linkJob = null
        loadingLink = false
        readingScreenshot = false
        importOpen = false
        priceOnly = false
        importFace = ""
        link = ""
        resetPreview()
        linkError = ""
    }

    fun readScreenshot(uri:Uri) {
        val e=draft ?: return
        if(e.album || loadingLink || uri.scheme!="content") return
        val onlyPrice=priceOnly
        importOpen=true
        linkError=""
        loadingLink=true
        readingScreenshot=true
        linkJob=viewModelScope.launch {
            try {
                val (data,justPrice)=withContext(Dispatchers.IO) {
                    val bitmap=readBitmap(getApplication(),uri,2800)
                    try {
                        val text=TicketScreenshot.recognize(bitmap)
                        val event=if(onlyPrice) null else TicketText.parse(text,screenshot=true)
                        if(event!=null) event to false
                        else TicketText.parse(text,priceOnly=true,screenshot=true) to true
                    } finally { bitmap.recycle() }
                }
                if(data!=null) {
                    priceFallback=justPrice && !onlyPrice
                    priceOnly=justPrice
                    showPreview(Preview("截图识别",data,null,screenshot=true),e)
                } else linkError=if(onlyPrice) "没有识别到票价，请选择包含金额和 ¥ 或「元」的截图。"
                    else "没有识别到演出，请截取包含演出名称、日期、场馆和票价的详情区域，或粘贴详情文字。"
            } catch(e:CancellationException) {
                throw e
            } catch(_:SecurityException) {
                linkError="未获得这张截图的读取权限，请点「选择截图」重新选择。"
            } catch(_:Exception) {
                linkError="无法读取截图，请重选清晰的演出详情页截图。"
            } finally {
                if(isActive) {
                    readingScreenshot=false
                    loadingLink=false
                }
            }
        }
    }

    fun parseLink() {
        val e = draft ?: return
        if (loadingLink) return
        val source = Source.find(link,e.album)
        if (source == null) {
            if(!e.album) {
                val text=TicketText.parse(link,priceOnly)
                if(text!=null) {
                    showPreview(Preview(TicketText.platform(link)?.label ?: "演出文字",text,null),e)
                    return
                }
            }
            linkError = if(e.album) "请粘贴豆瓣 App 的专辑分享链接、豆瓣音乐详情页或 Apple Music 专辑链接。"
                else if(TicketText.platform(link)!=null) "微信短链无法直接解析。请打开小程序，截取演出详情页，再点「选择截图」。"
                else if(priceOnly) "请粘贴纷玩岛、猫眼网页链接或带有「票价」的文字。"
                else "请粘贴纷玩岛、猫眼、大麦或秀动的演出详情链接。短链接请先在浏览器中展开。"
            return
        }
        if(priceOnly && source.platform !in setOf(Platform.MAOYAN,Platform.LIVELAB)) {
            linkError="票价导入支持纷玩岛和猫眼。"
            return
        }
        linkError = ""
        loadingLink = true
        linkJob = viewModelScope.launch {
            try {
                val result = withTimeout(35000) { OnlineImport(getApplication()).load(source,withImage=!priceOnly) }
                showPreview(result,e)
            } catch (_: TimeoutCancellationException) {
                linkError = "访问超时，请检查网络后重试。"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                linkError = "未能读取${source.platform.label}详情。请检查网络和链接，若页面已下架或需要验证，请手动填写。"
            } finally {
                if (isActive) loadingLink = false
            }
        }
    }

    private fun showPreview(result:Preview,e:Entry) {
        if(priceOnly && result.data.priceText.isBlank()) {
            linkError="详情页没有可用票价，请手动填写。"
            return
        }
        importFace=if(e.face.isBlank() || priceOnly) result.data.singlePrice.orEmpty() else ""
        useOnlineImage = !priceOnly && newImage == null && (!e.hasImage || removePhoto)
        preview = result
    }

    fun applyPreview() {
        val item = preview ?: return
        val current = draft ?: return
        if(!validPrice(importFace) || (priceOnly && importFace.isBlank())) return
        draft = if(priceOnly) current.copy(face=importFace) else item.data.applyTo(current,importFace)
        if (useOnlineImage && item.picture != null) {
            newImage = item.picture
            removePhoto = false
        }
        closeImport()
    }

    fun edit(e: Entry?) {
        closeImport()
        dateChoice = null
        draft = e
        newImage = null
        removePhoto = false
    }
    fun notifyUser(message: String) = Toast.makeText(getApplication(),message,Toast.LENGTH_SHORT).show()
    private fun runJob(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { notifyUser("操作失败，请检查文件格式和存储空间") }
            finally { busy = false }
        }
    }
    private suspend fun reload() {
        entries = withContext(Dispatchers.IO) { db.all() }
        revision++
    }
    fun save() {
        val e = draft ?: return
        e.error()?.let { notifyUser(it); return }
        runJob {
            val key = withContext(Dispatchers.IO) {
                db.save(e.copy(title=e.title.trim(),city=e.city.trim(),artist=e.artist.trim()), newImage, removePhoto)
            }
            edit(null)
            stats = false
            selected = key
            filter = ""
            endSearch()
            reload()
        }
    }
    fun delete(e: Entry) = runJob {
        withContext(Dispatchers.IO) { db.delete(e) }
        selected = null
        reload()
    }
    fun pick(uri: Uri) = runJob {
        newImage = withContext(Dispatchers.IO) { readPicture(getApplication(),uri) }
        removePhoto = false
    }
    fun backup(uri: Uri) = runJob {
        withContext(Dispatchers.IO) { db.exportTo(uri) }
        notifyUser("备份已导出")
    }
    fun restore(uri: Uri) = runJob {
        val n = withContext(Dispatchers.IO) { db.merge(uri) }
        reload()
        notifyUser("已导入 $n 条，重复记录已跳过")
    }
    fun share(e: Entry) = runJob {
        val app = getApplication<Application>()
        val intent = withContext(Dispatchers.IO) { makeCard(app,e,db.image(e)) }
        app.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    override fun onCleared() { updates.close(); db.close() }
}
