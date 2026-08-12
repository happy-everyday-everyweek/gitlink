package com.ghlink.app

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import okhttp3.OkHttpClient
import com.ghlink.app.core.DownloadCoordinator
import com.ghlink.app.core.FileSaver
import com.ghlink.app.data.Settings
import com.ghlink.app.data.SettingsStore
import com.ghlink.app.service.ClipboardWatcherService
import com.ghlink.app.ui.HomeScreen
import com.ghlink.app.ui.SettingsScreen
import com.ghlink.app.ui.theme.GitLinkTheme
import com.ghlink.app.ui.theme.paletteFor
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    private lateinit var settingsStore: SettingsStore
    private lateinit var historyStore: com.ghlink.app.data.HistoryStore
    private lateinit var coordinator: DownloadCoordinator
    private lateinit var okHttp: OkHttpClient

    private var settings by mutableStateOf(Settings())
    private var showSettings by mutableStateOf(false)
    private var clipboardManager: ClipboardManager? = null
    private var lastClip: String? = null
    private var lastUrl: String = ""

    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        val text = readClipboard() ?: return@OnPrimaryClipChangedListener
        if (text == lastClip) return@OnPrimaryClipChangedListener
        lastClip = text
        if (settings.autoDetectClipboard) {
            val url = com.ghlink.app.core.LinkParser.extractFromText(text)
            if (url != null) {
                runOnUiThread {
                    coordinator.start(text)
                    showSettings = false
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        settingsStore = SettingsStore(this)
        settings = settingsStore.load()
        historyStore = com.ghlink.app.data.HistoryStore(this)

        okHttp = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()

        coordinator = DownloadCoordinator(
            okHttp,
            contextProvider = { this },
            settingsProvider = { settings }
        )

        coordinator.setOnDone { _ ->
            showNotification("下载完成", "GitLink 已保存文件")
        }
        coordinator.setOnRecordCompleted { record ->
            historyStore.add(record)
        }
        coordinator.setOnNeedChoice { _ ->
            // 界面已展示选择卡片
        }

        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        // 处理外部打开意图（例如在浏览器中点击"使用 GitLink 打开"）
        handleIntent(intent)

        setContent {
            val sysDark = isSystemInDarkTheme()
            val isDark = when (settings.darkMode) {
                "light" -> false
                "dark" -> true
                else -> sysDark
            }
            GitLinkTheme(
                palette = paletteFor(settings.themePreset, isDark),
                dark = isDark
            ) {
                if (showSettings) {
                    SettingsScreen(
                        settings = settings,
                        dark = isDark,
                        onSettingsChange = {
                            settings = it
                            settingsStore.save(it)
                        },
                        onPickSaveDir = { openSaveDirPicker() },
                        onBack = { showSettings = false }
                    )
                } else {
                    HomeScreen(
                        coordinator = coordinator,
                        settings = settings,
                        historyStore = historyStore,
                        onOpenSettings = {
                            showSettings = true
                        }
                    )
                }
            }
        }

        maybeRequestNotificationPermission()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // 读取剪贴板首次内容
        val text = readClipboard()
        if (text != null && text != lastClip) {
            lastClip = text
            if (settings.autoDetectClipboard) {
                val url = com.ghlink.app.core.LinkParser.extractFromText(text)
                if (url != null) {
                    coordinator.start(text)
                }
            }
        }
        clipboardManager?.addPrimaryClipChangedListener(clipboardListener)
        startClipboardService()
    }

    override fun onPause() {
        clipboardManager?.removePrimaryClipChangedListener(clipboardListener)
        super.onPause()
    }

    override fun onDestroy() {
        clipboardManager?.removePrimaryClipChangedListener(clipboardListener)
        coordinator.cancel()
        super.onDestroy()
    }

    private fun handleIntent(intent: Intent?) {
        val data: Uri? = intent?.data
        if (data != null) {
            val host = data.host
            if (host != null && (host.contains("github.com") || host.contains("raw.githubusercontent"))) {
                val url = data.toString()
                // 重新构建完整 https 链接
                val full = "https://$host${data.path ?: ""}${if (data.query.isNullOrBlank()) "" else "?${data.query}"}"
                coordinator.start(full)
            }
        }
    }

    private fun readClipboard(): String? {
        return try {
            val clip = clipboardManager?.primaryClip ?: return null
            if (clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString() else null
        } catch (e: Exception) {
            null
        }
    }

    private fun startClipboardService() {
        runCatching {
            val intent = Intent(this, ClipboardWatcherService::class.java)
            ClipboardWatcherService.setListener { url ->
                if (settings.autoDetectClipboard) {
                    runOnUiThread {
                        coordinator.start(url)
                        showSettings = false
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startService(intent)
            } else {
                startService(intent)
            }
        }
    }

    private fun openSaveDirPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        }
        startActivityForResult(intent, REQ_SAVE_DIR)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SAVE_DIR && resultCode == Activity.RESULT_OK && data != null) {
            val uri = data.data ?: return
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val name = androidx.documentfile.provider.DocumentFile.fromTreeUri(this, uri)?.name ?: "自定义目录"
            settings = settings.copy(saveDirUri = uri.toString(), saveDirName = name)
            settingsStore.save(settings)
        }
    }

    private fun maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
            }
        }
    }

    private fun showNotification(title: String, text: String) {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "gitlink_download"
            if (Build.VERSION.SDK_INT >= 26) {
                val ch = NotificationChannel(channelId, "下载完成", NotificationManager.IMPORTANCE_DEFAULT)
                nm.createNotificationChannel(ch)
            }
            val notif = NotificationCompat.Builder(this, channelId)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            nm.notify(1001, notif)
        }
    }

    private companion object {
        const val REQ_SAVE_DIR = 9001
    }
}