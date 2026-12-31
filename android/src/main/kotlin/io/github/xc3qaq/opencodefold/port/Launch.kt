package io.github.xc3qaq.opencodefold.port

import android.animation.ValueAnimator
import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.ComposeView
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import android.widget.*
import kotlin.math.roundToInt

class Launch : ComponentActivity() {
    private val runtime by lazy { RuntimeInstall(this) }
    private val bg = 0xff161616.toInt()
    private val cardBg = 0xff1c1c1c.toInt()
    private val fg = 0xfffafafa.toInt()
    private val muted = 0xffaeaeae.toInt()
    private val faint = 0xff808080.toInt()
    private val inverse = 0xffffffff.toInt()
    private val inverseInk = 0xff161616.toInt()
    private val dangerBg = 0xff461516.toInt()
    private val dangerFg = 0xfff17471.toInt()
    private val borderMuted = 0x14ffffff
    private val borderBase = 0x1affffff
    private val easeOut = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val mark by lazy { assets.open("wordmark.png").use { BitmapFactory.decodeStream(it) } }
    private val inter by lazy { resources.getFont(ai.opencode.core.R.font.inter) }
    private val monoReg by lazy { Typeface.createFromAsset(assets, "fonts/mono.ttf") }
    private val monoMed by lazy { Typeface.createFromAsset(assets, "fonts/mono-medium.ttf") }
    private lateinit var page: LinearLayout
    private lateinit var status: TextView
    private lateinit var statusDetail: TextView
    private lateinit var percent: TextView
    private lateinit var bar: View
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var slowDialog: AlertDialog? = null
    private var permPollAt = 0L
    private val slowTick = object : Runnable {
        override fun run() {
            maybeShowSlowPrompt()
            if (screen == "permissions" && System.currentTimeMillis() - permPollAt > 1000) {
                permPollAt = System.currentTimeMillis()
                permRefresh?.invoke()
            }
            if (active && !isFinishing) mainHandler.postDelayed(this, 250L)
        }
    }
    private var screen = ""
    private var active = false
    private var permRefresh: (() -> Unit)? = null
    private var picker: ComposeView? = null
    private var notifyAttempts = 0
    private var splashOverlay: StartupSplashOverlay? = null
    private var welcomeLogo: ImageView? = null
    private var splashDrawDone = false
    private var appReady = false
    private var splashFinishing = false
    private var splashToMain = false
    private val events = mutableListOf<String>()
    private val listener: (Int,String) -> Unit = { n, text -> update(n,text) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.setStatusBarContrastEnforced(false)
        window.setNavigationBarContrastEnforced(false)
        page = object : LinearLayout(this@Launch) {
            override fun onMeasure(width: Int, height: Int) {
                val pad = maxOf(dp(24), (MeasureSpec.getSize(width)-dp(420))/2)
                setPadding(pad,dp(12),pad,dp(16))
                super.onMeasure(width,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED))
                val viewport = MeasureSpec.getSize(height)
                val target = if (viewport > 0) maxOf(measuredHeight,viewport) else measuredHeight
                super.onMeasure(width,MeasureSpec.makeMeasureSpec(target,MeasureSpec.EXACTLY))
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            addView(page, -1, -2)
            setOnApplyWindowInsetsListener { v, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
        setContentView(scroll)
        registerBackHandler()
        when {
            LocalServer.reinstalling -> loading()
            intent?.action == UiMode.ACTION_OPEN_MAIN -> openForSettings()
            runtime.installed && allPermissionsGranted() -> start()
            runtime.installed -> {
                permissions()
                if (state == null) showStartupSplash(false)
            }
            LocalServer.progress != null -> loading()
            else -> {
                when {
                    runtime.partial || state?.getBoolean("setup") == true -> setup()
                    state?.getBoolean("permissions") == true -> permissions()
                    else -> welcome()
                }
                if (state == null) showStartupSplash(false)
            }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        out.putBoolean("setup",screen == "setup" || screen == "loading")
        out.putBoolean("permissions",screen == "permissions")
        super.onSaveInstanceState(out)
    }

    private fun scheduleSlowTick() {
        mainHandler.removeCallbacks(slowTick)
        mainHandler.post(slowTick)
    }

    override fun onResume() {
        super.onResume()
        active = true
        LocalServer.listener = listener
        if (LocalServer.awaitingConfirmation.isNotEmpty() && screen != "permissions" && screen != "confirm") {
            confirmUpdate()
        } else LocalServer.progress?.let { update(it.first,it.second) }
        permRefresh?.invoke()
        scheduleSlowTick()
    }

    override fun onPause() {
        active = false
        mainHandler.removeCallbacks(slowTick)
        if (LocalServer.listener === listener) LocalServer.listener = null
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(slowTick)
        removePicker()
        slowDialog?.dismiss()
        slowDialog = null
        removeSplashOverlay()
        super.onDestroy()
    }

    private fun registerBackHandler() = onBackPressedDispatcher.addCallback(this) {
        if (splashOverlay != null) {
            if (splashToMain) moveTaskToBack(true) else removeSplashOverlay()
            return@addCallback
        }
        when {
            screen == "confirm" -> finishAndRemoveTask()
            screen == "permissions" -> if (runtime.installed) moveTaskToBack(true) else welcome()
            screen == "setup" && !runtime.installed -> permissions()
            screen == "loading" || screen == "interface" -> moveTaskToBack(true)
            else -> {
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        }
    }

    private fun dp(n: Int) = (n*resources.displayMetrics.density+0.5f).toInt()
    private fun hairline() = maxOf(1,(resources.displayMetrics.density*0.5f+0.5f).toInt())

    private fun roundRect(color: Int, strokeColor: Int = 0, radius: Int = 6) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (strokeColor != 0) setStroke(hairline(),strokeColor)
        }

    private fun text(value: String, size: Float = 13f, color: Int = fg, center: Boolean = false, weight: Int = 400, mono: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = if (mono) (if (weight >= 500) monoMed else monoReg) else Typeface.create(inter,weight,false)
            gravity = if (center) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
            setLineSpacing(dp(2).toFloat(),1f)
        }

    private fun gap(size: Int, weight: Float = 0f) =
        page.addView(View(this), LinearLayout.LayoutParams(1,dp(size),weight))

    private fun reset(name: String) {
        val direction = if (name == "welcome" || screen == "loading") -1 else 1
        screen = name
        permRefresh = null
        removePicker()
        page.animate().cancel()
        page.removeAllViews()
        (page.parent as ScrollView).scrollTo(0,0)
        page.alpha = 1f
        page.translationY = 0f
        if (ValueAnimator.areAnimatorsEnabled()) {
            page.alpha = 0f
            page.translationY = (direction*dp(8)).toFloat()
            page.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(easeOut).start()
        }
    }

    private fun logo(scaleIn: Boolean = false, width: Int = 188, height: Int = 36): ImageView {
        val view = ImageView(this).apply {
            setImageBitmap(mark)
            contentDescription = "OpenCode"
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        page.addView(view, LinearLayout.LayoutParams(dp(width),dp(height)))
        if (scaleIn && ValueAnimator.areAnimatorsEnabled()) {
            view.scaleX = 0.96f
            view.scaleY = 0.96f
            view.animate().scaleX(1f).scaleY(1f).setDuration(360).setInterpolator(easeOut).start()
        }
        return view
    }

    private fun button(title: String, kind: Int = 0, height: Int = 44, click: () -> Unit): TextView {
        val shape = roundRect(if (kind == 0) inverse else Color.TRANSPARENT, if (kind == 1) borderMuted else 0, 8)
        val ripple = ColorStateList.valueOf(if (kind == 0) 0x2e000000 else 0x14ffffff)
        val ink = when (kind) { 0 -> inverseInk; 1 -> fg; else -> muted }
        return text(title,13f,ink,true,weight = if (kind == 2) 440 else 530).apply {
            gravity = Gravity.CENTER
            background = RippleDrawable(ripple,shape,roundRect(Color.TRANSPARENT,0,8))
            isFocusable = true
            setOnClickListener { click() }
        }.also {
            page.addView(it, LinearLayout.LayoutParams(-1,dp(height)))
        }
    }

    private fun backButton(click: () -> Unit): View {
        val icon = object : View(this) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = muted
                style = Paint.Style.STROKE
                strokeWidth = 1.5f*resources.displayMetrics.density
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            private val path = Path()
            override fun onDraw(canvas: Canvas) {
                val w = width.toFloat()
                val h = height.toFloat()
                path.reset()
                path.moveTo(w*0.58f,h*0.25f)
                path.lineTo(w*0.34f,h*0.5f)
                path.lineTo(w*0.58f,h*0.75f)
                canvas.drawPath(path,paint)
            }
        }
        return FrameLayout(this).apply {
            background = RippleDrawable(ColorStateList.valueOf(0x14ffffff),null,roundRect(Color.TRANSPARENT,0,6))
            contentDescription = "返回"
            isFocusable = true
            addView(icon, FrameLayout.LayoutParams(dp(22),dp(22),Gravity.CENTER))
            setOnClickListener { click() }
        }
    }

    private fun welcome() {
        reset("welcome")
        gap(0,0.7f)
        welcomeLogo = logo(scaleIn = true, width = 192, height = 38)
        gap(24)
        page.addView(text("把 OpenCode 装进口袋",22f,fg,true,weight = 600), LinearLayout.LayoutParams(-1,-2))
        gap(10)
        page.addView(text("在手机本地运行完整的开发环境\n无需电脑，开箱即用",13f,muted,true).apply {
            setLineSpacing(dp(5).toFloat(),1f)
        }, LinearLayout.LayoutParams(-1,-2))
        gap(28)

        val features = listOf(
            Triple(0,"本地终端与 Ubuntu 环境","独立沙盒运行，数据留在手机内"),
            Triple(1,"桌面 / 手机双界面","OpenCode Desktop 与官方 Mobile 随心切换"),
            Triple(2,"后台任务完成提醒","切后台或息屏持续运行，完成即通知")
        )
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(cardBg,borderMuted,8)
        }
        features.forEachIndexed { i, (kind, title, sub) ->
            if (i > 0) card.addView(View(this).apply { setBackgroundColor(borderMuted) }, LinearLayout.LayoutParams(-1,hairline()))
            val iconBox = FrameLayout(this).apply {
                background = roundRect(0x0fffffff,0,8)
                addView(featureIcon(kind), FrameLayout.LayoutParams(dp(18),dp(18),Gravity.CENTER))
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                addView(text(title,13.5f,fg,weight = 530))
                addView(text(sub,11.5f,muted).apply { setPadding(0,dp(2),0,0) })
            }
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14),0,dp(14),0)
                addView(iconBox, LinearLayout.LayoutParams(dp(32),dp(32)))
                addView(texts, LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin = dp(12) })
            }
            card.addView(row, LinearLayout.LayoutParams(-1,dp(60)))
        }
        page.addView(card, LinearLayout.LayoutParams(-1,-2))
        gap(0,1f)
        gap(24)
        button("开始使用",0,44) { permissions() }
        gap(14)
        page.addView(text("OpenCode Fold  ·  非官方 Android 移植版",11.5f,faint,true), LinearLayout.LayoutParams(-1,dp(20)))
    }

    private fun featureIcon(kind: Int): View = object : View(this) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fg
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()
        override fun onDraw(canvas: Canvas) {
            val s = minOf(width, height) / 24f
            paint.strokeWidth = 2.0f
            path.reset()
            canvas.save()
            canvas.scale(s, s)
            when (kind) {
                0 -> {
                    path.moveTo(5f,6f); path.lineTo(10f,11f); path.lineTo(5f,16f)
                    path.moveTo(12f,18f); path.lineTo(19f,18f)
                    canvas.drawPath(path, paint)
                }
                1 -> {
                    canvas.drawRoundRect(3f,5f,10f,19f,1.5f,1.5f,paint)
                    canvas.drawRoundRect(12.5f,7f,21f,18f,1.5f,1.5f,paint)
                }
                else -> {
                    path.moveTo(4.5f,16.5f); path.lineTo(19.5f,16.5f)
                    path.moveTo(6f,16.5f); path.lineTo(6f,10f)
                    path.cubicTo(6f,3.8f, 18f,3.8f, 18f,10f)
                    path.lineTo(18f,16.5f)
                    path.moveTo(10f,19f); path.quadTo(12f,21f, 14f,19f)
                    canvas.drawPath(path, paint)
                }
            }
            canvas.restore()
        }
    }

    private fun infoCard(rows: List<Pair<String,String>>): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14),dp(6),dp(14),dp(6))
            background = roundRect(cardBg,borderMuted,8)
        }
        rows.forEachIndexed { i, pair ->
            if (i > 0) card.addView(View(this).apply { setBackgroundColor(borderMuted) }, LinearLayout.LayoutParams(-1,hairline()))
            val line = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(34)
                addView(text(pair.first,13f,muted), LinearLayout.LayoutParams(-2,-2).apply { marginEnd = dp(8) })
                addView(text(pair.second,12f,fg,mono = true).apply {
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                }, LinearLayout.LayoutParams(0,-2,1f))
            }
            card.addView(line, LinearLayout.LayoutParams(-1,-2))
        }
        return card
    }

    private fun permissions() {
        reset("permissions")
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(text("开启所需权限",20f,fg,weight = 530), LinearLayout.LayoutParams(-2,-2))
        page.addView(header, LinearLayout.LayoutParams(-1,dp(36)))
        gap(12)
        page.addView(text("用于挂载内部存储、后台运行和完成通知。",13f,muted).apply {
            gravity = Gravity.START or Gravity.TOP
        }, LinearLayout.LayoutParams(-1,-2))
        gap(20)

        data class Item(val title: String, val granted: () -> Boolean, val open: () -> Unit)
        val items = listOf(
            Item("所有文件访问", { Environment.isExternalStorageManager() }) {
                try { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
                catch (_: ActivityNotFoundException) { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            },
            Item("通知", { Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED }) {
                if (Build.VERSION.SDK_INT >= 33) {
                    notifyAttempts++
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),2001)
                }
            },
            Item("后台运行（忽略电池优化）", { getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) }) {
                try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }
                catch (_: ActivityNotFoundException) { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            },
            Item("悬浮窗（后台防冻结）", { Settings.canDrawOverlays(this) }) {
                try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
                catch (_: ActivityNotFoundException) { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
            }
        )
        val statusViews = mutableListOf<TextView>()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(cardBg,borderMuted,8)
        }
        items.forEachIndexed { i, item ->
            if (i > 0) card.addView(View(this).apply { setBackgroundColor(borderMuted) }, LinearLayout.LayoutParams(-1,hairline()))
            val statusView = text("",12.5f,muted,false,weight = 500).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
            statusViews.add(statusView)
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14),0,dp(14),0)
                background = RippleDrawable(ColorStateList.valueOf(0x14ffffff),roundRect(cardBg,0,8),roundRect(cardBg,0,8))
                isFocusable = true
                addView(text(item.title,13.5f,fg), LinearLayout.LayoutParams(0,-2,1f))
                addView(statusView, LinearLayout.LayoutParams(-2,-2))
                setOnClickListener { item.open() }
            }
            card.addView(row, LinearLayout.LayoutParams(-1,dp(48)))
        }
        lateinit var nextBtn: TextView
        fun refresh() {
            var count = 0
            items.forEachIndexed { i, item ->
                val ok = item.granted()
                if (ok) count++
                statusViews[i].text = if (ok) "已开启" else "去开启 ›"
                statusViews[i].setTextColor(if (ok) 0xff8fd6a4.toInt() else fg)
            }
            val all = count == items.size
            nextBtn.text = if (all) "下一步" else "还需开启 ${items.size-count} 项权限"
            nextBtn.isEnabled = all
            nextBtn.alpha = if (all) 1f else 0.4f
        }
        page.addView(card, LinearLayout.LayoutParams(-1,-2))
        gap(24,1f)
        nextBtn = button("下一步",0,44) {
            if (allPermissionsGranted()) {
                if (runtime.installed) start() else setup()
            }
        }
        permRefresh = { refresh() }
        refresh()
        gap(4)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if (requestCode == 2001 && Build.VERSION.SDK_INT >= 33
            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            && notifyAttempts > 0 && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            try { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName)) } catch (_: ActivityNotFoundException) {}
        }
        permRefresh?.invoke()
    }

    private fun removePicker() {
        val view = picker ?: return
        picker = null
        view.disposeComposition()
        (view.parent as? ViewGroup)?.removeView(view)
    }

    private fun uiModeScreen() {
        if (picker != null) return
        reset("interface")
        val view = ComposeView(this)
        picker = view
        view.setContent {
            InterfacePicker(UiMode.mode(this)) { mode ->
                if (!active || isFinishing) return@InterfacePicker
                UiMode.setMode(this, mode)
                removePicker()
                if (LocalServer.progress?.first == 100) openMain() else start()
            }
        }
        addContentView(view, ViewGroup.LayoutParams(-1, -1))
    }

    private fun sources(details: List<String> = listOf("cdimage.ubuntu.com · registry.npmjs.org","mirrors.ustc.edu.cn · registry.npmmirror.com")) {
        page.addView(text("下载源",12f,muted,weight = 500), LinearLayout.LayoutParams(-1,dp(18)))
        gap(8)
        var selected = if (runtime.mirror) 1 else 0
        val detail = text(details[selected],11f,faint,mono = true)
        val thumb = View(this).apply { background = roundRect(0xff2e2e2e.toInt(),borderBase,6) }
        val options = listOf("官方源","国内加速").map { title ->
            text(title,13f,fg,true).apply { gravity = Gravity.CENTER }
        }
        val row = LinearLayout(this).apply {
            options.forEach { addView(it, LinearLayout.LayoutParams(0,-1,1f)) }
        }
        fun refreshLabels() {
            options.forEachIndexed { i, item ->
                item.setTextColor(if (i == selected) fg else faint)
                item.typeface = Typeface.create(inter,if (i == selected) 530 else 440,false)
            }
        }
        refreshLabels()
        val track = object : FrameLayout(this) {
            var animateThumb = false
            override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                super.onLayout(changed,l,t,r,b)
                if (width <= 0 || height <= 0) return
                val inset = dp(3)
                val cell = width/2f
                val thumbW = (cell-inset*2).toInt().coerceAtLeast(1)
                val top = ((height-dp(34))/2).coerceAtLeast(0)
                thumb.layout(0,top,thumbW,top+dp(34))
                val targetX = (inset+selected*cell).toFloat()
                if (animateThumb && ValueAnimator.areAnimatorsEnabled()) {
                    thumb.animate().cancel()
                    thumb.animate().translationX(targetX).setDuration(160).setInterpolator(easeOut).start()
                } else {
                    thumb.animate().cancel()
                    thumb.translationX = targetX
                }
                animateThumb = false
            }
        }.apply {
            background = roundRect(0xff101010.toInt(),borderMuted,8)
            addView(thumb, FrameLayout.LayoutParams(1,dp(34)))
            addView(row, FrameLayout.LayoutParams(-1,-1))
        }
        options.forEachIndexed { index, item ->
            item.isFocusable = true
            item.setOnClickListener {
                if (selected == index) return@setOnClickListener
                selected = index
                runtime.mirror = index == 1
                refreshLabels()
                track.animateThumb = true
                track.requestLayout()
                detail.text = details[index]
                if (ValueAnimator.areAnimatorsEnabled()) {
                    detail.alpha = 0.35f
                    detail.animate().alpha(1f).setDuration(160).setInterpolator(easeOut).start()
                }
            }
        }
        page.addView(track, LinearLayout.LayoutParams(-1,dp(42)))
        gap(8)
        page.addView(detail, LinearLayout.LayoutParams(-1,-2))
    }

    private fun allPermissionsGranted(): Boolean =
        Environment.isExternalStorageManager()
            && (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
            && getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
            && Settings.canDrawOverlays(this)

    private fun setup(error: String? = null) {
        if (!allPermissionsGranted()) {
            permissions()
            return
        }
        val updating = runtime.needsUpdate || LocalServer.updating
        reset("setup")
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        if (!runtime.installed) {
            header.addView(backButton { permissions() }, LinearLayout.LayoutParams(dp(36),dp(36)))
            header.addView(text("配置运行环境",20f,fg,weight = 530), LinearLayout.LayoutParams(-2,-2).apply { leftMargin = dp(6) })
        } else {
            header.addView(text(if (updating) "更新失败" else "启动失败",20f,fg,weight = 530), LinearLayout.LayoutParams(-2,-2))
        }
        page.addView(header, LinearLayout.LayoutParams(-1,dp(36)))
        gap(10)
        if (!runtime.installed) {
            page.addView(text("本机运行 OpenCode，模型服务需联网。",13f,muted).apply {
                gravity = Gravity.START or Gravity.TOP
            }, LinearLayout.LayoutParams(-1,-2))
            gap(20)
            page.addView(infoCard(listOf(
                "Ubuntu" to "${runtime.ubuntuVersion} LTS · ARM64",
                "OpenCode" to runtime.cliVersion,
                "Git" to runtime.gitVersion,
                "ripgrep" to "16.0.0",
                "下载大小" to mib(runtime.downloadSize),
                "安装后占用" to "≈ 384 MiB",
                "可用空间" to "%.1f GiB".format(runtime.available/1073741824.0)
            )), LinearLayout.LayoutParams(-1,-2))
            gap(22)
        }
        if (!runtime.installed || updating) sources()
        gap(24,1f)
        if (error != null) {
            page.addView(text(error,12f,dangerFg).apply {
                setPadding(dp(12),dp(10),dp(12),dp(10))
                background = roundRect(dangerBg,0x40f17471,6)
                setLineSpacing(dp(3).toFloat(),1f)
            }, LinearLayout.LayoutParams(-1,-2))
            gap(14)
        }
        val title = when {
            runtime.installed -> "重试"
            runtime.partial -> "继续安装"
            error != null -> "重新下载"
            else -> "下载并安装"
        }
        button(title,0,44) { start() }
        gap(4)
    }

    private fun openMain() {
        if (!allPermissionsGranted()) {
            removeSplashOverlay()
            permissions()
            return
        }
        if (!UiMode.isChosen(this)) {
            removeSplashOverlay()
            uiModeScreen()
            return
        }
        val target = if (UiMode.mode(this) == UiMode.MODE_MOBILE) {
            if (screen == "interface") ai.opencode.app.LaunchBloomController.completeColdLaunch()
            UiMode.mobileIntent(this, fromSplash = splashOverlay != null)
        } else {
            Intent(this, OpenCodeMainActivity::class.java).apply {
                splashOverlay?.desktop?.let {
                    putExtra("bottomNavigation", it.bottom)
                    putExtra("desktopZoom", it.zoom)
                }
            }
        }
        startActivity(target)
        overridePendingTransition(0, 0)
        finish()
        overridePendingTransition(0, 0)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == UiMode.ACTION_OPEN_MAIN) openForSettings()
    }

    private fun openForSettings() {
        removeSplashOverlay()
        removePicker()
        when {
            LocalServer.reinstalling -> loading()
            !allPermissionsGranted() -> permissions()
            runtime.installed && LocalServer.progress?.first == 100 -> openMain()
            runtime.installed -> start()
            LocalServer.progress != null -> loading()
            else -> setup()
        }
    }

    private fun confirmUpdate() {
        val changes = LocalServer.awaitingConfirmation
        removeSplashOverlay()
        reset("confirm")
        page.addView(text("需要更新运行环境",20f,fg,weight = 530))
        gap(10)
        page.addView(text("更新后才能继续使用。项目、对话和配置都会保留。",13f,muted))
        gap(20)
        page.addView(infoCard(runtime.updateRows(changes)), LinearLayout.LayoutParams(-1,-2))
        gap(22)
        sources(runtime.updateSources(changes))
        gap(24,1f)
        button("立即更新",0,44) {
            runtime.confirm(changes)
            LocalServer.awaitingConfirmation = emptyList()
            start()
        }
        gap(4)
    }

    private fun start() {
        if (!allPermissionsGranted()) {
            permissions()
            return
        }
        if (LocalServer.awaitingConfirmation.isNotEmpty()) return confirmUpdate()
        if (runtime.installed && screen != "confirm" && !LocalServer.updating &&
            (!runtime.needsUpdate || LocalServer.progress == null)
        ) {
            screen = "boot"
            permRefresh = null
            page.visibility = View.INVISIBLE
            showStartupSplash(true)
            LocalServer.requestStart(this)
            return
        }
        loading()
        status.text = if (runtime.installed) "正在检查运行环境" else "正在连接下载源"
        statusDetail.text = ""
        statusDetail.visibility = View.INVISIBLE
        scheduleSlowTick()
        LocalServer.requestStart(this)
    }

    private fun loading() {
        reset("loading")
        val updating = runtime.installed && !LocalServer.reinstalling
        gap(0,1f)
        logo(width = 168, height = 34)
        gap(36)
        page.addView(text(if (updating) "正在更新运行环境" else "正在安装运行环境",16f,fg,true,weight = 500))
        gap(12)
        percent = text("",28f,fg,true,weight = 500,mono = true)
        page.addView(percent, LinearLayout.LayoutParams(-1,dp(40)))
        gap(16)
        bar = View(this).apply { setBackgroundColor(fg); pivotX = 0f; scaleX = 0f }
        page.addView(FrameLayout(this).apply {
            background = roundRect(0xff2a2a2a.toInt(),0,2)
            clipToOutline = true
            addView(bar, FrameLayout.LayoutParams(-1,-1))
        }, LinearLayout.LayoutParams(-1,dp(4)))
        gap(14)
        status = text(if (updating) "正在检查运行环境" else "正在准备安装",12f,muted,true)
        page.addView(status, LinearLayout.LayoutParams(-1,dp(22)))
        gap(4)
        statusDetail = text("",12f,faint,true,mono = true).apply { visibility = View.INVISIBLE }
        page.addView(statusDetail, LinearLayout.LayoutParams(-1,dp(20)))
        gap(24)
        if (!updating) page.addView(object : ImageView(this) {
            override fun onVisibilityAggregated(isVisible: Boolean) {
                super.onVisibilityAggregated(isVisible)
                val guide = drawable as? AnimatedImageDrawable ?: return
                if (isVisible && ValueAnimator.areAnimatorsEnabled()) guide.start() else guide.stop()
            }
        }.apply {
            val source = ImageDecoder.createSource(resources, ai.opencode.app.R.raw.settings_guide)
            setImageDrawable(ImageDecoder.decodeDrawable(source))
            adjustViewBounds = true
            background = roundRect(0xff1f1f1f.toInt(), radius = 12)
            clipToOutline = true
            contentDescription = "长按桌面上的 OpenCode Fold 图标，点设置，可管理界面、运行环境和设备权限"
        }, LinearLayout.LayoutParams(-1,-2))
        gap(0,1.15f)
        button("查看日志",2,40) { showLogs() }
        gap(4)
    }

    private fun maybeShowSlowPrompt() {
        if (slowDialog?.isShowing == true) {
            if (screen == "loading" && LocalServer.monitor.shouldPrompt(runtime.mirror)) return
            slowDialog?.dismiss()
            slowDialog = null
        }
        if (!active || isFinishing || screen != "loading") return
        if (!LocalServer.monitor.shouldPrompt(runtime.mirror)) return

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20),dp(22),dp(20),dp(16))
        }
        content.addView(text("您似乎是国内用户，并且勾选了官方源，并且下载速度过慢，是否重新更换镜像源继续执行安装逻辑？",14f,fg).apply {
            setLineSpacing(dp(4).toFloat(),1.2f)
            gravity = Gravity.START or Gravity.TOP
        }, LinearLayout.LayoutParams(-1,-2))

        val dialog = AlertDialog.Builder(this)
            .setView(content)
            .setCancelable(true)
            .create()
        dialog.setCanceledOnTouchOutside(false)

        fun addAction(title: String, primary: Boolean, gapBefore: Int, action: () -> Unit) {
            content.addView(View(this), LinearLayout.LayoutParams(1,dp(gapBefore)))
            val shape = roundRect(if (primary) inverse else Color.TRANSPARENT, if (primary) 0 else borderMuted, 8)
            val ripple = ColorStateList.valueOf(if (primary) 0x2e000000 else 0x14ffffff)
            val tv = text(title,13f,if (primary) inverseInk else fg,true,weight = 530).apply {
                gravity = Gravity.CENTER
                background = RippleDrawable(ripple,shape,roundRect(Color.TRANSPARENT,0,8))
                isFocusable = true
                setOnClickListener { action() }
            }
            content.addView(tv, LinearLayout.LayoutParams(-1,dp(44)))
        }

        addAction("是，更换镜像源",true,22) {
            dialog.dismiss()
            if (slowDialog === dialog) slowDialog = null
            runtime.mirror = true
            LocalServer.switchToMirror()
            status.text = "正在切换镜像源"
            statusDetail.text = ""
            statusDetail.visibility = View.INVISIBLE
        }
        addAction("不，就这样继续",false,10) {
            dialog.dismiss()
            if (slowDialog === dialog) slowDialog = null
            LocalServer.continueWithoutSwitch()
        }
        dialog.setOnCancelListener {
            if (slowDialog === dialog) slowDialog = null
            LocalServer.continueWithoutSwitch()
        }
        slowDialog = dialog
        dialog.show()
        dialog.window?.setBackgroundDrawable(roundRect(cardBg,borderBase,8))
        dialog.window?.setLayout(minOf(dp(400),resources.displayMetrics.widthPixels - dp(48)),android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun showLogs() {
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (runtime.installed) "更新日志" else "安装日志")
            .setMessage(if (events.isEmpty()) "暂无日志" else events.joinToString("\n"))
            .setPositiveButton("关闭",null)
            .show()
        dialog.window?.setBackgroundDrawable(roundRect(cardBg,borderBase,8))
        dialog.findViewById<TextView>(android.R.id.message)?.apply {
            setTextColor(muted)
            textSize = 12f
            typeface = monoReg
            setLineSpacing(dp(3).toFloat(),1f)
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xffa2bcff.toInt())
    }

    private fun showStartupSplash(toMain: Boolean) {
        if (splashOverlay != null) return
        splashToMain = toMain
        splashDrawDone = false
        appReady = !toMain || LocalServer.progress?.first == 100
        splashFinishing = false
        val target: ((FrameLayout) -> Rect)? = if (toMain) null else ::welcomeLogoRect
        val overlay = StartupSplashOverlay(this, 0f, target)
        splashOverlay = overlay
        (findViewById(android.R.id.content) as ViewGroup).addView(overlay, ViewGroup.LayoutParams(-1, -1))
        if (!toMain || UiMode.mode(this) == UiMode.MODE_MOBILE) {
            overlay.startDraw(::onSplashDrawDone)
            return
        }
        lifecycleScope.launch {
            val layout = withContext(Dispatchers.IO) { DesktopLayout.read(applicationContext) }
            if (splashOverlay !== overlay) return@launch
            overlay.desktop = layout
            overlay.startDraw(::onSplashDrawDone)
        }
    }

    private fun welcomeLogoRect(ov: FrameLayout): Rect {
        val v = welcomeLogo ?: return Rect()
        val d = v.drawable ?: return Rect()
        if (v.width <= 0 || v.height <= 0 || d.intrinsicWidth <= 0 || d.intrinsicHeight <= 0) return Rect()
        val s = minOf(v.width.toFloat() / d.intrinsicWidth, v.height.toFloat() / d.intrinsicHeight)
        val dw = d.intrinsicWidth * s
        val dh = d.intrinsicHeight * s
        val host = ov.parent as? View ?: return Rect()
        val vo = layoutOffsetIn(v, host) ?: return Rect()
        val oo = layoutOffsetIn(ov, host) ?: return Rect()
        val left = (vo.first - oo.first + (v.width - dw) / 2f).roundToInt()
        val top = (vo.second - oo.second + (v.height - dh) / 2f).roundToInt()
        return Rect(left, top, left + dw.roundToInt(), top + dh.roundToInt())
    }

    private fun layoutOffsetIn(view: View, stop: View): Pair<Float, Float>? {
        var x = 0f
        var y = 0f
        var cur: View = view
        while (cur !== stop) {
            val par = cur.parent as? View ?: return null
            x += (cur.left - par.scrollX).toFloat()
            y += (cur.top - par.scrollY).toFloat()
            cur = par
        }
        return x to y
    }

    private fun onSplashDrawDone() {
        if (splashOverlay == null || splashFinishing) return
        splashDrawDone = true
        if (appReady) proceedFromSplash() else splashOverlay?.showLoading()
    }

    private fun proceedFromSplash() {
        if (splashFinishing || (splashToMain && !active)) return
        splashFinishing = true
        if (splashToMain && !isFinishing) {
            openMain()
        } else {
            val overlay = splashOverlay
            overlay?.fadeOut { if (splashOverlay === overlay) removeSplashOverlay() }
        }
    }

    private fun removeSplashOverlay() {
        val overlay = splashOverlay ?: return
        splashOverlay = null
        overlay.cleanup()
        (overlay.parent as? ViewGroup)?.removeView(overlay)
        if (!isFinishing) page.visibility = View.VISIBLE
    }

    private fun update(n: Int, msg: String) {
        if (!active || isFinishing) return
        if (screen != "boot" && screen != "loading") return
        if (LocalServer.awaitingConfirmation.isNotEmpty()) return confirmUpdate()
        if (screen == "boot" && LocalServer.updating) {
            removeSplashOverlay()
            loading()
        }
        if (n < 0) {
            removeSplashOverlay()
            setup(msg)
            return
        }
        if (screen == "boot") {
            if (n == 100) {
                appReady = true
                if (splashDrawDone) proceedFromSplash()
            }
            return
        }
        if (n == 100) {
            openMain()
            return
        }
        val event = msg.substringBefore(" · ")
        if (events.lastOrNull() != event) events.add(event)
        status.text = event
        val detailMsg = msg.substringAfter(" · ", "")
        statusDetail.text = detailMsg
        statusDetail.visibility = if (detailMsg.isNotEmpty()) View.VISIBLE else View.INVISIBLE
        percent.text = "$n%"
        if (ValueAnimator.areAnimatorsEnabled()) {
            bar.animate().scaleX(n/100f).setDuration(180).setInterpolator(easeOut).start()
        } else bar.scaleX = n/100f
    }
}
