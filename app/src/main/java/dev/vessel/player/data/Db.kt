package dev.vessel.player.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Resume positions. Playlists join this table in M3. */
class Db(context: Context) : SQLiteOpenHelper(context, "vessel.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE resume(uri TEXT PRIMARY KEY, pos INTEGER NOT NULL, dur INTEGER NOT NULL, updated INTEGER NOT NULL)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun position(uri: String): Long =
        readableDatabase.rawQuery("SELECT pos FROM resume WHERE uri=?", arrayOf(uri)).use {
            if (it.moveToFirst()) it.getLong(0) else 0L
        }

    fun save(uri: String, pos: Long, dur: Long) {
        val values = ContentValues().apply {
            put("uri", uri)
            put("pos", pos)
            put("dur", dur)
            put("updated", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("resume", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun clear(uri: String) {
        writableDatabase.delete("resume", "uri=?", arrayOf(uri))
    }
}
