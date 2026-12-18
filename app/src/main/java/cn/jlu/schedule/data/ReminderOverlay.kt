package cn.jlu.schedule.data

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Layout
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 悬浮窗提醒：在屏幕顶部弹出提醒卡片，不依赖系统通知栏。
 * 视觉参考 ClassIsland 的上课提醒：顶部蓝色标题条 + 颜色交界处的 20 秒进度条 + 底部信息条，
 * 支持上划关闭，并跟随深色/浅色主题。
 */
object ReminderOverlay {
    private var overlayView: View? = null
    private var overlayWm: WindowManager? = null
    private var progressAnimator: ValueAnimator? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val autoDismiss = Runnable { dismiss() }

    fun canDraw(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context.applicationContext)

    fun show(context: Context, title: String, body: String, autoDismissMs: Long = 20_000L): Boolean {
        val app = context.applicationContext
        if (!canDraw(app)) return false
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        var ok = false
        val action = {
            ok = runCatching { addOverlay(app, wm, title, body, autoDismissMs) }.getOrDefault(false)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
            ok = true
        }
        return ok
    }

    private fun isDarkTheme(app: Context): Boolean {
        val appObj = app.applicationContext as? android.app.Application
        val mode = appObj?.let { AppRepository.get(it).settings.value.themeMode } ?: "system"
        return when (mode) {
            "dark" -> true
            "light" -> false
            else -> (app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
    }

    private fun addOverlay(app: Context, wm: WindowManager, title: String, body: String, autoDismissMs: Long): Boolean {
        dismiss(false)
        val dark = isDarkTheme(app)
        val density = app.resources.displayMetrics.density
        fun dp(v: Int) = (v * density + 0.5f).toInt()

        val card = LinearLayout(app).apply {
            orientation = LinearLayout.VERTICAL
            clipToOutline = true
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(if (dark) 0xFF111827.toInt() else Color.WHITE)
                if (dark) setStroke(dp(1), 0xFF334155.toInt())
            }
            elevation = dp(10).toFloat()
        }

        // 顶部蓝色标题条（ClassIsland 风格，深色模式下使用更深的蓝）
        val header = FrameLayout(app).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                if (dark) intArrayOf(0xFF0EA5E9.toInt(), 0xFF2563EB.toInt())
                else intArrayOf(0xFF45D1FF.toInt(), 0xFF1FAEEB.toInt())
            )
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        val titleView = TextView(app).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
            hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
            setLineSpacing(0f, 1.08f)
            setPadding(dp(14), dp(2), dp(14), dp(2))
        }
        header.addView(
            titleView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER }
        )

        // 颜色交界处的 20 秒颜色进度条
        val progress = ColorProgressView(app, dark)

        // 底部信息条：左侧时间/地点，右侧倒计时（加粗）
        val bodyRow = LinearLayout(app).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(if (dark) 0xFF111827.toInt() else 0xFFF8FAFC.toInt())
            }
        }
        val parts = body.split("·").map { it.trim() }.filter { it.isNotEmpty() }
        val leftText: String
        val rightText: String
        if (body.contains("·") && parts.size >= 2) {
            leftText = parts.dropLast(1).joinToString(" · ")
            rightText = parts.last()
        } else {
            leftText = body
            rightText = ""
        }
        val leftView = TextView(app).apply {
            text = leftText
            setTextColor(if (dark) 0xFFCBD5E1.toInt() else 0xFF1F2937.toInt())
            textSize = 14f
            setTypeface(Typeface.create("sans-serif", Typeface.NORMAL))
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = true
            breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
            hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
            setLineSpacing(0f, 1.12f)
        }
        bodyRow.addView(
            leftView,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (rightText.isNotBlank()) {
            val rightView = TextView(app).apply {
                text = rightText
                setTextColor(if (dark) 0xFFF8FAFC.toInt() else 0xFF111827.toInt())
                textSize = 14f
                setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = true
                breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
                hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
                setLineSpacing(0f, 1.12f)
            }
            bodyRow.addView(
                rightView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(10) }
            )
        }

        card.addView(
            header,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        card.addView(
            progress,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4))
        )
        card.addView(
            bodyRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val wrapper = SwipeUpDismissLayout(app) { dismiss(false) }.apply {
            setPadding(dp(10), 0, dp(10), 0)
            addView(
                card,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val resId = app.resources.getIdentifier("status_bar_height", "dimen", "android")
        val statusBarHeight = if (resId > 0) app.resources.getDimensionPixelSize(resId) else dp(24)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // 紧贴状态栏下方，避免悬浮窗位置偏低
            y = statusBarHeight + dp(4)
        }
        wm.addView(wrapper, params)
        wrapper.alpha = 0f
        wrapper.translationY = -dp(24).toFloat()
        wrapper.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(200)
            .setInterpolator(DecelerateInterpolator())
            .start()
        overlayView = wrapper
        overlayWm = wm

        // 进度条走满（20 秒）后自动收回；autoDismiss 作为兜底
        progressAnimator?.cancel()
        progressAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = autoDismissMs
            interpolator = LinearInterpolator()
            addUpdateListener { anim -> progress.progress = anim.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (progressAnimator === animation) dismiss()
                }
            })
            start()
        }
        mainHandler.removeCallbacks(autoDismiss)
        mainHandler.postDelayed(autoDismiss, autoDismissMs)
        return true
    }

    fun dismiss(animate: Boolean = true) {
        mainHandler.removeCallbacks(autoDismiss)
        val anim = progressAnimator
        progressAnimator = null
        runCatching { anim?.cancel() }
        val v = overlayView ?: return
        val wm = overlayWm
        overlayView = null
        overlayWm = null
        if (wm == null) return
        if (animate) {
            // 条目结束/超时：向上滑出并淡出后再移除
            v.animate().cancel()
            v.animate()
                .translationY(-v.height.coerceAtLeast(1).toFloat() - 100f)
                .alpha(0f)
                .setDuration(220)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction { runCatching { wm.removeViewImmediate(v) } }
                .start()
        } else {
            runCatching { wm.removeViewImmediate(v) }
        }
    }

    /** 支持向上滑动关闭的容器；未发生上滑时正常把点击事件交给子 View（如「×」）。 */
    private class SwipeUpDismissLayout(context: Context, private val onDismiss: () -> Unit) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var startRawY = 0f
        private var dragging = false

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawY = ev.rawY
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && ev.rawY - startRawY < -slop) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }
            }
            return false
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawY = event.rawY
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (event.rawY - startRawY).coerceAtMost(0f)
                    translationY = dy
                    alpha = (1f + dy / (height.coerceAtLeast(1) * 1.6f)).coerceIn(0.25f, 1f)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dy = translationY
                    if (dy < -height.coerceAtLeast(1) * 0.16f) {
                        animate()
                            .translationY(-height.toFloat() - 100f)
                            .alpha(0f)
                            .setDuration(160)
                            .withEndAction { onDismiss() }
                            .start()
                    } else {
                        animate().translationY(0f).alpha(1f).setDuration(160).start()
                    }
                    dragging = false
                }
            }
            return true
        }
    }

    /** 位于标题条与信息条交界处的颜色进度条，20 秒内从透明底渐变为青蓝紫渐变填充。 */
    private class ColorProgressView(context: Context, private val dark: Boolean) : View(context) {
        var progress: Float = 0f
            set(value) {
                field = value.coerceIn(0f, 1f)
                invalidate()
            }
        private val bgPaint = Paint().apply { style = Paint.Style.FILL }
        private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var gradient: LinearGradient? = null

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            gradient = if (w > 0) {
                LinearGradient(
                    0f, 0f, w.toFloat(), 0f,
                    intArrayOf(0xFF22D3EE.toInt(), 0xFF3B82F6.toInt(), 0xFF8B5CF6.toInt()),
                    floatArrayOf(0f, 0.6f, 1f),
                    Shader.TileMode.CLAMP
                )
            } else null
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            bgPaint.color = if (dark) 0xFF334155.toInt() else 0xFFE2E8F0.toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
            if (progress <= 0f || width <= 0) return
            fgPaint.shader = gradient
            canvas.save()
            canvas.clipRect(0f, 0f, width * progress, height.toFloat())
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fgPaint)
            canvas.restore()
        }
    }
}