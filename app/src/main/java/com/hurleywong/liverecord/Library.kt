package com.hurleywong.liverecord

import android.content.ContentValues
import androidx.core.database.sqlite.transaction
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class Library(private val context: Context, name: String = "liverecord.sqlite") : SQLiteOpenHelper(context, name, null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE records(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL,
            city TEXT NOT NULL, date TEXT NOT NULL, category TEXT NOT NULL, status TEXT NOT NULL,
            venue TEXT, cast TEXT, poster BLOB, rating INTEGER DEFAULT 0, ticket_price REAL,
            actual_price REAL, other_cost REAL, seat_number TEXT, notes TEXT)""")
        db.execSQL("""CREATE TABLE albums(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL,
            artist TEXT NOT NULL, status TEXT NOT NULL, cover BLOB, release_date TEXT, price REAL,
            rating INTEGER DEFAULT 0, tracks TEXT NOT NULL, notes TEXT,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)""")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = error("Unsupported schema")

    @Synchronized fun all(db: SQLiteDatabase = readableDatabase): List<Entry> = buildList {
        for (album in listOf(false, true)) {
            val model = Entry(album)
            val cols = if (album) "name,artist,release_date,price,tracks" else
                "title,[cast],city,venue,date,category,ticket_price,actual_price,other_cost,seat_number"
            db.rawQuery("SELECT id,status,rating,notes,length(${model.photo}),$cols FROM ${model.table} ORDER BY id DESC", null).use { c ->
                while (c.moveToNext()) {
                    fun str(k: String) = c.getString(c.getColumnIndexOrThrow(k)).orEmpty()
                    fun amount(k: String) = str(k).toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString().orEmpty()
                    val date = str(if (album) "release_date" else "date").takeIf { it.isNotEmpty() }
                        ?.let { LocalDateTime.ofInstant(Instant.parse(it), ZoneId.systemDefault()) }
                    require(album || date != null)
                    val e = Entry(album, c.getLong(0), title = str(if (album) "name" else "title"),
                        artist = str(if (album) "artist" else "cast"), date = date, status = str("status"),
                        notes = str("notes"), rating = c.getInt(2).coerceIn(0,5), hasImage = c.getInt(4) > 0,
                        price = amount(if (album) "price" else "actual_price"))
                    add(if (album) e.copy(tracks = str("tracks"), category = "") else
                        e.copy(city = str("city"), venue = str("venue"), category = str("category"),
                            face = amount("ticket_price"), extra = amount("other_cost"), seat = str("seat_number")))
                }
            }
        }
    }

    // Read large iOS poster blobs in pieces smaller than Android's CursorWindow.
    @Synchronized fun image(e: Entry, db: SQLiteDatabase = readableDatabase): ByteArray? {
        if (!e.hasImage) return null
        val from = " FROM ${e.table} WHERE id=?"
        val args = arrayOf(e.id.toString())
        val size = db.rawQuery("SELECT length(${e.photo})$from", args).use {
            if (!it.moveToFirst()) return null
            it.getInt(0)
        }
        require(size in 1..24*1024*1024)
        val bytes = ByteArray(size)
        for (offset in 0 until size step 524288) {
            db.rawQuery("SELECT substr(${e.photo},${offset+1},524288)$from",args).use {
                check(it.moveToFirst())
                it.getBlob(0).copyInto(bytes, offset)
            }
        }
        return bytes
    }
    @Synchronized fun save(e: Entry, photo: ByteArray?, remove: Boolean = false): Long {
        val date = e.date?.atZone(ZoneId.systemDefault())?.toInstant()?.toString()
        val values = ContentValues().apply {
            put("status",e.status); put("rating",e.rating); put("notes",e.notes)
            if (photo != null || remove) put(e.photo, photo)
            if (e.album) {
                put("name",e.title); put("artist",e.artist); put("tracks",e.tracks)
                put("release_date",date); put("price",e.price.toDoubleOrNull())
            } else {
                put("title",e.title); put("cast",e.artist); put("city",e.city); put("date",date)
                put("venue",e.venue); put("category",e.category); put("seat_number",e.seat)
                put("ticket_price",e.face.toDoubleOrNull()); put("actual_price",e.price.toDoubleOrNull())
                put("other_cost",e.extra.toDoubleOrNull())
            }
        }
        if (e.id == 0L) return writableDatabase.insertOrThrow(e.table,null,values)
        check(writableDatabase.update(e.table,values,"id=?",arrayOf(e.id.toString())) == 1)
        return e.id
    }
    @Synchronized fun delete(e: Entry) {
        check(writableDatabase.delete(e.table,"id=?",arrayOf(e.id.toString())) == 1)
    }
    @Synchronized fun exportTo(uri: Uri) {
        val db = writableDatabase
        db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)",null).use { check(it.moveToFirst() && it.getInt(0)==0) }
        close()
        checkNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { output ->
            context.getDatabasePath(databaseName).inputStream().use { it.copyTo(output) }
        }
    }
    @Synchronized fun merge(uri: Uri): Int {
        val tmp = File.createTempFile("import", ".sqlite", context.cacheDir)
        try {
            checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                tmp.outputStream().use { input.copyTo(it) }
            }
            SQLiteDatabase.openDatabase(tmp.path,null,SQLiteDatabase.OPEN_READONLY).use { source ->
                val target = writableDatabase
                // Account for multiplicity and different pictures on otherwise identical tickets.
                fun fingerprint(item: Entry, image: ByteArray?): Pair<Entry,List<Byte>?> {
                    val hash = image?.let { java.security.MessageDigest.getInstance("SHA-256").digest(it).toList() }
                    return item.copy(id=0) to hash
                }
                val incoming = all(source)
                val candidates = incoming.map { it.copy(id=0) }.toSet()
                val known = all().filter { it.copy(id=0) in candidates }
                    .groupingBy { fingerprint(it,image(it)) }.eachCount().toMutableMap()
                var count = 0
                target.transaction {
                    for (e in incoming.asReversed()) {
                        val item = e.copy(id=0)
                        val photo = image(e,source)
                        val key = fingerprint(item,photo)
                        val matches = known[key] ?: 0
                        if (matches > 0) known[key] = matches-1
                        else {
                            save(item,photo)
                            count++
                        }
                    }
                }
                return count
            }
        } finally { SQLiteDatabase.deleteDatabase(tmp) }
    }
}
