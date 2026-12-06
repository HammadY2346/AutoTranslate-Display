package com.autotranslate.display.ipc

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.autotranslate.display.data.PrefsManager
import com.autotranslate.display.engine.TranslationRepository

/**
 * IPC ContentProvider allowing hooked apps (when visible) to request batch translations
 * and live status without needing the Foreground Service manually started.
 */
class TranslationContentProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context ?: return Bundle()
        val repo = TranslationRepository.getInstance(ctx)

        return when (method) {
            METHOD_TRANSLATE_BATCH -> {
                val texts = extras?.getStringArrayList(EXTRA_TEXTS) ?: arrayListOf()
                val translated = repo.translateBatch(texts)
                val keys = ArrayList<String>(translated.size)
                val values = ArrayList<String>(translated.size)
                for ((k, v) in translated) {
                    keys.add(k)
                    values.add(v)
                }
                Bundle().apply {
                    putStringArrayList(EXTRA_KEYS, keys)
                    putStringArrayList(EXTRA_VALUES, values)
                }
            }

            METHOD_GET_STATUS -> {
                val prefs = PrefsManager(ctx)
                Bundle().apply {
                    putBoolean("enabled", prefs.isEnabled)
                    putString("engine", prefs.engineType)
                    putInt("port", prefs.bridgePort)
                }
            }

            else -> Bundle()
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    companion object {
        const val AUTHORITY = "com.autotranslate.display.provider"
        const val METHOD_TRANSLATE_BATCH = "translate_batch"
        const val METHOD_GET_STATUS = "get_status"
        const val EXTRA_TEXTS = "texts"
        const val EXTRA_KEYS = "keys"
        const val EXTRA_VALUES = "values"
    }
}
