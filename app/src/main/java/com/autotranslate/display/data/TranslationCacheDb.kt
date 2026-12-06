package com.autotranslate.display.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Persistent SQLite translation cache to minimize network calls and improve instant replacement.
 */
class TranslationCacheDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_NAME (
                $COL_SOURCE TEXT PRIMARY KEY,
                $COL_TRANSLATED TEXT NOT NULL,
                $COL_ENGINE TEXT NOT NULL,
                $COL_UPDATED_AT INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_NAME")
        onCreate(db)
    }

    fun getBatch(sources: List<String>): Map<String, String> {
        if (sources.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        val db = readableDatabase
        // Chunk by 200 to stay well below SQLite's max variable limit (999)
        for (chunk in sources.chunked(200)) {
            val placeholders = chunk.joinToString(",") { "?" }
            db.rawQuery(
                "SELECT $COL_SOURCE, $COL_TRANSLATED FROM $TABLE_NAME WHERE $COL_SOURCE IN ($placeholders)",
                chunk.toTypedArray()
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    result[cursor.getString(0)] = cursor.getString(1)
                }
            }
        }
        return result
    }

    fun putBatch(entries: Map<String, String>, engineName: String) {
        if (entries.isEmpty()) return
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((src, dst) in entries) {
                if (src.isBlank() || dst.isBlank()) continue
                val cv = ContentValues().apply {
                    put(COL_SOURCE, src)
                    put(COL_TRANSLATED, dst)
                    put(COL_ENGINE, engineName)
                    put(COL_UPDATED_AT, now)
                }
                db.insertWithOnConflict(TABLE_NAME, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getCount(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_NAME", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    fun clearAll() {
        writableDatabase.delete(TABLE_NAME, null, null)
    }

    companion object {
        private const val DB_NAME = "translation_cache.db"
        private const val DB_VERSION = 1
        private const val TABLE_NAME = "translations"
        private const val COL_SOURCE = "source_text"
        private const val COL_TRANSLATED = "translated_text"
        private const val COL_ENGINE = "engine"
        private const val COL_UPDATED_AT = "updated_at"
    }
}
