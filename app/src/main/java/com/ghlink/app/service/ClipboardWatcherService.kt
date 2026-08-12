package com.ghlink.app.service

import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.ghlink.app.core.LinkParser

/**
 * 剪贴板监听服务：应用打开期间持续监听剪贴板变化。
 * 检测到 GitHub 链接后通过回调/广播交给主界面处理。
 */
class ClipboardWatcherService : Service() {

    companion object {
        const val ACTION_CLIPBOARD_LINK = "com.ghlink.app.CLIPBOARD_LINK"
        const val EXTRA_URL = "url"

        private var listener: ((String) -> Unit)? = null

        fun setListener(l: ((String) -> Unit)?) {
            listener = l
        }
    }

    private var clipboard: ClipboardManager? = null
    private var lastClip: String? = null

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        val text = readClipboard() ?: return@OnPrimaryClipChangedListener
        if (text == lastClip) return@OnPrimaryClipChangedListener
        lastClip = text
        val url = LinkParser.extractFromText(text) ?: return@OnPrimaryClipChangedListener
        listener?.invoke(url)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        clipboard?.addPrimaryClipChangedListener(clipListener)
        return START_STICKY
    }

    override fun onDestroy() {
        clipboard?.removePrimaryClipChangedListener(clipListener)
        super.onDestroy()
    }

    private fun readClipboard(): String? {
        return try {
            val clip = clipboard?.primaryClip ?: return null
            if (clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString() else null
        } catch (e: Exception) {
            null
        }
    }
}