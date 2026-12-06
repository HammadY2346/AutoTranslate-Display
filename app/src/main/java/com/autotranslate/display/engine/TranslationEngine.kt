package com.autotranslate.display.engine

enum class EngineType(val prefValue: String) {
    GOOGLE_FREE("GOOGLE_FREE"),
    MLKIT_OFFLINE("MLKIT_OFFLINE"),
    CUSTOM_API("CUSTOM_API");

    companion object {
        fun fromPref(value: String?): EngineType {
            return entries.firstOrNull { it.prefValue == value } ?: GOOGLE_FREE
        }
    }
}

interface TranslationEngine {
    val type: EngineType
    fun translateBatch(texts: List<String>): Map<String, String>
}
