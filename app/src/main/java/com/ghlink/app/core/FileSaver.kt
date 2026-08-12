package com.ghlink.app.core

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.URLDecoder

/**
 * 文件保存层。
 *
 * 支持：
 *  - 临时分块目录（internal storage 私有区，可持久断点续传）
 *  - 最终发布到 Download 目录（MediaStore / 自定义 SAF 目录）
 */
object FileSaver {

    const val SUB_DIR = "GitLink"

    @Volatile
    private var latestUri: Uri? = null

    @Volatile
    private var latestPath: String = ""

    fun lastPath(): String = latestPath

    fun sanitize(name: String): String {
        var n = name
        n = URLDecoder.decode(n, "UTF-8")
        n = n.replace(Regex("[/\\\\:*?\"<>|]"), "_")
        if (n.isBlank()) n = "download_${System.currentTimeMillis()}"
        return n
    }

    /**
     * 私有临时下载目录：/filesDir/gitlink_tmp/<hash>
     * 每个任务一个独立文件夹，存放 .part 分块文件；跨会话保留用于断点续传。
     */
    fun tempDir(context: Context, taskKey: String): File {
        val safe = taskKey.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dir = File(context.filesDir, "gitlink_tmp/$safe")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /**
     * 读取任务文件夹中已存在的 chunk 大小（断点续传）。
     * map: chunkIndex -> 已下载字节数
     */
    fun existingChunks(dir: File, chunkCount: Int): Map<Int, Long> {
        val result = HashMap<Int, Long>()
        for (i in 0 until chunkCount) {
            val f = File(dir, "part.$i")
            if (f.exists()) result[i] = f.length()
        }
        return result
    }

    fun chunkFile(dir: File, index: Int): File = File(dir, "part.$index")

    /**
     * 把私有区的 .part 分块合并后发布到最终下载目录。
     * @return 展示路径（如 下载/GitLink/name）
     */
    fun publish(context: Context, dir: File, fileName: String, chunkCount: Int, customDirUri: Uri? = null): String {
        val name = sanitize(fileName)
        val mime = guessMime(name)

        // 合并分块到一个临时完整文件
        val merged = File(dir, "full.bin")
        FileOutputStream(merged).use { out ->
            val buf = ByteArray(512 * 1024)
            for (i in 0 until chunkCount) {
                val cf = chunkFile(dir, i)
                if (!cf.exists()) continue
                FileInputStream(cf).use { ins ->
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
        }

        val src: File = merged
        if (customDirUri != null) {
            val tree = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, customDirUri)
            if (tree != null && tree.canWrite()) {
                tree.findFile(name)?.delete()
                val doc = tree.createFile(mime, name)
                if (doc != null) {
                    context.contentResolver.openOutputStream(doc.uri)?.use { dst ->
                        FileInputStream(src).use { ins ->
                            val buf = ByteArray(512 * 1024)
                            while (true) {
                                val n = ins.read(buf)
                                if (n < 0) break
                                dst.write(buf, 0, n)
                            }
                        }
                    }
                    latestUri = doc.uri
                    latestPath = doc.uri.toString()
                    src.delete()
                    return doc.uri.toString()
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/$SUB_DIR")
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { dst ->
                    FileInputStream(src).use { ins ->
                        val buf = ByteArray(512 * 1024)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            dst.write(buf, 0, n)
                        }
                    }
                }
                latestUri = uri
                latestPath = "下载/$SUB_DIR/$name"
                src.delete()
                return "下载/$SUB_DIR/$name"
            }
        } else {
            val dirF = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                SUB_DIR
            )
            if (!dirF.exists()) dirF.mkdirs()
            val dst = File(dirF, name)
            FileInputStream(src).use { ins ->
                FileOutputStream(dst).use { o ->
                    val buf = ByteArray(512 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                    }
                }
            }
            latestUri = Uri.fromFile(dst)
            latestPath = dst.absolutePath
            src.delete()
            return dst.absolutePath
        }
        src.delete()
        return "下载/$SUB_DIR/$name"
    }

    /** 下载完成时把 IS_PENDING 置 0，让文件可见（保留，历史用途） */
    fun finishOutput(context: Context, uri: Uri?) {
        if (uri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                context.contentResolver.update(uri, values, null, null)
            }
        }
    }

    private fun guessMime(name: String): String = when (name.lowercase().substringAfterLast('.', "")) {
        "apk" -> "application/vnd.android.package-archive"
        "zip" -> "application/zip"
        "gz", "tar.gz" -> "application/gzip"
        "jar" -> "application/java-archive"
        "mp4" -> "video/mp4"
        "mp3" -> "audio/mpeg"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "pdf" -> "application/pdf"
        "txt", "md" -> "text/plain"
        "json" -> "application/json"
        else -> "application/octet-stream"
    }

    /** 清理临时目录（保留最近任务供续传，其它清理） */
    fun cleanupTmp(context: Context, keepKeys: List<String>) {
        val root = File(context.filesDir, "gitlink_tmp")
        val keepSet = keepKeys.map { it.replace(Regex("[^A-Za-z0-9._-]"), "_") }.toSet()
        root.listFiles()?.forEach { f ->
            if (f.name !in keepSet) {
                f.deleteRecursively()
            }
        }
    }
}