package com.ghlink.app.core

import android.os.Build

/**
 * 从 release 资产列表中选择最合适的一个。
 * 规则（按用户需求）：
 *  1. 如果有点 apk 文件 -> 直接选 apk（尽量匹配设备 ABI）
 *  2. 如果除了 Source code (zip/tar.gz) 之外，只有唯一一个其他文件 -> 下载那个
 *  3. 都不行 -> 返回 null，交给上层询问用户
 */
object AssetSelector {

    private val sourceExts = setOf("zip", "tar.gz", "gz", "tar", "bz2")

    /** 判断是否是 GitHub 自动生成的源码包 */
    fun isSourceCode(name: String): Boolean {
        val lower = name.lowercase()
        if (lower.startsWith("source code")) return true
        // 形如 owner-repo-tag.zip 的源码包
        return false
    }

    /** 判断文件是否是源码包（排除 Source code 后面的 .zip/.tar.gz 实体） */
    fun isSourceArchive(name: String): Boolean {
        val lower = name.lowercase()
        if (lower.startsWith("source code")) return true
        val ext = lower.substringAfterLast('.', "")
        if (ext !in setOf("zip", "gz", "tar", "bz2", "7z")) return false
        // 源码包通常是唯一 zip，这里保守处理：仅排除明确打上 Source code 标记的
        return lower.contains("source") || lower.contains("archive")
    }

    fun isApk(name: String): Boolean = name.lowercase().endsWith(".apk")

    private fun abiPriority(): List<String> {
        val abis = Build.SUPPORTED_ABIS.toList()
        return abis
    }

    /** 在 apk 列表中挑选最匹配当前设备 ABI 的 */
    private fun pickApk(assets: List<ReleaseAsset>): ReleaseAsset? {
        val apks = assets.filter { isApk(it.name) }
        if (apks.isEmpty()) return null
        val abis = abiPriority()
        // 优先精确匹配 ABI
        for (abi in abis) {
            val hit = apks.firstOrNull {
                it.name.lowercase().contains(abi, ignoreCase = true)
            } ?: continue
            return hit
        }
        // 其次 universal
        val universal = apks.firstOrNull {
            it.name.lowercase().contains("universal", ignoreCase = true) ||
                it.name.lowercase().contains("all", ignoreCase = true)
        }
        if (universal != null) return universal
        // 最后取体积最大的 apk
        return apks.maxByOrNull { it.size }
    }

    /**
     * 选择最优资产。
     * @return 选中的资产；null 表示无法自动选择，需要询问用户。
     */
    fun select(assets: List<ReleaseAsset>): ReleaseAsset? {
        if (assets.isEmpty()) return null

        // 规则 1: 优先 apk
        val apk = pickApk(assets)
        if (apk != null) return apk

        // 过滤源码包
        val nonSource = assets.filterNot { isSourceArchive(it.name) || isSourceCode(it.name) }
        if (nonSource.isEmpty()) return null

        // 规则 2: 除了两个源码代码文件之外，只有唯一一个其他文件 -> 下载那个
        if (nonSource.size == 1) return nonSource.first()

        // 规则 3: 仍有多个候选，先尝试用算法判断：
        //   优先 .apk（已处理）、.xapk、.aab、.exe、可执行文件；其次选取体积最大
        val preferredExt = listOf("apk", "xapk", "aab")
        val byExt = nonSource.firstOrNull {
            val ext = it.name.lowercase().substringAfterLast('.', "")
            preferredExt.contains(ext)
        }
        if (byExt != null) return byExt

        // 压缩包优先
        val archive = nonSource.firstOrNull {
            val ext = it.name.lowercase().substringAfterLast('.', "")
            ext in sourceExts
        }
        if (archive != null) return archive

        // 无法判断，返回 null 交给用户
        return null
    }
}