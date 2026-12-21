package com.hurleywong.liverecord

import android.app.Activity
import android.app.Instrumentation
import android.net.Uri
import android.os.Bundle
import java.io.File

class LibraryChecks : Instrumentation() {
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }

    override fun onStart() {
        val ctx = targetContext
        val name = "checks.sqlite"
        val file = File.createTempFile("test",".sqlite",ctx.cacheDir)
        val db = Library(ctx,name)
        val result = runCatching {
            val bytes = ByteArray(2500000) { (it%253).toByte() }
            val live = Entry(false,title="演出",city="上海",artist="乐队",price="12.35",extra="4",rating=4)
            val id = db.save(live,bytes)
            val album = Entry(true,title="唱片",artist="乐队",tracks="A\nB",notes="测试")
            db.save(album,null)
            db.close()
            val saved = db.all().single { !it.album }
            check(saved.id==id && saved.artist==live.artist && saved.date==live.date)
            check(db.image(saved)!!.contentEquals(bytes))
            db.save(saved.copy(city="杭州"),null)
            db.exportTo(Uri.fromFile(file))
            db.all().forEach { db.delete(it) }
            check(db.all().isEmpty())
            check(db.merge(Uri.fromFile(file))==2)
            check(db.merge(Uri.fromFile(file))==0)
            val restored = db.all().single { !it.album }
            check(restored.city=="杭州" && restored.spent.toPlainString()=="16.35")
            check(db.image(restored)!!.contentEquals(bytes))
            check(db.all().single { it.album }.tracks == album.tracks)
            check(makeCard(ctx,restored,null).action == android.content.Intent.ACTION_CHOOSER)
            db.save(album,null)
            db.exportTo(Uri.fromFile(file))
            db.all().filter { it.album }.forEach { db.delete(it) }
            check(db.merge(Uri.fromFile(file))==2)
            check(db.merge(Uri.fromFile(file))==0)
            file.writeText("invalid")
            check(runCatching { db.merge(Uri.fromFile(file)) }.isFailure)
            check(db.all().size==3)
        }
        db.close()
        ctx.deleteDatabase(name)
        file.delete()
        finish(if(result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,Bundle().apply {
            putString("stream",result.exceptionOrNull()?.stackTraceToString() ?: "Library checks passed")
        })
    }
}
