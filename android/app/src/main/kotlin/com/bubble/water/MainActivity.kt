package com.bubble.water

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.WindowManager
import com.ryanheise.just_audio.HxEqProcessor
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

/**
 * 启动 Activity：只负责把「媒体通知通道」挂上，并把原生媒体服务预热起来。
 *
 * 媒体通知不再走 audio_service / just_audio_background（它的按钮靠
 * MediaButtonReceiver 广播 + keycode 路由，在 vivo / OriginOS 上会被拦截，
 * 表现为「通知能显示、点了没反应」）。这里用栖音同款方案：
 * 原生 MiuMediaService + 显式 PendingIntent 按钮 + 框架 MediaSession。
 */
class MainActivity : FlutterActivity() {

    private var mediaChannel: MethodChannel? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        // 系统分享：播放页「分享」按钮把歌曲信息丢给系统分享面板
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "bubble/share")
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "text" -> {
                        val args = call.arguments as? Map<*, *>
                        val text = (args?.get("text") as? String).orEmpty()
                        val subject = (args?.get("subject") as? String).orEmpty()
                        try {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                                if (subject.isNotEmpty()) {
                                    putExtra(Intent.EXTRA_SUBJECT, subject)
                                }
                            }
                            startActivity(Intent.createChooser(send, "分享到"))
                            result.success("ok")
                        } catch (e: Throwable) {
                            result.error("fail", e.message ?: "分享失败", null)
                        }
                    }
                    else -> result.notImplemented()
                }
            }

        // 外部存储授权：下载成品要写进用户自选的 Music / Download 文件夹，
        // Android 11+ 只有 MANAGE_EXTERNAL_STORAGE 能直接写公共目录。
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "bubble/storage")
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "hasAllFiles" -> {
                        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            android.os.Environment.isExternalStorageManager()
                        } else {
                            true
                        }
                        result.success(ok)
                    }
                    "requestAllFiles" -> {
                        try {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                val it = Intent(
                                    android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    android.net.Uri.parse("package:$packageName")
                                )
                                startActivity(it)
                            }
                        } catch (_: Throwable) {
                        }
                        result.success(null)
                    }
                    else -> result.notImplemented()
                }
            }

        // 稳定设备标识：ANDROID_ID 在「清除应用数据 / 覆盖安装 / 卸载重装」
        // 后都保持不变（恢复出厂才会变）。卡密凭它记住设备：用户清数据后
        // 随机 did 和本地令牌都没了，但凭这个硬件号能从服务端找回授权，
        // 不用重新输卡密。这里只回传 SHA-256 派生值，不暴露原始 ANDROID_ID。
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "bubble/device")
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "hwid" -> {
                        try {
                            val raw = android.provider.Settings.Secure.getString(
                                contentResolver,
                                android.provider.Settings.Secure.ANDROID_ID
                            ).orEmpty()
                            if (raw.isEmpty() || raw == "9774d56d682e549c") {
                                // 空 / 通用占位 ID 时回退到硬件特征串，保证稳定非空
                                val fallback = listOf(
                                    android.os.Build.BRAND, android.os.Build.MODEL,
                                    android.os.Build.BOARD, android.os.Build.BOOTLOADER,
                                    android.os.Build.HARDWARE, android.os.Build.SERIAL,
                                    packageName
                                ).joinToString("|")
                                val hex = java.security.MessageDigest.getInstance("SHA-256")
                                    .digest(fallback.toByteArray()).joinToString("") {
                                        (it.toInt() and 0xFF).toString(16).padStart(2, '0')
                                    }
                                result.success("hw" + hex.take(32))
                            } else {
                                val hex = java.security.MessageDigest.getInstance("SHA-256")
                                    .digest(raw.toByteArray()).joinToString("") {
                                        (it.toInt() and 0xFF).toString(16).padStart(2, '0')
                                    }
                                result.success("hw" + hex.take(32))
                            }
                        } catch (e: Throwable) {
                            result.success(null)
                        }
                    }
                    else -> result.notImplemented()
                }
            }

        // 应用内更新：下载新版 APK 并拉起安装
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "bubble/update")
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "installApk" -> {
                        val args = call.arguments as? Map<*, *>
                        val url = (args?.get("url") as? String).orEmpty()
                        val name = (args?.get("name") as? String).orEmpty()
                        val md5 = (args?.get("md5") as? String).orEmpty()
                        try {
                            UpdateInstaller.install(this, url, name, md5)
                            result.success("ok")
                        } catch (e: Throwable) {
                            result.error("fail", e.message ?: "下载失败", null)
                        }
                    }
                    else -> result.notImplemented()
                }
            }

        val ch = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "com.bubble.water/media")
        mediaChannel = ch
        MiuMediaBridge.channel = ch
        // 服务可能先于 FlutterEngine 起来，期间按下的按钮（尤其收藏）已暂存，
        // channel 就绪后立刻补发，避免「点了没反应」。
        MiuMediaBridge.flushPendingActions()
        ch.setMethodCallHandler { call, result ->
            when (call.method) {
                "start" -> {
                    try {
                        startForegroundService(Intent(this, MiuMediaService::class.java))
                    } catch (_: Throwable) {
                    }
                    result.success(null)
                }
                "update" -> {
                    val args = call.arguments as? Map<*, *>
                    val svc = MiuMediaBridge.service
                    if (args != null) {
                        if (svc != null) {
                            svc.update(args)
                        } else {
                            // 服务还没起来：先缓存这一帧，再把服务拉起来，
                            // 保证第一条通知就带着标题 / 封面
                            MiuMediaBridge.pending = args
                            try {
                                startForegroundService(Intent(this, MiuMediaService::class.java))
                            } catch (_: Throwable) {
                            }
                        }
                    }
                    result.success(null)
                }
                "stop" -> {
                    try {
                        stopService(Intent(this, MiuMediaService::class.java))
                    } catch (_: Throwable) {
                    }
                    result.success(null)
                }
                "requestNotificationPermission" -> {
                    // Android 13+ 没有这个运行时权限，媒体通知不会出现在通知栏
                    try {
                        if (android.os.Build.VERSION.SDK_INT >= 33 &&
                            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) {
                            requestPermissions(
                                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 9001
                            )
                        }
                    } catch (_: Throwable) {
                    }
                    result.success(null)
                }
                "openedFromNotification" -> {
                    val v = coldOpenPlayer
                    coldOpenPlayer = false
                    result.success(v)
                }
                else -> result.notImplemented()
            }
        }

        // HxCore 软件音频引擎：Dart 侧把品牌曲线下发到 ExoPlayer 的
        // PCM 处理器（HxEqProcessor）。不走系统 audiofx，vivo / iQOO 等
        // 封禁效果器的机型同样生效。
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "bubble/sfx")
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "probe" -> result.success(SfxProbe.probe())
                    "setCurve" -> {
                        val gains = call.argument<List<Double>>("gains")
                        val pre = call.argument<Double>("preGain") ?: 0.0
                        if (gains == null || gains.size != 5) {
                            result.error("bad_args", "gains must have 5 bands", null)
                        } else {
                            HxEqProcessor.setParams(
                                FloatArray(5) { gains[it].toFloat() },
                                pre.toFloat(),
                            )
                            result.success(true)
                        }
                    }
                    else -> result.notImplemented()
                }
            }

        // 桌面歌词系统悬浮窗：有 SYSTEM_ALERT_WINDOW 权限时由原生渲染，
        // 退到后台 / 回桌面仍显示；无权限时 Dart 侧自动降级回 App 内叠层。
        val lyricFloatCh = MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger, "bubble/lyricfloat"
        )
        LyricFloatOverlay.bind(this, lyricFloatCh)
        lyricFloatCh.setMethodCallHandler { call, result ->
            when (call.method) {
                "canDraw" -> result.success(LyricFloatOverlay.canDraw())
                "requestPermission" -> {
                    LyricFloatOverlay.requestPermission()
                    result.success(LyricFloatOverlay.canDraw())
                }
                "show" -> {
                    val args = call.arguments as? Map<*, *>
                    if (args != null) LyricFloatOverlay.show(args)
                    result.success(LyricFloatOverlay.isShowing())
                }
                "update" -> {
                    val args = call.arguments as? Map<*, *>
                    if (args != null) LyricFloatOverlay.update(args)
                    result.success(null)
                }
                "config" -> {
                    val args = call.arguments as? Map<*, *>
                    if (args != null) LyricFloatOverlay.config(args)
                    result.success(null)
                }
                "hide" -> {
                    LyricFloatOverlay.hide()
                    result.success(null)
                }
                else -> result.notImplemented()
            }
        }

        // 预热：只建 MediaSession、不占通知栏。SystemUI 首播那一瞬间就能绑定，
        // 避免「第一次播放状态栏不识别、第二次才正常」。
        try {
            startService(
                Intent(this, MiuMediaService::class.java)
                    .putExtra(MiuMediaService.EXTRA_WARM, true)
            )
        } catch (_: Throwable) {
        }
    }

    private var coldOpenPlayer = false

    /**
     * 防二次打包：证书指纹与本机签名不一致（被重签 / 套壳分发）时直接退出。
     * 调试包（FLAG_DEBUGGABLE）跳过，避免开发期自锁。
     */
    @Suppress("DEPRECATION")
    private fun verifySignature() {
        try {
            val ai = applicationInfo
            if ((ai.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) return
            val certs = packageManager.getPackageInfo(
                packageName,
                android.content.pm.PackageManager.GET_SIGNATURES
            ).signatures ?: return
            val md = java.security.MessageDigest.getInstance("SHA-256")
            md.update(certs[0].toByteArray())
            val hex = md.digest().joinToString("") {
                (it.toInt() and 0xFF).toString(16).padStart(2, '0')
            }
            if (!hex.equals(EXPECTED_CERT_SHA256, ignoreCase = true)) {
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        } catch (_: Throwable) {
        }
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        verifySignature()
        coldOpenPlayer = intent?.getBooleanExtra("miu_open_player", false) == true
        super.onCreate(savedInstanceState)
        // 强制窗口全屏延伸：内容画到状态栏/导航条后面，播放页封面才能铺满整屏。
        // 只靠 Flutter 侧的 edgeToEdge 在部分国产 ROM（以及 Android 15+ 的
        // 强制边到边策略）上会被系统栏背景顶回去，这里在原生层再兜一层。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        }
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val attrs = window.attributes
            attrs.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = attrs
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("miu_open_player", false)) coldOpenPlayer = true
    }

    companion object {
        // 与本机 bubble.jks 一致：被重签 / 套壳后指纹不同，直接拒绝运行
        private const val EXPECTED_CERT_SHA256 =
            "a14e66f7dcc962e4610827ed6559a77601183ddd0e0fa5035fdab898a69f77dc"
    }
}
