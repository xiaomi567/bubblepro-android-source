package com.bubble.water

import android.app.Activity
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import java.io.File
import java.security.MessageDigest

/**
 * 应用内更新：用系统 DownloadManager 下载新 APK，完成后直接拉起安装界面。
 *
 * 只做两件事：
 * 1. 下载（走系统下载器，通知栏可见进度，App 退到后台也能继续）
 * 2. 校验 MD5 → 拉起系统安装器（Android 8+ 若无「安装未知应用」权限，先跳到授权页）
 */
object UpdateInstaller {

    private const val REQ_TAG = "bubble_update"

    private var receiver: BroadcastReceiver? = null
    private var downloadId: Long = -1L
    private var activity: Activity? = null
    private var expectMd5: String = ""

    fun install(act: Activity, url: String, name: String, md5: String) {
        activity = act
        expectMd5 = md5.trim().lowercase()

        if (url.isEmpty()) {
            toast(act, "下载地址为空")
            return
        }

        try {
            val dm = act.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val safeName = name.ifBlank { "BubbleWater-update.apk" }
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle("气泡水音乐 新版本")
                .setDescription("正在下载 $safeName")
                .setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeName)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)

            // 复用同一条下载任务：先清掉同名旧任务，避免重复下载
            try {
                dm.remove(downloadId)
            } catch (_: Throwable) {
            }

            downloadId = dm.enqueue(req)
            register(act)
            toast(act, "已开始下载，完成后会自动安装")
        } catch (e: Throwable) {
            toast(act, "下载失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun register(act: Activity) {
        unregister()
        val r = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id != downloadId) return
                handleDone(id)
            }
        }
        receiver = r
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                act.registerReceiver(r, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                act.registerReceiver(r, filter)
            }
        } catch (_: Throwable) {
        }
    }

    private fun unregister() {
        val r = receiver ?: return
        receiver = null
        try {
            activity?.unregisterReceiver(r)
        } catch (_: Throwable) {
        }
    }

    private fun handleDone(id: Long) {
        val act = activity ?: return
        val dm = act.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        var uri: Uri? = null
        try {
            dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
                if (c != null && c.moveToFirst()) {
                    val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    if (status != DownloadManager.STATUS_SUCCESSFUL) {
                        toast(act, "下载未完成，请重试")
                        return
                    }
                    val idx = c.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                    val s = if (idx >= 0) c.getString(idx) else null
                    if (s != null) uri = Uri.parse(s)
                }
            }
        } catch (_: Throwable) {
        }

        if (uri == null) {
            toast(act, "找不到下载文件，请到下载目录手动安装")
            return
        }

        // MD5 校验放到子线程，避免卡住主线程
        val finalUri = uri!!
        Thread {
            val ok = expectMd5.isEmpty() || md5Of(act, finalUri) == expectMd5
            act.runOnUiThread {
                if (!ok) {
                    toast(act, "安装包校验失败，请重新下载")
                } else {
                    launchInstaller(act, finalUri)
                }
            }
        }.start()
    }

    private fun md5Of(act: Activity, uri: Uri): String {
        return try {
            val md = MessageDigest.getInstance("MD5")
            act.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Throwable) {
            ""
        }
    }

    private fun launchInstaller(act: Activity, uri: Uri) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                if (!act.packageManager.canRequestPackageInstalls()) {
                    toast(act, "请先允许「安装未知应用」，然后重新点击更新")
                    val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                        .setData(Uri.parse("package:${act.packageName}"))
                    act.startActivity(i)
                    return
                }
            } catch (_: Throwable) {
            }
        }
        try {
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            act.startActivity(i)
        } catch (e: Throwable) {
            toast(act, "无法启动安装器：${e.message ?: ""}")
        }
    }

    private fun toast(act: Activity, msg: String) {
        try {
            Toast.makeText(act, msg, Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
        }
    }

    /** 供调试 / 清理用 */
    fun cleanup(ctx: Context) {
        unregister()
        activity = null
        try {
            val f = File(ctx.getExternalFilesDir(null), "")
            f.exists()
        } catch (_: Throwable) {
        }
    }
}
