package com.ghlink.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import com.ghlink.app.data.Settings
import com.ghlink.app.data.ThemePreset
import com.ghlink.app.ui.theme.LocalPalette
import com.ghlink.app.ui.theme.paletteFor

@Composable
fun SettingsScreen(
    settings: Settings,
    dark: Boolean,
    onSettingsChange: (Settings) -> Unit,
    onPickSaveDir: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = LocalPalette.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(pal.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Text("←", color = pal.textPrimary, style = MaterialTheme.typography.titleLarge)
                }
                Text("设置", style = MaterialTheme.typography.headlineMedium, color = pal.textPrimary)
            }
        }

        item { SectionCard(pal) { Text("配色主题", style = MaterialTheme.typography.titleMedium, color = pal.textPrimary) } }

        item {
            ThemePicker(
                current = settings.themePreset,
                dark = dark,
                onPick = { onSettingsChange(settings.copy(themePreset = it)) }
            )
        }

        item {
            SectionCard(pal) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("外观", color = pal.textPrimary, style = MaterialTheme.typography.titleMedium)
                        Text("深色/浅色/跟随系统", color = pal.textSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        item {
            AppearancePicker(
                pal = pal,
                current = settings.darkMode,
                onPick = { onSettingsChange(settings.copy(darkMode = it)) }
            )
        }

        item { SectionCard(pal) { Text("自动化", style = MaterialTheme.typography.titleMedium, color = pal.textPrimary) } }

        item {
            SwitchRow(
                pal = pal,
                title = "自动识别剪贴板",
                subtitle = "复制 GitHub 链接后自动开始分析",
                checked = settings.autoDetectClipboard,
                onChange = { onSettingsChange(settings.copy(autoDetectClipboard = it)) }
            )
        }

        item {
            SwitchRow(
                pal = pal,
                title = "自动开始下载",
                subtitle = "测速完成后无需确认直接下载",
                checked = settings.autoStartDownload,
                onChange = { onSettingsChange(settings.copy(autoStartDownload = it)) }
            )
        }

        item {
            SwitchRow(
                pal = pal,
                title = "慢速自动切换镜像",
                subtitle = "下载速度持续过低时自动切换到更优镜像",
                checked = settings.switchEnabled,
                onChange = { onSettingsChange(settings.copy(switchEnabled = it)) }
            )
        }

        item {
            SwitchRow(
                pal = pal,
                title = "多连接加速（分块下载）",
                subtitle = "将文件分成多块并行下载，配合断点续传大幅提速。默认关闭",
                checked = settings.multiConnection,
                onChange = { onSettingsChange(settings.copy(multiConnection = it)) }
            )
        }

        item { SectionCard(pal) { Text("下载位置", style = MaterialTheme.typography.titleMedium, color = pal.textPrimary) } }

        item {
            SaveDirCard(
                pal = pal,
                dirName = settings.saveDirName.ifBlank { "默认（下载/GitLink）" },
                onPick = onPickSaveDir,
                onReset = {
                    onSettingsChange(settings.copy(saveDirUri = "", saveDirName = ""))
                }
            )
        }

        item { SectionCard(pal) { Text("镜像管理", style = MaterialTheme.typography.titleMedium, color = pal.textPrimary) } }

        itemsIndexed(settings.mirrors) { index, mirror ->
            MirrorRow(
                pal = pal,
                name = mirror.name,
                note = mirror.note,
                enabled = true,
                onToggle = {
                    val list = settings.mirrors.toMutableList()
                    list.removeAt(index)
                    onSettingsChange(settings.copy(mirrors = list))
                }
            )
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SectionCard(pal: com.ghlink.app.ui.theme.Palette, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) { content() }
}

@Composable
private fun ThemePicker(current: ThemePreset, dark: Boolean, onPick: (ThemePreset) -> Unit) {
    val pal = LocalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ThemePreset.entries.forEach { preset ->
            val previewPal = paletteFor(preset, dark)
            val selected = preset == current
            val borderColor by animateColorAsState(
                if (selected) pal.accent else pal.border,
                tween(200), label = "border"
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(pal.surface)
                    .border(2.dp, borderColor, RoundedCornerShape(16.dp))
                    .clickable { onPick(preset) }
                    .padding(vertical = 12.dp)
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            androidx.compose.ui.graphics.Brush.linearGradient(
                                listOf(previewPal.accent, previewPal.brand)
                            )
                        )
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    preset.label,
                    color = if (selected) pal.accent else pal.textSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun AppearancePicker(
    pal: com.ghlink.app.ui.theme.Palette,
    current: String,
    onPick: (String) -> Unit
) {
    val options = listOf(
        "system" to "跟随系统",
        "dark" to "深色",
        "light" to "浅色"
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        options.forEach { (id, label) ->
            val selected = current == id
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) pal.accent.copy(alpha = 0.16f) else pal.surface)
                    .border(1.dp, if (selected) pal.accent else pal.border, RoundedCornerShape(12.dp))
                    .clickable { onPick(id) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    color = if (selected) pal.accent else pal.textSecondary,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun SaveDirCard(
    pal: com.ghlink.app.ui.theme.Palette,
    dirName: String,
    onPick: () -> Unit,
    onReset: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = pal.surface),
        border = BorderStroke(1.dp, pal.border)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(pal.surfaceAlt),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(Modifier.size(20.dp)) {
                        // 文件夹图标（简洁线稿）
                        androidx.compose.ui.graphics.Path().apply {
                            moveTo(2f, 4f)
                            lineTo(9f, 4f)
                            lineTo(11f, 6.5f)
                            lineTo(18f, 6.5f)
                            lineTo(18f, 15f)
                            lineTo(2f, 15f)
                            close()
                        }.let { p ->
                            drawPath(p, color = pal.accent, style = Stroke(1.8.dp.toPx()))
                        }
                        drawCircle(pal.accent, radius = 1.2.dp.toPx(), center = Offset(size.width * 0.45f, size.height * 0.5f))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("默认保存位置", color = pal.textPrimary, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(2.dp))
                    Text(dirName, color = pal.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(pal.accent.copy(alpha = 0.14f))
                        .clickable(onClick = onPick)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("选择目录", color = pal.accent, style = MaterialTheme.typography.labelLarge)
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(pal.surfaceAlt)
                        .clickable(onClick = onReset)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("恢复默认", color = pal.textSecondary, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    pal: com.ghlink.app.ui.theme.Palette,
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = pal.surface),
        border = BorderStroke(1.dp, pal.border)
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = pal.textPrimary, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = pal.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = pal.accent,
                    checkedThumbColor = pal.onAccent,
                    uncheckedTrackColor = pal.surfaceAlt,
                    uncheckedThumbColor = pal.textSecondary
                )
            )
        }
    }
}

@Composable
private fun MirrorRow(
    pal: com.ghlink.app.ui.theme.Palette,
    name: String,
    note: String,
    enabled: Boolean,
    onToggle: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = pal.surface),
        border = BorderStroke(1.dp, pal.border)
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (enabled) pal.success else pal.bad)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = pal.textPrimary, style = MaterialTheme.typography.titleMedium)
                if (note.isNotBlank()) {
                    Text(note, color = pal.textSecondary, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}