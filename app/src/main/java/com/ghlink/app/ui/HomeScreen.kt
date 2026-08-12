package com.ghlink.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import com.ghlink.app.core.DownloadCoordinator
import com.ghlink.app.core.DownloadPhase
import com.ghlink.app.core.TaskStage
import com.ghlink.app.data.DownloadRecord
import com.ghlink.app.data.HistoryStore
import com.ghlink.app.data.Settings
import com.ghlink.app.ui.components.ProgressRing
import com.ghlink.app.ui.components.SpeedChart
import com.ghlink.app.ui.theme.LocalPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Tab { HOME, RECORDS }

@Composable
fun HomeScreen(
    coordinator: DownloadCoordinator,
    settings: Settings,
    historyStore: HistoryStore,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = LocalPalette.current
    val state by coordinator.state.collectAsState()
    var tab by remember { mutableStateOf(Tab.HOME) }

    var records by remember { mutableStateOf(historyStore.load()) }
    fun refresh() { records = historyStore.load() }

    LaunchedEffect(state.stage) {
        if (state.stage == TaskStage.DONE) {
            refresh()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(pal.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // 顶栏：标题 + 设置
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("GitLink", style = MaterialTheme.typography.headlineMedium, color = pal.textPrimary, modifier = Modifier.weight(1f))
            Box(
                Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(pal.accent.copy(alpha = 0.14f))
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(16.dp)) {
                        drawCircle(pal.accent, radius = size.minDimension * 0.28f, style = Stroke(1.8.dp.toPx()))
                        for (i in 0 until 8) {
                            val a = Math.toRadians(i * 45.0)
                            val r1 = size.minDimension * 0.36f
                            val r2 = size.minDimension * 0.5f
                            drawLine(
                                pal.accent,
                                Offset((size.width / 2 + kotlin.math.cos(a) * r1).toFloat(), (size.height / 2 + kotlin.math.sin(a) * r1).toFloat()),
                                Offset((size.width / 2 + kotlin.math.cos(a) * r2).toFloat(), (size.height / 2 + kotlin.math.sin(a) * r2).toFloat()),
                                strokeWidth = 1.8.dp.toPx()
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("设置", color = pal.accent, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 胶囊 Tab 切换条
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(pal.surface)
                .border(1.dp, pal.border, RoundedCornerShape(24.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Tab.entries.forEach { t ->
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (tab == t) pal.accent else Color.Transparent)
                        .clickable { tab = t; refresh() }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        when (t) { Tab.HOME -> "首页"; Tab.RECORDS -> "收藏" },
                        color = if (tab == t) pal.onAccent else pal.textSecondary,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (tab == t) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        AnimatedContent(
            targetState = tab,
            transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) },
            label = "tab"
        ) { current ->
            when (current) {
                Tab.HOME -> HomeContent(coordinator, pal)
                Tab.RECORDS -> RecordsContent(
                    pal, records,
                    onRedownload = { coordinator.redownload(it); tab = Tab.HOME },
                    onDelete = { historyStore.remove(it.id); refresh() },
                    onCheckLatest = { r -> r.owner?.let { o -> r.repo?.let { rd -> coordinator.downloadLatest(o, rd); tab = Tab.HOME } } }
                )
            }
        }
    }
}

@Composable
private fun HomeContent(coordinator: DownloadCoordinator, pal: com.ghlink.app.ui.theme.Palette) {
    val state by coordinator.state.collectAsState()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            val keyboard = LocalSoftwareKeyboardController.current
            var input by remember { mutableStateOf("") }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = pal.surface),
                border = BorderStroke(1.dp, pal.border)
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text(
                        "复制 GitHub 链接自动识别，或手动粘贴。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = pal.textSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("粘贴 GitHub 链接…", color = pal.textSecondary) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = pal.accent,
                            unfocusedBorderColor = pal.border,
                            cursorColor = pal.accent,
                            focusedTextColor = pal.textPrimary,
                            unfocusedTextColor = pal.textPrimary
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (input.isNotBlank()) { coordinator.start(input); input = "" }
                                keyboard?.hide()
                            }
                        )
                    )
                    Spacer(Modifier.height(12.dp))
                    GradientButton(
                        text = "开始下载",
                        enabled = input.isNotBlank(),
                        onClick = {
                            coordinator.start(input)
                            keyboard?.hide()
                        }
                    )
                }
            }
        }

        item {
            AnimatedContent(
                targetState = state.stage,
                transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) },
                label = "stage"
            ) { stage ->
                when (stage) {
                    TaskStage.IDLE -> IdleHint(pal)
                    TaskStage.PARSING, TaskStage.FETCHING_RELEASE, TaskStage.SELECTING -> AnalyzingCard(pal, state)
                    TaskStage.PROBING -> ProbingCard(pal, state)
                    TaskStage.NEED_CHOICE -> ChoiceCard(pal, state, coordinator)
                    TaskStage.DOWNLOADING -> DownloadCard(pal, state)
                    TaskStage.DONE -> DoneCard(pal, state)
                    TaskStage.ERROR -> ErrorCard(pal, state)
                }
            }
        }

        if (state.probeResults.isNotEmpty()) {
            item { ProbeRanking(pal, state.probeResults) }
        }
    }
}

