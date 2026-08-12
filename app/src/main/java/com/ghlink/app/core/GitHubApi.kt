package com.ghlink.app.core

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

data class ReleaseAsset(
    val name: String,
    val size: Long,
    val browserDownloadUrl: String
)

data class ReleaseInfo(
    val tag: String,
    val name: String,
    val assets: List<ReleaseAsset>
)

/**
 * 访问 GitHub 获取发布信息。
 *
 * 优先级：
 *  1. GitHub REST API（api.github.com，直连失败则走镜像转发）
 *  2. release 页面 HTML 解析（github.com/.../releases/tag/...，无需 API，天然绕过限流）
 */
class GitHubApi(private val client: OkHttpClient) {

    private val pageMirrors = listOf(
        "https://github.com",
        "https://ghproxy.net/https://github.com",
        "https://ghfast.top/https://github.com",
        "https://ghproxy.link/https://github.com"
    )

    // 镜像代理 API 的正确格式：镜像前缀 + 完整 api.github.com URL
    private val apiMirrors = listOf(
        "https://api.github.com",
        "https://ghproxy.net/https://api.github.com",
        "https://ghfast.top/https://api.github.com",
        "https://ghproxy.link/https://api.github.com"
    )

    private fun newClient(timeout: Long = 10): OkHttpClient =
        client.newBuilder()
            .connectTimeout(timeout, TimeUnit.SECONDS)
            .readTimeout(timeout, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

    suspend fun getRelease(owner: String, repo: String, tag: String?): ReleaseInfo? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val api = fetchFromApi(owner, repo, tag)
            if (api != null) return@withContext api
            fetchFromPage(owner, repo, tag)
        }

    // ---------- 方案 1：REST API ----------
    private fun fetchFromApi(owner: String, repo: String, tag: String?): ReleaseInfo? {
        val relPath = "repos/$owner/$repo/releases/" +
            if (tag.isNullOrBlank()) "latest" else "tags/${tag}"
        for (base in apiMirrors) {
            try {
                val req = Request.Builder()
                    .url("$base/$relPath")
                    .header("User-Agent", "GitLink/1.0 (Android)")
                    .header("Accept", "application/vnd.github+json")
                    .build()
                newClient(8).newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string() ?: return@use null
                    val parsed = parseApiJson(body)
                    if (parsed != null) return parsed
                }
            } catch (e: Exception) {
                // 尝试下一个
            }
        }
        return null
    }

    private fun parseApiJson(body: String): ReleaseInfo? {
        return try {
            val j = JSONObject(body)
            val assetsArr = j.optJSONArray("assets") ?: org.json.JSONArray()
            val assets = (0 until assetsArr.length()).map { i ->
                val a = assetsArr.getJSONObject(i)
                ReleaseAsset(
                    name = a.getString("name"),
                    size = a.optLong("size", 0L),
                    browserDownloadUrl = a.getString("browser_download_url")
                )
            }
            ReleaseInfo(
                tag = j.optString("tag_name", ""),
                name = j.optString("name", j.optString("tag_name", "")),
                assets = assets
            )
        } catch (e: Exception) {
            null
        }
    }

    // ---------- 方案 2：release 页面 HTML 解析 ----------
    /**
     * 新版 GitHub release 页面使用懒加载：资产列表不在页面 HTML 中，
     * 需要通过 /releases/expanded_assets/{tag} 端点单独获取。
     * 流程：① 抓 release 页面（或 /releases/latest 重定向）提取 tag
     *       ② 抓 expanded_assets/{tag} 提取资产列表
     */
    private fun fetchFromPage(owner: String, repo: String, tag: String?): ReleaseInfo? {
        // ① 确定 tag：直接请求 expanded_assets（tag 已知），否则先抓页面
        if (!tag.isNullOrBlank()) {
            val direct = fetchExpandedAssets(owner, repo, tag)
            if (direct != null) return direct
            return null
        }

        // ② tag 未知：访问 /releases/latest（会 302 到 releases/tag/xxx）或页面找 tag
        val pagePath = "releases/latest"
        for (mirror in pageMirrors) {
            try {
                val url = "$mirror/$owner/$repo/$pagePath"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                    .header("Accept", "text/html")
                    .build()
                newClient(10).newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val finalUrl = resp.request.url.toString()
                    val body = resp.body?.string() ?: return@use null
                    // 从最终 URL（重定向后）或页面内容提取 tag
                    val tagFromUrl = Regex("/releases/tag/([^/?#]+)").find(finalUrl)?.groupValues?.get(1)
                    val tagFromHtml = Regex("releases/tag/([^\"'?#]+)").find(body)?.groupValues?.get(1)
                    val resolvedTag = tagFromUrl ?: tagFromHtml ?: return@use null
                    return fetchExpandedAssets(owner, repo, resolvedTag)
                }
            } catch (e: Exception) {
                // 尝试下一个镜像
            }
        }
        return null
    }

    /** 抓取 expanded_assets 端点并解析资产列表 */
    private fun fetchExpandedAssets(owner: String, repo: String, tag: String): ReleaseInfo? {
        val relPath = "releases/expanded_assets/$tag"
        for (mirror in pageMirrors) {
            try {
                val url = "$mirror/$owner/$repo/$relPath"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                    .header("Accept", "text/html")
                    .build()
                newClient(10).newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string() ?: return@use null
                    val parsed = parseExpandedAssetsHtml(body, owner, repo, tag)
                    if (parsed != null) return parsed
                }
            } catch (e: Exception) {
                // 尝试下一个
            }
        }
        return null
    }

    /** 解析 expanded_assets 返回的资产列表 HTML */
    private fun parseExpandedAssetsHtml(html: String, owner: String, repo: String, tag: String): ReleaseInfo? {
        val assets = LinkedHashMap<String, ReleaseAsset>()
        val linkPattern = Pattern.compile(
            "href=\"([^\"]*?/releases/download/[^\"]+?)\"",
            Pattern.CASE_INSENSITIVE
        )
        val m = linkPattern.matcher(html)
        while (m.find()) {
            var href = m.group(1)
            // 兼容相对/绝对路径
            if (!href.startsWith("http")) {
                href = "https://github.com$href"
            }
            val fileName = href.substringAfterLast('/').let { java.net.URLDecoder.decode(it, "UTF-8") }
            if (fileName.isBlank()) continue
            assets[fileName] = ReleaseAsset(
                name = fileName,
                size = 0,
                browserDownloadUrl = href
            )
        }
        if (assets.isEmpty()) return null
        return ReleaseInfo(tag = tag, name = tag, assets = assets.values.toList())
    }
}