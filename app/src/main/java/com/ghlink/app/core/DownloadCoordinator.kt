package com.ghlink.app.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

enum class TaskStage { IDLE, PARSING, FETCHING_RELEASE, SELECTING, PROBING, DOWNLOADING, DONE, ERROR, NEED_CHOICE }

data class TaskState(
    val stage: TaskStage = TaskStage.IDLE,
    val inputText: String = "",
    val linkType: LinkParser.LinkType? = null,
    val release: ReleaseInfo? = null,
    val chosenAsset: ReleaseAsset? = null,
    val candidates: List<ReleaseAsset> = emptyList(),
    val probeResults: List<MirrorProbeResult> = emptyList(),
    val probeAvgHistory: List<Long> = emptyList(),
    val progress: DownloadProgress = DownloadProgress(),
    val message: String = "",
    val savedPath: String = "",
    val error: String = ""
)

/**
 * 下载协调器：解析 -> 查 release -> 选择资产 -> 测速 -> 分块下载（断点续传/跨源续传/可加速）。
 */
class DownloadCoordinator(
    private val client: OkHttpClient,
    private val contextProvider: () -> Context,
    private val settingsProvider: () -> com.ghlink.app.data.Settings
) {
    private val _state = MutableStateFlow(TaskState())
    val state: StateFlow<TaskState> = _state.asStateFlow()

    private val gitHubApi = GitHubApi(client)
    private val speedTester = SpeedTester(client)
    private val engine = DownloadEngine(client, speedTester)

    private var job: Job? = null
    private var onDoneCallback: ((path: String) -> Unit)? = null
    private var onChoiceCallback: ((List<ReleaseAsset>) -> Unit)? = null
    private var onRecordCompleted: ((com.ghlink.app.data.DownloadRecord) -> Unit)? = null
    private var lastMeta: LastMeta? = null

    private data class LastMeta(
        val url: String,
        val fileName: String,
        val owner: String?,
        val repo: String?,
        val tag: String?,
        val size: Long
    )

    fun setOnRecordCompleted(cb: (com.ghlink.app.data.DownloadRecord) -> Unit) {
        onRecordCompleted = cb
    }

    fun setOnDone(cb: (path: String) -> Unit) {
        onDoneCallback = cb
    }

    fun setOnNeedChoice(cb: (List<ReleaseAsset>) -> Unit) {
        onChoiceCallback = cb
    }

    fun start(text: String) {
        job?.cancel()
        _state.value = TaskState(inputText = text, stage = TaskStage.PARSING, message = "正在解析链接…")
        job = CoroutineScope(Dispatchers.IO).launch {
            runCatching { process(text) }
                .onFailure { e ->
                    _state.value = _state.value.copy(
                        stage = TaskStage.ERROR,
                        error = e.message ?: e.javaClass.simpleName
                    )
                }
        }
    }

    fun cancel() {
        job?.cancel()
        engine.cancel()
        _state.value = _state.value.copy(stage = TaskStage.IDLE, message = "已取消")
    }

    private suspend fun process(text: String) {
        val url = LinkParser.extractFromText(text)
        if (url == null) {
            _state.value = _state.value.copy(stage = TaskStage.ERROR, error = "未识别到 GitHub 链接")
            return
        }

        val type = LinkParser.classify(url)
        _state.value = _state.value.copy(linkType = type)

        val downloadUrl: String
        val fileName: String

        when (type) {
            is LinkParser.LinkType.DirectDownload -> {
                downloadUrl = type.url
                fileName = type.fileName
                lastMeta = LastMeta(type.url, fileName, type.owner, type.repo, type.tag, 0)
            }
            is LinkParser.LinkType.RawFile -> {
                downloadUrl = type.url
                fileName = type.path.substringAfterLast('/').ifBlank { "file" }
                lastMeta = LastMeta(type.url, fileName, type.owner, type.repo, type.ref, 0)
            }
            is LinkParser.LinkType.ReleasePage -> {
                _state.value = _state.value.copy(
                    stage = TaskStage.FETCHING_RELEASE,
                    message = "正在获取 ${type.owner}/${type.repo} 的发布信息…"
                )
                val release = gitHubApi.getRelease(type.owner, type.repo, type.tag)
                if (release == null) {
                    _state.value = _state.value.copy(
                        stage = TaskStage.ERROR,
                        error = "获取发布信息失败（仓库不存在或没有发布版本）"
                    )
                    return
                }
                _state.value = _state.value.copy(
                    stage = TaskStage.SELECTING,
                    release = release,
                    message = "正在从 ${release.assets.size} 个资产中智能选择…"
                )

                val asset = AssetSelector.select(release.assets)
                if (asset == null) {
                    val candidates = release.assets
                    _state.value = _state.value.copy(
                        stage = TaskStage.NEED_CHOICE,
                        candidates = candidates,
                        message = "无法自动判断，请选择要下载的文件"
                    )
                    onChoiceCallback?.invoke(candidates)
                    return
                }
                downloadUrl = asset.browserDownloadUrl
                fileName = asset.name
                lastMeta = LastMeta(type.url, fileName, type.owner, type.repo, release.tag, asset.size)
                _state.value = _state.value.copy(
                    chosenAsset = asset,
                    message = "已选择：${asset.name}（${formatSize(asset.size)}）"
                )
            }
            is LinkParser.LinkType.Unknown -> {
                _state.value = _state.value.copy(stage = TaskStage.ERROR, error = "无法识别的链接")
                return
            }
        }

        val settings = settingsProvider()
        val mirrors = settings.mirrors
        _state.value = _state.value.copy(
            stage = TaskStage.PROBING,
            probeAvgHistory = emptyList(),
            message = "正在对 ${mirrors.size} 个镜像测速…"
        )
        val avgHistory = mutableListOf<Long>()
        val (fastPicked, results) = speedTester.testAll(mirrors, downloadUrl, fastBps = DownloadEngine.FAST_BPS) { avg ->
            avgHistory.add(avg)
            _state.value = _state.value.copy(
                stage = TaskStage.PROBING,
                probeAvgHistory = avgHistory.toList(),
                message = "测速中 · 平均速度 ${formatSpeed(avg)}"
            )
        }
        val usable = results.filter { it.ok && it.score > 0 }
        if (usable.isEmpty()) {
            _state.value = _state.value.copy(stage = TaskStage.ERROR, error = "所有镜像均测速失败")
            return
        }
        val ordered: List<Mirror> = if (fastPicked != null) {
            listOf(fastPicked) + usable.map { it.mirror }.filter { it.id != fastPicked.id }
        } else {
            usable.map { it.mirror }
        }
        engine.setBaseline(if (fastPicked != null) usable.firstOrNull { it.mirror.id == fastPicked.id }?.sustainedBps ?: DownloadEngine.FAST_BPS else usable.first().sustainedBps)

        // 排名展示全部结果（含失败），按评分排序
        val allSorted = results.sortedByDescending { it.score }
        _state.value = _state.value.copy(
            stage = TaskStage.PROBING,
            probeResults = allSorted,
            message = "最优镜像：${ordered.first().name}"
        )

        val size = (type as? LinkParser.LinkType.ReleasePage)?.let {
            _state.value.release?.assets?.firstOrNull { a -> a.name == fileName }?.size
        } ?: 0L

        kotlinx.coroutines.delay(300)

        startDownload(ordered, downloadUrl, fileName, size)
    }

    private suspend fun startDownload(mirrors: List<Mirror>, url: String, fileName: String, size: Long) {
        val context = contextProvider()
        val settings = settingsProvider()
        // 任务 key = URL + 文件名，用于断点续传目录
        val taskKey = "$url|$fileName"
        val cb = object : DownloadEngine.Callback {
            override fun onProgress(p: DownloadProgress) {
                _state.value = _state.value.copy(stage = TaskStage.DOWNLOADING, progress = p)
            }

            override fun onDone(filePath: String) {
                val meta = lastMeta
                _state.value = _state.value.copy(
                    stage = TaskStage.DONE,
                    progress = _state.value.progress.copy(phase = DownloadPhase.DONE),
                    savedPath = filePath,
                    message = "下载完成"
                )
                if (meta != null) {
                    onRecordCompleted?.invoke(
                        com.ghlink.app.data.DownloadRecord(
                            id = System.currentTimeMillis(),
                            url = meta.url,
                            fileName = meta.fileName,
                            size = meta.size,
                            timeMs = System.currentTimeMillis(),
                            owner = meta.owner,
                            repo = meta.repo,
                            tag = meta.tag,
                            savedPath = com.ghlink.app.core.FileSaver.lastPath(),
                            success = true
                        )
                    )
                }
                onDoneCallback?.invoke(filePath)
            }

            override fun onError(msg: String) {
                _state.value = _state.value.copy(stage = TaskStage.ERROR, error = msg)
            }
        }
        engine.download(
            context = context,
            taskKey = taskKey,
            preRanked = mirrors,
            url = url,
            fileName = fileName,
            targetSize = size,
            multiConnection = settings.multiConnection,
            customDirUri = settings.saveDirUri.ifBlank { null },
            callback = cb
        )
    }

    fun chooseAsset(asset: ReleaseAsset) {
        val st = _state.value
        val release = st.release ?: return
        val newState = st.copy(
            chosenAsset = asset,
            stage = TaskStage.SELECTING,
            message = "已选择：${asset.name}"
        )
        _state.value = newState
        job = CoroutineScope(Dispatchers.IO).launch {
            continueAfterChoice(asset.browserDownloadUrl, asset.name, asset.size)
        }
    }

    fun redownload(record: com.ghlink.app.data.DownloadRecord) {
        start(record.url)
    }

    fun downloadLatest(owner: String, repo: String) {
        start("https://github.com/$owner/$repo/releases/latest")
    }

    private suspend fun continueAfterChoice(url: String, fileName: String, size: Long) {
        val settings = settingsProvider()
        val mirrors = settings.mirrors
        _state.value = _state.value.copy(stage = TaskStage.PROBING, message = "正在测速…")
        val (fastPicked, results) = speedTester.testAll(mirrors, url, fastBps = DownloadEngine.FAST_BPS)
        val usable = results.filter { it.ok && it.score > 0 }
        if (usable.isEmpty()) {
            _state.value = _state.value.copy(stage = TaskStage.ERROR, error = "所有镜像均测速失败")
            return
        }
        val ordered: List<Mirror> = if (fastPicked != null) {
            listOf(fastPicked) + usable.map { it.mirror }.filter { it.id != fastPicked.id }
        } else {
            usable.map { it.mirror }
        }
        engine.setBaseline(usable.first().sustainedBps)
        _state.value = _state.value.copy(
            probeResults = results.sortedByDescending { it.score },
            message = "最优镜像：${ordered.first().name}"
        )
        startDownload(ordered, url, fileName, size)
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "未知大小"
        val kb = bytes / 1024.0
        if (kb < 1024) return "%.0f KB".format(kb)
        val mb = kb / 1024
        if (mb < 1024) return "%.1f MB".format(mb)
        return "%.2f GB".format(mb / 1024)
    }

    private fun formatSpeed(bps: Long): String {
        if (bps <= 0) return "—"
        val kb = bps / 1024.0
        if (kb < 1024) return "%.0f KB/s".format(kb)
        return "%.1f MB/s".format(kb / 1024)
    }
}