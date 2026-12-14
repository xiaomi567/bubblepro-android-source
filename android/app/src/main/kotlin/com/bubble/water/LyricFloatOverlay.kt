package com.bubble.water

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import io.flutter.plugin.common.MethodChannel

/**
 * 桌面歌词系统悬浮窗。
 *
 * 用 application 级 WindowManager 挂 TYPE_APPLICATION_OVERLAY，不依赖 Activity：
 * 退到后台 / 回桌面时进程只要还活着（媒体前台服务保活），歌词窗就一直在。
 * 歌词文本由 Dart 侧解析后经 MethodChannel 推过来，原生只负责渲染与拖拽。
 * 无 SYSTEM_ALERT_WINDOW 权限时 Dart 侧自动降级回 App 内叠层。
 */
object LyricFloatOverlay {
    private var wm: WindowManager? = null
    private var root: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var channel: MethodChannel? = null
    private var ctx: Context? = null
    private var locked = false

    fun bind(context: Context, ch: MethodChannel) {
        ctx = context.applicationContext
        channel = ch
    }

    fun canDraw(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)

    fun requestPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val c = ctx ?: return
                c.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${c.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Throwable) {
            }
        }
    }

    private fun dp(v: Int): Int {
        val c = ctx ?: return v
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), c.resources.displayMetrics
        ).toInt()
    }

    @SuppressLint("InflateParams")
    fun show(args: Map<*, *>) {
        hide()
        val c = ctx ?: return
        if (!canDraw()) return
        wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        locked = (args["locked"] as? Boolean) ?: false
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val w = dp(((args["width"] as? Number) ?: 300).toInt())
        val x = dp(((args["x"] as? Number) ?: 24).toInt())
        val y = dp(((args["y"] as? Number) ?: 120).toInt())
        params = WindowManager.LayoutParams(
            w,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
        }
        root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            // 去掉深色大黑框，仅文字 + 阴影保证任意背景可读
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        setupTouch()
        try {
            wm!!.addView(root, params)
        } catch (_: Throwable) {
            root = null
            params = null
            return
        }
        update(args)
    }

    private fun setupTouch() {
        var sx = 0
        var sy = 0
        var tx = 0f
        var ty = 0f
        root?.setOnTouchListener { v, e ->
            if (locked) {
                false
            } else when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = params?.x ?: 0
                    sy = params?.y ?: 0
                    tx = e.rawX
                    ty = e.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params?.x = sx + (e.rawX - tx).toInt()
                    params?.y = sy + (e.rawY - ty).toInt()
                    try {
                        wm?.updateViewLayout(v, params)
                    } catch (_: Throwable) {
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    try {
                        val density = ctx?.resources?.displayMetrics?.density ?: 1f
                        channel?.invokeMethod(
                            "onMoved",
                            mapOf(
                                "x" to ((params?.x ?: 0) / density).toDouble(),
                                "y" to ((params?.y ?: 0) / density).toDouble()
                            )
                        )
                    } catch (_: Throwable) {
                    }
                    false
                }
                else -> false
            }
        }
    }

    fun update(args: Map<*, *>) {
        val r = root ?: return
        (args["locked"] as? Boolean)?.let { locked = it }
        val lines = (args["lines"] as? List<*>)?.map { it.toString() } ?: emptyList()
        val active = (args["index"] as? Number)?.toInt() ?: 0
        r.removeAllViews()
        if (lines.isEmpty()) {
            r.addView(TextView(r.context).apply {
                text = "♪"
                setTextColor(Color.argb(160, 255, 255, 255))
                textSize = 13f
                gravity = Gravity.CENTER
                setShadowLayer(6f, 0f, 1f, Color.argb(200, 0, 0, 0))
            })
        } else {
            lines.forEachIndexed { i, t ->
                r.addView(TextView(r.context).apply {
                    text = t
                    gravity = Gravity.CENTER
                    maxLines = 2
                    setTextColor(
                        if (i == active) Color.rgb(247, 248, 250)
                        else Color.argb(128, 255, 255, 255)
                    )
                    textSize = if (i == active) 16f else 13f
                    setTypeface(null, if (i == active) Typeface.BOLD else Typeface.NORMAL)
                    setPadding(0, dp(3), 0, dp(3))
                    // 去黑框后用阴影保证浅色背景下白字仍清晰
                    setShadowLayer(6f, 0f, 1f, Color.argb(200, 0, 0, 0))
                })
            }
        }
    }

    fun config(args: Map<*, *>) {
        val p = params ?: return
        (args["width"] as? Number)?.let { p.width = dp(it.toInt()) }
        (args["x"] as? Number)?.let { p.x = dp(it.toInt()) }
        (args["y"] as? Number)?.let { p.y = dp(it.toInt()) }
        (args["locked"] as? Boolean)?.let { locked = it }
        try {
            wm?.updateViewLayout(root, p)
        } catch (_: Throwable) {
        }
    }

    fun hide() {
        try {
            if (root != null) wm?.removeView(root)
        } catch (_: Throwable) {
        }
        wm = null
        root = null
        params = null
    }

    fun isShowing(): Boolean = root != null
}
