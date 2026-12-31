package io.github.xc3qaq.opencodefold.port

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Rect
import android.graphics.Typeface
import android.view.View
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.roundToInt
import org.json.JSONObject

private const val BG_COLOR = 0xff161616.toInt()
private val FADE_EASE = PathInterpolator(0f, 0f, 0.58f, 1f)

class WordmarkDrawView(
    context: Context,
    private val strokePx: Float,
    color: Int = 0x805c5c5c.toInt()
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        strokeJoin = Paint.Join.MITER
    }
    private val drawPath = Path()
    private val paths = SVG_PATHS.map(::parseSvg)
    private val letterLengths = FloatArray(paths.size) { totalLength(paths[it]) }
    private var animator: ValueAnimator? = null

    var progress: Float = 0f
        set(value) {
            field = value
            invalidate()
        }

    fun start(durationMs: Long = 1000L, onDone: () -> Unit) {
        stop()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            progress = 1f
            onDone()
            return
        }
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = PathInterpolator(0f, 0f, 0.58f, 1f)
            addUpdateListener { progress = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        progress = 1f
                        onDone()
                    }
                }
            })
            start()
        }
    }

    fun stop() {
        animator?.removeAllListeners()
        animator?.removeAllUpdateListeners()
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f) return
        val s = minOf(vw / VIEW_W, vh / VIEW_H)
        val ox = (vw - VIEW_W * s) / 2f
        val oy = (vh - VIEW_H * s) / 2f
        paint.strokeWidth = strokePx / s
        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(s, s)
        val p = progress.coerceIn(0f, 1f)
        for (i in paths.indices) {
            if (p >= 1f) {
                canvas.drawPath(paths[i], paint)
                continue
            }
            val target = letterLengths[i] * p
            if (target <= 0f) continue
            drawPath.reset()
            val pm = PathMeasure(paths[i], false)
            var acc = 0f
            do {
                val l = pm.length
                if (l > 0f && target > acc) pm.getSegment(0f, minOf(l, target - acc), drawPath, true)
                acc += l
            } while (pm.nextContour() && acc < target)
            canvas.drawPath(drawPath, paint)
        }
        canvas.restore()
    }

    companion object {
        private const val VIEW_W = 234f
        private const val VIEW_H = 42f

        // 上游 Desktop splash.rs 官方 8 段轮廓路径（viewBox 234×42）
        val SVG_PATHS = listOf(
            "M18 12H6V30H18V12ZM24 36H0V6H24V36Z",
            "M36 30H48V12H36V30ZM54 36H36V42H30V6H54V36Z",
            "M84 24H66V30H84V36H60V6H84V24ZM66 18H78V12H66V18Z",
            "M108 12H96V36H90V6H108V12ZM114 36H108V12H114V36Z",
            "M144 12H126V30H144V36H120V6H144V12Z",
            "M168 12H156V30H168V12ZM174 36H150V6H174V36Z",
            "M198 12H186V30H198V12ZM204 36H180V6H198V0H204V36Z",
            "M216 12V18H228V12H216ZM234 24H216V30H234V36H210V6H234V24Z"
        )

        private fun totalLength(path: Path): Float {
            val pm = PathMeasure(path, false)
            var sum = 0f
            do { sum += pm.length } while (pm.nextContour())
            return sum
        }

        private fun parseSvg(d: String): Path {
            val tokens = Regex("[MHVZ]|-?\\d+(?:\\.\\d+)?").findAll(d).map { it.value }.toList()
            val path = Path()
            var i = 0
            var cx = 0f
            var cy = 0f
            while (i < tokens.size) {
                when (val cmd = tokens[i++]) {
                    "M" -> {
                        cx = tokens[i++].toFloat()
                        cy = tokens[i++].toFloat()
                        path.moveTo(cx, cy)
                    }
                    "H" -> {
                        cx = tokens[i++].toFloat()
                        path.lineTo(cx, cy)
                    }
                    "V" -> {
                        cy = tokens[i++].toFloat()
                        path.lineTo(cx, cy)
                    }
                    "Z" -> path.close()
                    else -> throw IllegalArgumentException("Unexpected token $cmd")
                }
            }
            return path
        }
    }
}

internal data class DesktopLayout(val bottom: Boolean = false, val zoom: Float = 1f) {
    companion object {
        fun read(context: Context): DesktopLayout {
            val file = context.filesDir.resolve("data/rune-opencode.debug/opencode.sqlite")
            if (!file.isFile) return DesktopLayout()
            return runCatching {
                val flags = SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
                SQLiteDatabase.openDatabase(file.path, null, flags) { }.use { db ->
                    val sql = "SELECT key,value FROM state WHERE name='opencode.global.dat' AND key IN ('settings.v3','zoom')"
                    db.rawQuery(sql, null).use { rows ->
                        var bottom = false
                        var zoom = 1f
                        while (rows.moveToNext()) {
                            val value = rows.getString(1)
                            when (rows.getString(0)) {
                                "settings.v3" -> bottom = JSONObject(value).optJSONObject("general")
                                    ?.optString("mobileTitlebarPosition") == "bottom"
                                "zoom" -> zoom = value.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(.5f, 3f) ?: 1f
                            }
                        }
                        DesktopLayout(bottom, zoom)
                    }
                }
            }.getOrDefault(DesktopLayout())
        }
    }
}

