package io.github.xc3qaq.opencodefold.port

import ai.opencode.app.BuildConfig
import ai.opencode.app.R
import ai.opencode.core.motion.Motion
import ai.opencode.core.motion.rememberReduceMotion
import ai.opencode.core.ui.*
import ai.opencode.feature.settings.*
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import kotlin.math.abs

private const val PROJECT = "https://github.com/xc3qaq/OpenCode-Android-OpenCodeFold"
private val FoldGreen = Color(0xff42e59c)

private data class CreditItem(val title: String, val url: String, val summary: String)
private data class CreditGroup(val key: String, val header: String, val items: List<CreditItem>)

private val CREDIT_GROUPS = listOf(
    CreditGroup(
        key = "upstream",
        header = "核心上游",
        items = listOf(
            CreditItem("OpenCode", "https://github.com/anomalyco/opencode", "桌面界面与命令行服务 · MIT"),
            CreditItem("OpenCode Mobile", "https://github.com/anomalyco/opencode-mobile", "Android 客户端界面 · MIT"),
            CreditItem("Rune", "https://github.com/anomalyco/rune", "桌面渲染引擎与 Android 宿主 · MIT"),
            CreditItem("PsychoScript", "https://github.com/anomalyco/psychoscript", "Rune 内置脚本运行时"),
        ),
    ),
    CreditGroup(
        key = "runtime",
        header = "容器与系统桥接",
        items = listOf(
            CreditItem("Ubuntu Base", "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/", "24.04.5 ARM64 基础镜像与 Git 运行库"),
            CreditItem("tawcroot", "https://github.com/wmww/tawc", "独立 Android 容器隔离实现 · MIT"),
            CreditItem("ripgrep", "https://github.com/BurntSushi/ripgrep", "容器内置代码搜索工具 · MIT"),
            CreditItem("Shizuku", "https://github.com/RikkaApps/Shizuku-API", "设备权限授权与跨进程服务桥接 · MIT"),
        ),
    ),
    CreditGroup(
        key = "libraries",
        header = "压缩与字体",
        items = listOf(
            CreditItem("Zstandard & zstd-jni", "https://github.com/facebook/zstd", "桌面引擎高压缩打包与原生解压 · BSD"),
            CreditItem("Inter", "https://github.com/rsms/inter", "UI 界面字体 · SIL OFL 1.1"),
            CreditItem("IBM Plex Mono", "https://github.com/IBM/plex", "启动页与等宽字体 · SIL OFL 1.1"),
        ),
    ),
    CreditGroup(
        key = "notices",
        header = "完整声明",
        items = listOf(
            CreditItem("全部开源鸣谢", "$PROJECT/blob/HEAD/NOTICE.md", "上游版本、提交哈希与完整许可证索引"),
            CreditItem("桌面端依赖清单", "$PROJECT/blob/HEAD/licenses/desktop.md", "桌面引擎依赖、字体与图标集许可"),
        ),
    ),
)

internal fun LazyListScope.aboutProject(onOpenCredits: () -> Unit) {
    item("brand") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            FoldLogo()
            Text(stringResource(R.string.foldcode_app_name), style = OpenCodeTextStyles.title2,
                color = OpenCodeTheme.colors.strongText)
            Text("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", Modifier.padding(top = 4.dp),
                style = SettingsText.summary, fontFamily = OpenCodeFonts.monospace, color = OpenCodeTheme.colors.secondaryText)
        }
    }
    settingsSection("project") {
        ProjectLink("检查更新", "$PROJECT/releases", "GitHub Releases")
        SettingsDivider()
        ProjectLink("项目主页", PROJECT, "OpenCode 的非官方 Android 移植版")
    }
    settingsSection("credits") {
        SettingsRowFrame(onClick = onOpenCredits) {
            SettingsRowText("项目鸣谢", "核心上游、容器工具与开源组件", Modifier.weight(1f))
            OpenCodeIcon(SFSymbol.ChevronRight, null, size = OpenCodeIconSize.small, tint = OpenCodeTheme.colors.secondaryText)
        }
    }
}

internal fun LazyListScope.projectCredits() {
    for (group in CREDIT_GROUPS) {
        settingsSection(group.key, header = group.header) {
            group.items.forEachIndexed { index, item ->
                if (index > 0) SettingsDivider()
                ProjectLink(item.title, item.url, item.summary)
            }
        }
    }
}

@Composable
private fun ProjectLink(title: String, url: String, summary: String? = null) {
    val context = LocalContext.current
    SettingsRowFrame(onClick = {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "没有可打开此链接的应用", Toast.LENGTH_SHORT).show()
        }
    }) {
        SettingsRowText(title, summary, Modifier.weight(1f))
        OpenCodeIcon(SFSymbol.ArrowUpRight, null, size = OpenCodeIconSize.small, tint = OpenCodeTheme.colors.secondaryText)
    }
}

