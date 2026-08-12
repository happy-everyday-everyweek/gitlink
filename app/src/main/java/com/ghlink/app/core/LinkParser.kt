package com.ghlink.app.core

/**
 * 从文本中提取 GitHub 链接并分类。
 */
object LinkParser {

    sealed class LinkType {
        /** 直接的下载链接，例如 releases/download/tag/file.apk 或 raw 文件 */
        data class DirectDownload(
            val url: String,
            val fileName: String,
            val owner: String? = null,
            val repo: String? = null,
            val tag: String? = null
        ) : LinkType()

        /** 仓库主页 / release 页面，需要查询 API 找资产 */
        data class ReleasePage(
            val owner: String,
            val repo: String,
            val tag: String?,   // 指定 tag，null 表示最新版
            val url: String
        ) : LinkType()

        data class RawFile(val owner: String, val repo: String, val path: String, val ref: String, val url: String) : LinkType()

        data class Unknown(val text: String) : LinkType()
    }

    private val urlRegex = Regex(
        "(?i)https?://[\\w.-]*github[\\w.-]*\\.[^\\s\"'<>()\\[\\]{}]*"
    )

    /** 从剪贴板文本中提取第一个 GitHub 链接 */
    fun extractFromText(text: String): String? {
        val m = urlRegex.find(text) ?: return null
        var url = m.value.trimEnd('.', ',', ';', '!', '?')
        // 去掉尾随的右括号（如果开头有左括号）
        while (url.endsWith(")") && url.count { it == '(' } < url.count { it == ')' }) {
            url = url.dropLast(1)
        }
        return url
    }

    fun classify(url: String): LinkType {
        val u = url.trim()
        if (u.isEmpty()) return LinkType.Unknown(u)

        fun ownerRepo(hostPart: String): Triple<String, String, String>? {
            // hostPart like "github.com/owner/repo/rest"
            val parts = hostPart.split("/").filter { it.isNotBlank() }
            if (parts.size < 3) return null
            return Triple(parts[1], parts[2], parts.drop(3).joinToString("/"))
        }

        // 解析 https://host/owner/repo/...
        val parsed = runCatching { java.net.URI(u) }.getOrNull()
        val host = parsed?.host?.lowercase() ?: u.substringAfter("//").substringBefore("/").lowercase()

        val path = parsed?.path ?: ""
        val segs = path.split("/").filter { it.isNotBlank() }

        return when {
            host.contains("raw.githubusercontent.com") -> {
                // raw/owner/repo/ref/path...
                if (segs.size >= 4) {
                    LinkType.RawFile(
                        owner = segs[0], repo = segs[1],
                        ref = segs[2], path = segs.drop(3).joinToString("/"),
                        url = u
                    )
                } else LinkType.Unknown(u)
            }
            host == "github.com" || host.endsWith(".github.com") -> {
                if (segs.size < 2) return LinkType.Unknown(u)
                val owner = segs[0]
                val repo = segs[1]
                val rest = segs.drop(2).joinToString("/")

                val dlMatch = Regex("releases/download/([^/]+)/(.+)$").find(rest)
                if (dlMatch != null) {
                    val fileName = dlMatch.groupValues[2].substringAfterLast('/')
                    return LinkType.DirectDownload(
                        url = u,
                        fileName = fileName,
                        owner = owner,
                        repo = repo,
                        tag = dlMatch.groupValues[1]
                    )
                }
                val tagMatch = Regex("releases/tag/(.+)$").find(rest)
                if (tagMatch != null) {
                    return LinkType.ReleasePage(owner, repo, tagMatch.groupValues[1], u)
                }
                if (rest.startsWith("releases") || rest.isEmpty()) {
                    // releases/latest 或仓库主页
                    return LinkType.ReleasePage(owner, repo, null, u)
                }
                LinkType.Unknown(u)
            }
            host == "api.github.com" -> {
                // /repos/owner/repo/releases/tags/tag
                val m = Regex("repos/([^/]+)/([^/]+)/releases/tags/(.+)$").find(path)
                if (m != null) LinkType.ReleasePage(m.groupValues[1], m.groupValues[2], m.groupValues[3], u)
                else LinkType.Unknown(u)
            }
            else -> LinkType.Unknown(u)
        }
    }
}