class StartupSplashOverlay(
    context: Context,
    initialProgress: Float,
    private val targetRect: ((FrameLayout) -> Rect)? = null
) : FrameLayout(context) {
    internal var desktop = DesktopLayout()
        set(value) {
            field = value
            requestLayout()
        }
    private val markView = WordmarkDrawView(context, context.resources.displayMetrics.density + 0.5f).apply {
        progress = initialProgress
    }
    private val loadingH = (context.resources.displayMetrics.density * 20 + 0.5f).toInt()
    private val loadingView = TextView(context).apply {
        text = "Loading..."
        textSize = 12f
        typeface = Typeface.createFromAsset(context.assets, "fonts/mono.ttf")
        setTextColor(0xff808080.toInt())
        alpha = 0f
        visibility = View.INVISIBLE
    }
    private var fadeAnimator: ValueAnimator? = null

    init {
        setBackgroundColor(BG_COLOR)
        isClickable = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        addView(markView)
        addView(loadingView)
        setOnApplyWindowInsetsListener { v, insets ->
            val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
    }

    private fun markRect(w: Int, h: Int): Rect {
        val zoom = (desktop.zoom * resources.configuration.fontScale.coerceIn(.5f, 3f)).coerceIn(.25f, 4f)
        val d = resources.displayMetrics.density * zoom
        val narrow = w / d < 768f || h / d < 500f
        val bottom = narrow && desktop.bottom
        val top = when {
            bottom -> 0f
            narrow && paddingTop > 0 -> 52f
            else -> 44f
        }
        val inset = if (narrow) 1f else 8f
        val pw = (w - paddingLeft - paddingRight) / d - 2f * inset
        val draftH = (h - paddingTop - paddingBottom) / d - top - 8f - (if (bottom) 36f else 0f)
        val bw = (pw - 48f).coerceIn(0f, 720f) * .8f
        val pitch = (bw / 78f).roundToInt().coerceAtLeast(3)
        val sw = pitch * 78
        val sh = pitch * 14
        val sx = ((pw - sw) / 2f).roundToInt()
        val sy = (maxOf(48f, .25375f * draftH) + (bw * 42f / 234f - sh) / 2f).roundToInt()
        val left = paddingLeft + ((inset + sx) * d).roundToInt()
        val y = paddingTop + ((top + sy) * d).roundToInt()
        return Rect(left, y, left + (sw * d).roundToInt(), y + (sh * d).roundToInt())
    }

    private fun resolveRect(w: Int, h: Int): Rect =
        targetRect?.invoke(this)?.takeIf { it.width() > 0 && it.height() > 0 } ?: markRect(w, h)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val r = resolveRect(w, h)
        markView.measure(MeasureSpec.makeMeasureSpec(r.width(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(r.height(), MeasureSpec.EXACTLY))
        loadingView.measure(MeasureSpec.makeMeasureSpec(r.width(), MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(loadingH, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rect = resolveRect(width, height)
        markView.layout(rect.left, rect.top, rect.right, rect.bottom)
        val lw = loadingView.measuredWidth
        val centerX = if (targetRect != null) markView.left + markView.width / 2 else paddingLeft + (width - paddingLeft - paddingRight) / 2
        val lt = markView.bottom + (resources.displayMetrics.density * 18 + 0.5f).toInt()
        loadingView.layout(centerX - lw / 2, lt, centerX + lw / 2, lt + loadingH)
    }

    fun startDraw(onDone: () -> Unit) = markView.start(1000L, onDone)

    fun showLoading() {
        loadingView.visibility = View.VISIBLE
        if (ValueAnimator.areAnimatorsEnabled()) loadingView.animate().alpha(1f).setDuration(200).start()
        else loadingView.alpha = 1f
    }

    fun fadeOut(onEnd: () -> Unit) {
        fadeAnimator?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            onEnd()
            return
        }
        fadeAnimator = ValueAnimator.ofFloat(alpha, 0f).apply {
            duration = 300L
            interpolator = FADE_EASE
            addUpdateListener { this@StartupSplashOverlay.alpha = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) onEnd()
                }
            })
            start()
        }
    }

    fun cleanup() {
        markView.stop()
        loadingView.animate().cancel()
        fadeAnimator?.removeAllListeners()
        fadeAnimator?.cancel()
        fadeAnimator = null
    }
}