@Composable
private fun FoldLogo() {
    val reduce = rememberReduceMotion()
    val leaving = LocalNavAnimatedContentScope.current.transition.targetState == EnterExitState.PostExit
    var intro by rememberSaveable { mutableStateOf(!reduce) }
    var playing by remember { mutableStateOf(intro) }
    val fold = remember { Animatable(if (intro) 1f else 0f) }
    LaunchedEffect(playing, reduce, leaving) {
        if (!playing || leaving) return@LaunchedEffect
        val hold = if (intro) 0.48 else 0.3
        intro = false
        if (reduce) fold.snapTo(0f)
        else {
            if (fold.value == 0f) fold.animateTo(1f, Motion.easeOut(0.42))
            fold.animateTo(0f, Motion.easeInOut(0.34, delaySeconds = if (fold.value == 1f) hold else 0.0))
        }
        playing = false
    }

    val icon = painterResource(R.drawable.ic_launcher_foreground)
    val background = colorResource(R.color.ic_launcher_background)
    // 以 Fold 图标作为字标的首个 O。
    val letters = remember { WordmarkDrawView.SVG_PATHS.drop(1).map { PathParser().parsePathString(it).toPath() } }
    val corner = remember { Path().apply { moveTo(-1f, 0f); lineTo(0f, -1f); lineTo(0f, 0f); close() } }
    val ink = OpenCodeTheme.colors.text
    val interaction = remember { MutableInteractionSource() }
    val ripple = remember { Animatable(1f) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(reduce, leaving) {
        ripple.snapTo(1f)
        if (reduce || leaving) return@LaunchedEffect
        interaction.interactions.filterIsInstance<PressInteraction.Release>().collectLatest {
            origin = it.press.pressPosition
            ripple.snapTo(0f)
            ripple.animateTo(1f, Motion.easeOut(0.55))
        }
    }
    val tap = if (reduce || leaving) Modifier else Modifier.clickable(
        interactionSource = interaction, indication = null, role = Role.Button, onClickLabel = "播放折叠动画",
    ) { playing = true }
    Canvas(Modifier.widthIn(max = 360.dp).fillMaxWidth().height(112.dp)
        .semantics { contentDescription = "OpenCode Fold 标志" }
        .then(if (playing) Modifier.clearAndSetSemantics {} else Modifier)
        .then(tap)
        .drawBehind { drawPixelGrid(ink) }.graphicsLayer()) {
        val progress = fold.value
        val padding = 20.dp.toPx()
        val unit = (minOf(size.width, 264.dp.toPx()) - 2 * padding) / 234f
        val mark = lerp(40.dp.toPx(), 24 * unit, progress)
        val tail = 30 * unit * letters.size * progress
        val width = 2 * padding + mark + tail
        val height = 80.dp.toPx()
        if ((progress > 0f && progress < 1f) || ripple.value < 1f) {
            drawPixelRipples(progress, origin, ripple.value, width, height)
        }
        drawRoundRect(background, center - Offset(width / 2, height / 2), Size(width, height),
            CornerRadius(OpenCodeRadius.sheet.toPx()))
        val start = center.x - tail / 2
        val extent = 120.dp.toPx()
        scale(mark * 3 / extent, pivot = Offset(start, center.y)) {
            translate(start - extent / 2, center.y - extent / 2) {
                with(icon) { draw(Size(extent, extent)) }
            }
        }
        if (progress == 0f) return@Canvas
        val edge = start + mark / 2
        translate(edge - 24 * unit, center.y - 21 * unit) {
            scale(unit, pivot = Offset.Zero) {
                letters.forEachIndexed { i, path ->
                    val shown = ((progress * (letters.size + 1) - i) / 2).coerceIn(0f, 1f)
                    if (shown == 0f) return@forEachIndexed
                    val color = if (i < 3) Color(0xffb7b1b1) else Color(0xfff1ecec)
                    scale(shown, shown, pivot = Offset(30f * (i + 1), 36f)) {
                        drawPath(path, lerp(FoldGreen, color, shown))
                    }
                }
            }
        }
        // 遮住启动图标的固定折角，让同一枚折角沿字标下缘移动。
        val lift = 4 * progress * (1 - progress)
        val baseline = center.y + mark * .625f
        translate(edge, baseline) {
            scale(mark * .295f, pivot = Offset.Zero) { drawPath(corner, background) }
        }
        val inset = 10.dp.toPx() * progress
        translate(edge + tail + inset, baseline + inset + 8.dp.toPx() * lift) {
            scale(11.dp.toPx(), pivot = Offset.Zero) {
                drawPath(corner, FoldGreen)
            }
        }
    }
}

private fun DrawScope.drawPixelGrid(ink: Color) {
    val pitch = minOf(size.width / 42, size.height / 13)
    val pixel = 2.dp.toPx()
    for (x in -20..20) for (y in -6..6) {
        val fade = (1f - abs(x) / 21f) * (1f - abs(y) / 7f)
        drawRect(ink, center + Offset(x * pitch - pixel / 2, y * pitch - pixel / 2),
            Size(pixel, pixel), alpha = .26f * fade)
    }
}

private fun DrawScope.drawPixelRipples(fold: Float, origin: Offset, touch: Float, width: Float, height: Float) {
    val pitch = minOf(size.width / 42, size.height / 13)
    val radius = pitch * 24 * fold
    val spread = size.width * .65f * touch
    val band = pitch * 2.5f
    val pixel = 2.dp.toPx()
    val growth = 3.5.dp.toPx()
    for (x in -20..20) for (y in -6..6) {
        val delta = Offset(x * pitch, y * pitch)
        if (abs(delta.x) < width / 2 - pitch && abs(delta.y) < height / 2 - pitch) continue
        val point = center + delta
        val wave = 1f - abs(delta.getDistance() - radius) / band
        val tap = (1f - abs((point - origin).getDistance() - spread) / band) * (1f - touch)
        val strength = maxOf(wave * .8f, tap)
        if (strength <= 0f) continue
        val side = pixel + growth * strength
        drawRect(FoldGreen, point - Offset(side / 2, side / 2), Size(side, side), alpha = strength)
    }
}
