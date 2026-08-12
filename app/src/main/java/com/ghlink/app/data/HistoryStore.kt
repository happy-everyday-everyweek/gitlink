package com.ghlink.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 一条下载记录（历史 / 收藏）。
 */
data class DownloadRecord(
    val id: Long,
    val url: String,
    val fileName: String,
    val size: Long,
    val timeMs: Long,
    val owner: String? = null,
    val repo: String? = null,
    val tag: String? = null,
    val savedPath: String = "",
    val success: Boolean = true,
    val favorite: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("url", url)
        .put("fileName", fileName)
        .put("size", size)
        .put("timeMs", timeMs)
        .put("owner", owner ?: JSONObject.NULL)
        .put("repo", repo ?: JSONObject.NULL)
        .put("tag", tag ?: JSONObject.NULL)
        .put("savedPath", savedPath)
        .put("success", success)
        .put("favorite", favorite)

    companion object {
        fun fromJson(o: JSONObject): DownloadRecord = DownloadRecord(
            id = o.optLong("id", System.currentTimeMillis()),
            url = o.optString("url"),
            fileName = o.optString("fileName"),
            size = o.optLong("size", 0),
            timeMs = o.optLong("timeMs", 0),
            owner = if (o.isNull("owner")) null else o.optString("owner"),
            repo = if (o.isNull("repo")) null else o.optString("repo"),
            tag = if (o.isNull("tag")) null else o.optString("tag"),
            savedPath = o.optString("savedPath"),
            success = o.optBoolean("success", true),
            favorite = o.optBoolean("favorite", false)
        )
    }
}

/**
 * 历史记录 / 收藏夹存储（SharedPreferences + JSON）。
 */
class HistoryStore(context: android.content.Context) {

    private val prefs =
        context.getSharedPreferences("gitlink_history", android.content.Context.MODE_PRIVATE)

    @Volatile
    private var cache: List<DownloadRecord>? = null

    fun load(): List<DownloadRecord> {
        cache?.let { return it }
        val raw = prefs.getString(KEY_LIST, "") ?: ""
        val list = if (raw.isBlank()) emptyList() else runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i -> DownloadRecord.fromJson(arr.getJSONObject(i)) }
        }.getOrDefault(emptyList())
        cache = list
        return list
    }

    fun add(record: DownloadRecord): List<DownloadRecord> {
        val cur = load().toMutableList()
        // 相同 url + tag 去重：移除旧的，新的放最前
        cur.removeAll { it.url == record.url && it.tag == record.tag }
        cur.add(0, record)
        persist(cur)
        return cur
    }

    fun toggleFavorite(id: Long): List<DownloadRecord> {
        val cur = load().map {
            if (it.id == id) it.copy(favorite = !it.favorite) else it
        }
        persist(cur)
        return cur
    }

    fun remove(id: Long): List<DownloadRecord> {
        val cur = load().filterNot { it.id == id }
        persist(cur)
        return cur
    }

    fun clear(): List<DownloadRecord> {
        persist(emptyList())
        return emptyList()
    }

    fun favorites(): List<DownloadRecord> = load().filter { it.favorite }

    private fun persist(list: List<DownloadRecord>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(KEY_LIST, arr.toString()).apply()
        cache = list
    }

    private companion object {
        const val KEY_LIST = "records"
    }
}