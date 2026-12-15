package com.singboxtv.app.network

import org.json.JSONArray
import org.json.JSONObject

/**
 * Утилиты для JSON сериализации конфигурации sing-box.
 * Использует org.json для простоты и совместимости.
 */
object JsonUtils {

    fun toJsonPretty(map: Map<String, Any>): String {
        return JSONObject(map).toString(2)
    }

    fun toJson(map: Map<String, Any>): String {
        return JSONObject(map).toString()
    }

    fun toJsonArray(list: List<Any>): String {
        return JSONArray(list).toString()
    }
}