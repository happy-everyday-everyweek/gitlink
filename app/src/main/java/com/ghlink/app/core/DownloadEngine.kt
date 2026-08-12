package com.ghlink.app.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

enum class DownloadPhase { IDLE, PROBING, DOWNLOADING, SWITCHING, DONE, ERROR }

data class DownloadProgress(
    val phase: DownloadPhase = DownloadPhase.IDLE,
    val mirrorName: String = "",
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val bytesPerSec: Long = 0L,
    val history: List<Long> = emptyList(),
    val message: String = ""
)

/**
 * 下载引擎 v2：支持分块并行加速 + 断点续传 + 跨源续传。
 *
 * 核心能力（按用户需求）：
 *  1. 断点续传：下载内容先写入私有临时目录的 part 分块文件；重新下载同 URL 时
 *     自动从已有分块大小继续，而不是从头开始。
 *  2. 跨源断点续传：任何一个分块遇到连接失败/变慢/镜像截断，立即换下一个镜像
 *     并用 Range 从该分块当前偏移续传。
 *  3. 下载加速（默认关闭）：multiConnection=true 时按文件大小切成多个分块并行下载，
 *     每块独立连接、独立换源，最后合并发布。
 *  4. 测速达标即停（2MB/s）；下载中后台持续测速，发现快于当前源 4 倍的源即切换。
 */