@Composable
private fun RecordsContent(
    pal: com.ghlink.app.ui.theme.Palette,
    records: List<DownloadRecord>,
    onRedownload: (DownloadRecord) -> Unit,
    onDelete: (DownloadRecord) -> Unit,
    onCheckLatest: (DownloadRecord) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(records, query) {
        if (query.isBlank()) records
        else records.filter { r ->
            r.fileName.contains(query, ignoreCase = true) ||
                (r.owner?.contains(query, ignoreCase = true) == true) ||
                (r.repo?.contains(query, ignoreCase = true) == true) ||
                (r.tag?.contains(query, ignoreCase = true) == true)
        }
    }

    Column(Modifier.fillMaxSize()) {
        // 搜索框
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
                placeholder = { Text("搜索文件名 / 仓库 / 版本…", color = pal.textSecondary) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = pal.accent,
                    unfocusedBorderColor = pal.border,
                    cursorColor = pal.accent,
                    focusedTextColor = pal.textPrimary,
                    unfocusedTextColor = pal.textPrimary
                ),
                textStyle = MaterialTheme.typography.bodyMedium
            )
            if (query.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "清空",
                    color = pal.accent,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { query = "" }
                        .padding(8.dp)
                )
            }
        }

        if (filtered.isEmpty()) {
            if (records.isEmpty()) {
                EmptyHint(pal, "还没有收藏", "下载过的文件会自动收藏，可随时重新下载")
            } else {
                EmptyHint(pal, "没有匹配结果", "换个关键词试试")
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filtered.size) { i ->
                    RecordCard(
                        pal = pal, record = filtered[i],
                        onRedownload = { onRedownload(filtered[i]) },
                        onDelete = { onDelete(filtered[i]) },
                        onCheckLatest = { onCheckLatest(filtered[i]) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordCard(
    pal: com.ghlink.app.ui.theme.Palette,
    record: DownloadRecord,
    onRedownload: () -> Unit,
    onDelete: () -> Unit,
    onCheckLatest: () -> Unit
) {
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = pal.surface),
        border = BorderStroke(1.dp, pal.border)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(pal.surfaceAlt),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (record.fileName.contains(".")) record.fileName.substringAfterLast('.').uppercase().take(4) else "FILE",
                        color = pal.textSecondary,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(record.fileName, color = pal.textPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    // 仓库名可点击进入原仓库
                    if (record.owner != null && record.repo != null) {
                        Text(
                            "${record.owner}/${record.repo}",
                            color = pal.accent,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    runCatching {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${record.owner}/${record.repo}"))
                                        context.startActivity(intent)
                                    }
                                }
                                .padding(vertical = 2.dp)
                        )
                    }
                    Text(
                        buildString {
                            append(formatSize(record.size))
                            if (record.tag != null) append(" · v${record.tag}")
                            append(" · ").append(formatTime(record.timeMs))
                        },
                        color = pal.textSecondary,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    "×",
                    style = MaterialTheme.typography.titleMedium,
                    color = pal.textSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onDelete)
                        .padding(6.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(pal.accent.copy(alpha = 0.14f))
                        .clickable(onClick = onRedownload)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("重新下载", color = pal.accent, style = MaterialTheme.typography.labelLarge)
                }
                AnimatedVisibility(visible = record.owner != null && record.repo != null) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(pal.surfaceAlt)
                            .clickable(onClick = onCheckLatest)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("下载最新版", color = pal.textSecondary, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(pal: com.ghlink.app.ui.theme.Palette, title: String, subtitle: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(40.dp)) {
            Text("· · ·", color = pal.border, style = MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(12.dp))
            Text(title, color = pal.textPrimary, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, color = pal.textSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun GradientButton(text: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val pal = LocalPalette.current
    val backgroundModifier = if (enabled) {
        Modifier.background(Brush.horizontalGradient(listOf(pal.accent, pal.good.copy(alpha = 0.85f))))
    } else {
        Modifier.background(pal.surfaceAlt)
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(backgroundModifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (enabled) pal.onAccent else pal.textSecondary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun IdleHint(pal: com.ghlink.app.ui.theme.Palette) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = pal.surface),
        border = BorderStroke(1.dp, pal.border)
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            val pu = rememberInfiniteTransition(label = "pulse")
            val alpha by pu.animateFloat(0.25f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "a")
            Box(Modifier.size(10.dp).background(pal.success.copy(alpha = alpha), CircleShape))
            Spacer(Modifier.width(12.dp))
            Column {
                Text("等待中", color = pal.textPrimary, style = MaterialTheme.typography.titleMedium)
                Text("复制 GitHub 链接会自动识别", color = pal.textSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun AnalyzingCard(pal: com.ghlink.app.ui.theme.Palette, state: com.ghlink.app.core.TaskState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = pal.surface),
        border = BorderStroke(1.dp, pal.border)
    ) {
        Row(Modifier.padding(20.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(30.dp),
                color = pal.brand,
                strokeWidth = 3.dp
            )
            Spacer(Modifier.width(16.dp))
            Column {
                Text("正在分析 · ${stageLabel(state.stage)}", color = pal.textPrimary, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(state.message.ifBlank { "请稍候…" }, color = pal.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ProbingCard(pal: com.ghlink.app.ui.theme.Palette, state: com.ghlink.app.core.TaskState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = pal.surface),
        border = BorderStroke(1.dp, pal.border)
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(30.dp),
                    color = pal.brand,
                    strokeWidth = 3.dp
                )
                Spacer(Modifier.width(16.dp))
                Column {
                    Text("正在测速 · 镜像对比", color = pal.textPrimary, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(state.message.ifBlank { "请稍候…" }, color = pal.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            // 测速平均速度实时折线图：从一开始就显示
            Spacer(Modifier.height(14.dp))
            SpeedChart(state.probeAvgHistory, pal.brand, pal.border)
            Spacer(Modifier.height(4.dp))
            Text(
                "平均速度趋势（速度>0 的镜像）",
                color = pal.textSecondary,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
fun stageLabel(stage: TaskStage): String = when (stage) {
    TaskStage.PARSING -> "解析链接"
    TaskStage.FETCHING_RELEASE -> "查询发布信息"
    TaskStage.SELECTING -> "智能选择资产"
    TaskStage.PROBING -> "镜像测速中"
    else -> ""
}

@Composable
private fun ChoiceCard(
    pal: com.ghlink.app.ui.theme.Palette,
    state: com.ghlink.app.core.TaskState,
    coordinator: DownloadCoordinator
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = pal.surface),
        border = BorderStroke(1.dp, pal.border)
    ) {
        Column(Modifier.padding(18.dp)) {
            Text("需要选择要下载的资产", color = pal.textPrimary, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text("算法无法唯一确定，请选择以下文件之一（已排除源码包）：", color = pal.textSecondary, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            state.candidates.forEach { asset ->
                val isSource = com.ghlink.app.core.AssetSelector.isSourceArchive(asset.name)
                if (!isSource) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(pal.surfaceAlt)
                            .clickable { coordinator.chooseAsset(asset) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(asset.name, color = pal.textPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(formatSize(asset.size), color = pal.textSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                        Text("选择", color = pal.brand, style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun DownloadCard(pal: com.ghlink.app.ui.theme.Palette, state: com.ghlink.app.core.TaskState) {
    val p = state.progress
    val total = if (p.totalBytes > 0) p.totalBytes else 1L
    val ratio = (p.downloadedBytes.toFloat() / total).coerceIn(0f, 1f)
    val isSwitching = p.phase == DownloadPhase.SWITCHING

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = pal.surface),
        border = BorderStroke(1.dp, if (isSwitching) pal.warn else pal.border)
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                    ProgressRing(ratio, pal.brand, pal.surfaceAlt, Modifier.size(96.dp), 9f)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${(ratio * 100).toInt()}%", color = pal.textPrimary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(formatSize(p.downloadedBytes), color = pal.textSecondary, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    statusBadge(pal, p.phase)
                    Spacer(Modifier.height(8.dp))
                    Text(p.mirrorName.ifBlank { "—" }, color = pal.brand, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text("速度 ${formatSpeed(p.bytesPerSec)} · ${formatSize(p.totalBytes)}", color = pal.textSecondary, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(16.dp))
            SpeedChart(p.history, pal.brand, pal.border)
            AnimatedVisibility(visible = isSwitching) {
                Text(p.message.ifBlank { "正在切换镜像…" }, color = pal.warn, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun statusBadge(pal: com.ghlink.app.ui.theme.Palette, phase: DownloadPhase) {
    val (label, color) = when (phase) {
        DownloadPhase.SWITCHING -> "切换镜像" to pal.warn
        DownloadPhase.DOWNLOADING -> "下载中" to pal.brand
        DownloadPhase.DONE -> "完成" to pal.success
        else -> "下载中" to pal.brand
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(label, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun DoneCard(pal: com.ghlink.app.ui.theme.Palette, state: com.ghlink.app.core.TaskState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = pal.surface),
        border = BorderStroke(1.dp, pal.success.copy(alpha = 0.5f))
    ) {
        Column(Modifier.padding(20.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(56.dp)) {
                drawCircle(pal.success.copy(alpha = 0.15f), radius = size.minDimension / 2)
                drawCircle(pal.success, radius = size.minDimension * 0.3f, style = Stroke(3.dp.toPx()))
                val path = Path()
                path.moveTo(size.width * 0.32f, size.height * 0.52f)
                path.lineTo(size.width * 0.45f, size.height * 0.66f)
                path.lineTo(size.width * 0.7f, size.height * 0.38f)
                drawPath(path, pal.success, style = Stroke(3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
            Spacer(Modifier.height(12.dp))
            Text("下载完成", color = pal.textPrimary, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(state.savedPath.ifBlank { "已保存到 下载/GitLink/" }, color = pal.textSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            if (state.progress.mirrorName.isNotBlank()) {
                Text("最终使用镜像：${state.progress.mirrorName}", color = pal.textSecondary, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun ProbeRanking(pal: com.ghlink.app.ui.theme.Palette, results: List<com.ghlink.app.core.MirrorProbeResult>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = pal.surface),
        border = BorderStroke(1.dp, pal.border)
    ) {
        Column(Modifier.padding(18.dp)) {
            Text("镜像测速排名", color = pal.textPrimary, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            results.take(8).forEachIndexed { i, r ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val badgeColor = when (i) { 0 -> pal.good; 1 -> pal.textSecondary; else -> pal.bad }
                    Box(Modifier.size(24.dp).clip(CircleShape).background(badgeColor.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", color = badgeColor, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.mirror.name, color = pal.textPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when {
                                !r.ok -> "不可用${r.error?.let { "（$it）" } ?: ""}"
                                r.unstable -> "不稳定（先快后慢）"
                                r.rampUp -> "稳步爬升"
                                else -> "速度 ${formatSpeed(r.sustainedBps)}"
                            },
                            color = if (!r.ok) pal.danger else if (r.unstable) pal.warn else pal.textSecondary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    if (i == 0 && r.ok) {
                        Text("最佳", color = pal.brand, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    } else {
                        Text(
                            if (r.ok) formatSpeed(r.sustainedBps) else "—",
                            color = pal.textSecondary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorCard(pal: com.ghlink.app.ui.theme.Palette, state: com.ghlink.app.core.TaskState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = pal.surface),
        border = BorderStroke(1.dp, pal.danger.copy(alpha = 0.5f))
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(pal.danger.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
                Text("!", color = pal.danger, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text("出错了", color = pal.danger, style = MaterialTheme.typography.titleMedium)
                Text(state.error.ifBlank { "未知错误" }, color = pal.textSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "—"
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

private fun formatTime(ms: Long): String {
    if (ms <= 0) return ""
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
}