package com.singboxtv.app.network

import android.content.Context
import com.singboxtv.app.model.AppConfig
import com.singboxtv.app.model.RouteEntry
import com.singboxtv.app.model.SingBoxConfig
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.max
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Загрузка удалённого списка адресов и преобразование в набор правил sing-box (format "source").
 *
 * Формат файла на сервере: текстовый список, по одному адресу на строку (домен, IPv4, IPv6 или CIDR).
 * Строки, начинающиеся с # или //, а также пустые — игнорируются.
 *
 * Результат записывается в filesDir/warp-list.json (PlainRuleSet, version 5), на который ссылается
 * route.rule_set приложения. Если список пуст — файл всё равно создаётся (пустой набор правил),
 * и маршрутизация остаётся прямой (final = direct).
 */
class RouteListLoader(private val context: Context) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    data class LoadResult(
        val entriesCount: Int,
        val domains: Int,
        val ipCidrs: Int,
        val path: String,
        val entries: List<RouteEntry>, // Добавлено для просмотра содержимого
        val isEmpty: Boolean // true если список пуст - это нормально, не ошибка
    )

    fun load(listUrl: String, filesDir: File): LoadResult {
        val text = downloadText(listUrl)
        val entries = parseEntries(text)

        val domains = entries.count { it is RouteEntry.Domain }
        val ipCidrs = entries.count { it is RouteEntry.IpCidr }
        val isEmpty = entries.isEmpty()

        // Собираем PlainRuleSet (source format) для sing-box.
        val rulesArray = JSONArray()
        val domainList = JSONArray()
        val ipList = JSONArray()
        entries.forEach { entry ->
            when (entry) {
                is RouteEntry.Domain -> domainList.put(entry.value)
                is RouteEntry.IpCidr -> ipList.put(entry.value)
            }
        }
        if (domainList.length() > 0) {
            rulesArray.put(JSONObject().put("domain", domainList))
        }
        if (ipList.length() > 0) {
            rulesArray.put(JSONObject().put("ip_cidr", ipList))
        }

        val ruleset = JSONObject()
        ruleset.put("version", 5)
        ruleset.put("rules", rulesArray)

        val rulesetFile = File(filesDir, AppConfig.RULESET_FILE_NAME)
        rulesetFile.writeText(ruleset.toString(2))

        return LoadResult(
            entriesCount = entries.size,
            domains = domains,
            ipCidrs = ipCidrs,
            path = rulesetFile.absolutePath,
            entries = entries,
            isEmpty = isEmpty
        )
    }

    private fun downloadText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", "SingBoxTV/1.0")
            .build()
        val response = httpClient.newCall(request).execute()
        if (!response.isSuccessful) {
            throw Exception("HTTP ${response.code}")
        }
        return response.body?.string() ?: ""
    }

    private fun parseEntries(text: String): List<RouteEntry> {
        return text.lines()
            .map { RouteEntry.parse(it) }
            .filterNotNull()
            .distinctBy { it.toString() }
    }

    /**
     * Создаёт пустой набор правил (список не загружен / пуст), чтобы маршрутизация оставалась прямой.
     */
    fun writeEmptyRuleset(filesDir: File): String {
        val ruleset = JSONObject().put("version", 5).put("rules", JSONArray())
        val rulesetFile = File(filesDir, AppConfig.RULESET_FILE_NAME)
        rulesetFile.writeText(ruleset.toString(2))
        return rulesetFile.absolutePath
    }

    companion object {
        // Минимальный интервал между обновлениями, чтобы не спамить сервер (15 минут).
        const val MIN_UPDATE_INTERVAL_MS: Long = 15 * 60 * 1000 // 15 минут в миллисекундах
    }
}