class DownloadEngine(
    private val client: OkHttpClient,
    private val speedTester: SpeedTester
) {
    private val cancelled = AtomicBoolean(false)

    companion object {
        const val FAST_BPS = 2L * 1024 * 1024   // 2MB/s 达标即停
        const val SWITCH_RATIO = 4.0            // 4 倍切换
        const val MIN_BPS = 60_000L             // 慢速下限
        const val CHUNK_SIZE = 4L * 1024 * 1024 // 每分块 4MB
        const val MAX_CHUNKS = 4                // 最大分块数
        const val MIN_VALID_BYTES = 10L * 1024  // 有效文件下限 10KB：低于此视为镜像返回空文件
        const val MAX_RETRY = 3                 // 空文件时最多重试轮数
    }

    interface Callback {
        fun onProgress(p: DownloadProgress)
        fun onDone(filePath: String)
        fun onError(msg: String)
    }

    private fun dlClient(): OkHttpClient =
        client.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

    /**
     * @param taskKey 稳定任务标识（基于 URL+文件名），用于断点续传目录
     * @param multiConnection 是否开启分块加速
     * @param customDirUri 自定义保存目录（SAF），null 走默认
     */
    suspend fun download(
        context: Context,
        taskKey: String,
        preRanked: List<Mirror>,
        url: String,
        fileName: String,
        targetSize: Long,
        multiConnection: Boolean,
        customDirUri: String?,
        callback: Callback
    ) {
        cancelled.set(false)
        if (preRanked.isEmpty()) {
            callback.onError("无可用镜像")
            return
        }
        var preRanked = preRanked

        val dir = FileSaver.tempDir(context, taskKey)

        // 探测总大小（若未知）
        var total = targetSize
        if (total <= 0) {
            total = probeSize(preRanked.first(), url) ?: 0L
        }

        // 空文件检测重试循环：某些镜像测速可用但只返回 0B，需换镜像重试
        val usedMirrors = mutableSetOf<String>()
        var attempt = 0
        var downloaded = AtomicLong(0)
        var lastResult: Boolean = false

        while (attempt < MAX_RETRY) {
            attempt++
            downloaded = AtomicLong(0)

            // 决定分块数（大小未知时单块）
            val chunkCount = if (multiConnection && total > CHUNK_SIZE) {
                minOf(MAX_CHUNKS, ((total + CHUNK_SIZE - 1) / CHUNK_SIZE).toInt())
            } else 1

            // 各分块区间（大小未知时用 Long.MAX_VALUE 作为结尾）
            val chunkRanges = if (total > 0) {
                (0 until chunkCount).map { i ->
                    val start = i * (total / chunkCount)
                    val end = if (i == chunkCount - 1) total else (i + 1) * (total / chunkCount)
                    start to end
                }
            } else {
                listOf(0L to Long.MAX_VALUE)
            }

            val liveSpeed = AtomicLong(0)
            val historyLock = Any()
            val history = ArrayDeque<Long>()
            val currentMirrorName = AtomicReference(preRanked.first().name)

            fun emit(phase: DownloadPhase, msg: String = "") {
                callback.onProgress(
                    DownloadProgress(
                        phase = phase,
                        mirrorName = currentMirrorName.get(),
                        downloadedBytes = downloaded.get(),
                        totalBytes = total,
                        bytesPerSec = liveSpeed.get(),
                        history = synchronized(historyLock) { history.toList() },
                        message = msg
                    )
                )
            }

            // 后台持续测速：寻找快于当前源 4 倍的镜像
            val switchRequest = AtomicReference<Mirror?>(null)
            val monitorJob: Job
            val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.Default + Job())
            monitorJob = scope.launch {
                while (!cancelled.get()) {
                    val cur = liveSpeed.get()
                    if (cur >= FAST_BPS) break
                    val candidates = preRanked.filter { it.id !in usedMirrors }
                    if (candidates.isEmpty()) break
                    val need = (cur * SWITCH_RATIO).toLong().coerceAtLeast(MIN_BPS)
                    val (fastMirror, _) = speedTester.testAll(candidates, url, fastBps = need)
                    if (fastMirror != null) {
                        switchRequest.set(fastMirror)
                        break
                    }
                    delay(1200)
                }
            }

            val result = coroutineScope {
                val jobs = (0 until chunkCount).map { idx ->
                    async(Dispatchers.IO) {
                        downloadChunk(
                            context = context,
                            dir = dir,
                            chunkIndex = idx,
                            range = chunkRanges[idx],
                            preRanked = preRanked,
                            url = url,
                            usedMirrors = usedMirrors,
                            switchRequest = switchRequest,
                            currentMirrorName = currentMirrorName,
                            downloaded = downloaded,
                            liveSpeed = liveSpeed,
                            historyLock = historyLock,
                            history = history,
                            emit = ::emit
                        )
                    }
                }
                jobs.awaitAll().all { it }
            }

            monitorJob.cancel()

            if (cancelled.get()) {
                callback.onError("已取消")
                return
            }

            if (!result) {
                callback.onError("下载失败，分块未全部完成")
                return
            }

            // 空文件检测：实际下载 <10KB 且文件本身应大于 10KB → 镜像返回了空文件
            val actualBytes = downloaded.get()
            val looksEmpty = total > MIN_VALID_BYTES && actualBytes < MIN_VALID_BYTES
            if (looksEmpty && attempt < MAX_RETRY) {
                // 清空本轮的临时分块
                dir.listFiles()?.forEach { it.delete() }
                val remaining = preRanked.filter { it.id !in usedMirrors }
                if (remaining.isNotEmpty()) {
                    callback.onProgress(
                        DownloadProgress(
                            phase = DownloadPhase.SWITCHING,
                            mirrorName = currentMirrorName.get(),
                            downloadedBytes = 0,
                            totalBytes = total,
                            message = "镜像返回空文件（${actualBytes}B），重新测速下载（第 $attempt 次）"
                        )
                    )
                    // 重新测速剩余镜像，更新下载顺序
                    runCatching {
                        val (fast, resorted) = speedTester.testAll(remaining, url, fastBps = FAST_BPS)
                        val ok = resorted.filter { it.ok }.map { it.mirror }
                        if (ok.isNotEmpty()) {
                            val ordered = if (fast != null) listOf(fast) + ok.filter { it.id != fast.id } else ok
                            preRanked = ordered
                        }
                    }
                    continue
                }
            }

            // 全部完成 -> 合并发布
            emit(DownloadPhase.DOWNLOADING, "合并分块中…")
            val saved = withContext(Dispatchers.IO) {
                FileSaver.publish(
                    context,
                    dir,
                    fileName,
                    chunkCount,
                    if (customDirUri.isNullOrBlank()) null else android.net.Uri.parse(customDirUri)
                )
            }
            callback.onProgress(
                DownloadProgress(
                    phase = DownloadPhase.DONE,
                    mirrorName = currentMirrorName.get(),
                    downloadedBytes = actualBytes,
                    totalBytes = total,
                    bytesPerSec = liveSpeed.get(),
                    history = synchronized(historyLock) { history.toList() },
                    message = "下载完成"
                )
            )
            callback.onDone(saved)
            return
        }

        callback.onError("所有镜像均返回空文件或下载失败")
    }

    /** 下载单个分块，支持断点续传 + 跨源切换 */
    private suspend fun downloadChunk(
        context: Context,
        dir: File,
        chunkIndex: Int,
        range: Pair<Long, Long>,
        preRanked: List<Mirror>,
        url: String,
        usedMirrors: MutableSet<String>,
        switchRequest: AtomicReference<Mirror?>,
        currentMirrorName: AtomicReference<String>,
        downloaded: AtomicLong,
        liveSpeed: AtomicLong,
        historyLock: Any,
        history: ArrayDeque<Long>,
        emit: (DownloadPhase, String) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val (start, end) = range
        val unknownSize = end == Long.MAX_VALUE
        val chunkTotal = if (unknownSize) Long.MAX_VALUE else end - start
        if (chunkTotal <= 0) return@withContext true
        val chunkFile = FileSaver.chunkFile(dir, chunkIndex)
        var offset = 0L
        if (chunkFile.exists()) {
            offset = chunkFile.length().coerceAtMost(chunkTotal)
            downloaded.addAndGet(offset)
        }

        var mirrorIdx = 0
        var lastSwitch = 0L
        while (mirrorIdx < preRanked.size && offset < chunkTotal) {
            if (cancelled.get()) return@withContext false
            val mirror = preRanked[mirrorIdx]
            if (usedMirrors.contains(mirror.id)) { mirrorIdx++; continue }

            // 后台发现更快源 -> 切换
            val req = switchRequest.get()
            if (req != null && req.id != mirror.id && offset > 0) {
                val ni = preRanked.indexOfFirst { it.id == req.id }
                if (ni >= 0) {
                    mirrorIdx = ni
                    usedMirrors.add(mirror.id)
                    currentMirrorName.set(req.name)
                    emit(DownloadPhase.SWITCHING, "发现更快镜像，分块 $chunkIndex 切换续传")
                    continue
                }
            }

            currentMirrorName.set(mirror.name)
            val byteStart = start + offset
            val out = FileOutputStream(chunkFile, true)
            var resp: Response? = null
            try {
                val reqB = Request.Builder().url(mirror.prefix + url)
                    .header("User-Agent", "GitLink/1.0 (Android)")
                    .header("Range", if (unknownSize) "bytes=$byteStart-" else "bytes=$byteStart-${end - 1}")
                    .build()
                resp = dlClient().newCall(reqB).execute()
                if (!resp.isSuccessful && resp.code !in 206..299) {
                    usedMirrors.add(mirror.id)
                    mirrorIdx++
                    continue
                }
                val body = resp.body ?: run { mirrorIdx++; continue }
                val src = body.byteStream()
                val buf = ByteArray(256 * 1024)
                var sample = System.currentTimeMillis()
                var localBytes = 0L
                var slowCount = 0
                var ended = false

                while (offset < chunkTotal) {
                    if (cancelled.get()) {
                        src.close(); out.close()
                        return@withContext false
                    }
                    val n = try { src.read(buf, 0, buf.size) } catch (e: Exception) { -1 }
                    if (n <= 0) { ended = true; break }
                    out.write(buf, 0, n)
                    offset += n
                    downloaded.addAndGet(n.toLong())
                    localBytes += n
                    val now = System.currentTimeMillis()
                    if (now - sample >= 800) {
                        val sp = localBytes * 1000 / (now - sample)
                        liveSpeed.set(sp)
                        synchronized(historyLock) {
                            history.addLast(sp)
                            while (history.size > 30) history.removeFirst()
                        }
                        emit(DownloadPhase.DOWNLOADING, "")
                        localBytes = 0
                        sample = now
                        // 慢速检测
                        val slowLimit = (speedBaseline * 0.12).toLong().coerceAtLeast(MIN_BPS)
                        if (sp < slowLimit && offset > 256 * 1024) slowCount++ else slowCount = 0
                        val cd = now - lastSwitch > 8_000
                        if (slowCount >= 4 && cd && mirrorIdx < preRanked.size - 1) {
                            usedMirrors.add(mirror.id)
                            mirrorIdx++
                            lastSwitch = now
                            src.close()
                            emit(DownloadPhase.SWITCHING, "分块 $chunkIndex 速度过慢，切换镜像")
                            break
                        }
                    }
                }
                src.close()

                // 完成判断：已知大小 -> 达到 chunkTotal；未知大小 -> 读到流结束(ended)
                if (offset >= chunkTotal || (unknownSize && ended)) {
                    out.close()
                    return@withContext true
                }
                // 流提前结束（截断）：换下一个镜像续传
                if (ended) {
                    usedMirrors.add(mirror.id)
                    mirrorIdx++
                    emit(DownloadPhase.SWITCHING, "分块 $chunkIndex 连接中断，切换续传")
                }
            } catch (e: Exception) {
                usedMirrors.add(mirror.id)
                mirrorIdx++
                emit(DownloadPhase.SWITCHING, "分块 $chunkIndex 连接失败，切换续传")
            } finally {
                resp?.close()
                runCatching { out.close() }
            }
        }
        offset >= chunkTotal || (unknownSize && offset > 0)
    }

    /** 探测文件总大小 */
    private suspend fun probeSize(mirror: Mirror, url: String): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(mirror.prefix + url)
                .header("User-Agent", "GitLink/1.0 (Android)")
                .header("Range", "bytes=0-0")
                .build()
            dlClient().newCall(req).execute().use { resp ->
                resp.header("Content-Range")?.let { cr ->
                    Regex("/(\\d+)$").find(cr)?.groupValues?.get(1)?.toLongOrNull()
                } ?: resp.header("Content-Length")?.toLongOrNull()
            }
        }.getOrNull()
    }

    @Volatile
    private var speedBaseline: Long = 0

    fun setBaseline(bps: Long) {
        speedBaseline = bps
    }

    fun cancel() {
        cancelled.set(true)
    }
}