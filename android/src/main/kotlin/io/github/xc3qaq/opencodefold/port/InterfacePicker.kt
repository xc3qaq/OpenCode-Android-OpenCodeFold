package io.github.xc3qaq.opencodefold.port

import ai.opencode.core.store.Reduced
import ai.opencode.core.store.Reducer
import ai.opencode.core.store.Store
import ai.opencode.core.ui.AppTheme
import ai.opencode.core.ui.AppearanceColorScheme
import ai.opencode.core.ui.OpenCodeAppTheme
import ai.opencode.core.ui.OpenCodeIcon
import ai.opencode.core.ui.OpenCodePrimaryButton
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.SFSymbol
import ai.opencode.feature.drawer.motion.DrawerButton
import ai.opencode.feature.session.SessionFeature
import ai.opencode.feature.session.SessionView
import ai.opencode.feature.session.withRequestsConnectionIsAvailable
import ai.opencode.feature.settings.SettingsSegmentedControl
import ai.opencode.feature.transcript.TranscriptMediaProviders
import ai.opencode.server.OpenCodeServer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.rune.RuneView
import kotlin.math.abs
import kotlinx.coroutines.launch

@Composable
internal fun InterfacePicker(initial: String, enter: (String) -> Unit) {
    val modes = listOf(UiMode.MODE_DESKTOP, UiMode.MODE_MOBILE)
    val titles = listOf("Desktop", "Mobile")
    val pager = rememberPagerState(initialPage = modes.indexOf(initial).coerceAtLeast(0)) { modes.size }
    val scope = rememberCoroutineScope()
    val zoom = remember { Animatable(0f) }
    var opening by remember { mutableStateOf(false) }

    fun open(index: Int) {
        if (opening) return
        opening = true
        scope.launch {
            try {
                pager.animateScrollToPage(index)
                zoom.animateTo(1f, tween(260))
                enter(modes[index])
            } finally {
                opening = false
                zoom.snapTo(0f)
            }
        }
    }

    val background = Color(0xff161616)
    BoxWithConstraints(Modifier.fillMaxSize().background(background).safeDrawingPadding()) {
        val width = maxWidth
        val height = maxHeight
        val compact = height < 480.dp
        val controls = Modifier.widthIn(max = 468.dp).fillMaxWidth().padding(horizontal = 24.dp)
            .graphicsLayer { alpha = 1f - zoom.value }
        var headerHeight by remember { mutableIntStateOf(0) }
        var footerHeight by remember { mutableIntStateOf(0) }
        OpenCodeTheme(AppTheme.OpenCode, AppearanceColorScheme.Dark) {
            Column(
                Modifier.fillMaxSize().padding(vertical = if (compact) 8.dp else 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp),
            ) {
                Column(
                    controls.onSizeChanged { headerHeight = it.height },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!compact) Text("选择界面", color = Color.White, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
                    SettingsSegmentedControl(
                        options = titles.indices.toList(),
                        selected = pager.currentPage,
                        title = { titles[it] },
                        onSelect = { index ->
                            if (!opening) scope.launch { pager.animateScrollToPage(index) }
                        },
                    )
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val scale = (maxHeight / height).coerceIn(.01f, .78f)
                    val inset = width * (1f - scale) / 2
                    val shape = RoundedCornerShape(22.dp)
                    HorizontalPager(
                        state = pager,
                        contentPadding = PaddingValues(horizontal = inset),
                        pageSpacing = 14.dp,
                        beyondViewportPageCount = 1,
                        userScrollEnabled = !opening,
                        modifier = Modifier.fillMaxWidth().height(height * scale).graphicsLayer {
                            translationY = (footerHeight - headerHeight) * zoom.value / 2
                            scaleX = 1f + (1f / scale - 1f) * zoom.value
                            scaleY = scaleX
                        },
                    ) { index ->
                        Box(
                            Modifier.fillMaxSize().graphicsLayer {
                                val distance = abs(pager.getOffsetDistanceInPages(index)).coerceAtMost(1f)
                                scaleY = 1f - .08f * distance
                            }.clip(shape).background(background).border(1.dp, Color(0x40ffffff), shape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.requiredSize(width, height).graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }.clearAndSetSemantics {}) {
                                if (index == 0) DesktopPreview() else MobilePreview()
                            }
                            Box(Modifier.fillMaxSize().graphicsLayer {
                                alpha = abs(pager.getOffsetDistanceInPages(index)).coerceAtMost(1f) * .45f
                            }.background(Color.Black))
                            Box(Modifier.fillMaxSize().clickable(enabled = !opening, role = Role.Button, onClickLabel = "进入") {
                                open(index)
                            }.semantics { contentDescription = "OpenCode ${titles[index]}" })
                        }
                    }
                }
                Column(
                    controls.onSizeChanged { footerHeight = it.height },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OpenCodePrimaryButton(onClick = { open(pager.currentPage) }, modifier = Modifier.fillMaxWidth()) {
                        BasicText(
                            "进入 OpenCode ${titles[pager.currentPage]}",
                            Modifier.weight(1f, fill = false),
                            style = LocalTextStyle.current.copy(color = LocalContentColor.current, fontWeight = FontWeight.Medium),
                            maxLines = 1,
                            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp),
                        )
                        Spacer(Modifier.width(8.dp))
                        OpenCodeIcon(SFSymbol.ArrowRight, null, size = 18.dp)
                    }
                    if (!compact) Text("长按桌面图标，可在「设置」中切换界面", color = Color(0xffaeaeae),
                        fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun DesktopPreview() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = remember {
        RuneView(context, "opencode_desktop").apply {
            isFocusable = false
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
    }
    DisposableEffect(view) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            view.onDestroy()
        }
    }
    AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
}

@Composable
private fun MobilePreview() {
    val store = remember {
        val server = OpenCodeServer("http://127.0.0.1", "", "")
        val draft = SessionFeature.State.draft(server, null, emptyList()).withRequestsConnectionIsAvailable(false)
        Store<SessionFeature.State, SessionFeature.Action>(draft, Reducer { state, _ -> Reduced(state) })
    }
    DisposableEffect(store) { onDispose { store.close() } }
    OpenCodeAppTheme {
        TranscriptMediaProviders {
            SessionView(
                store, Modifier.fillMaxSize(),
                navigationIcon = { DrawerButton(badge = null, onOpenSessions = {}) },
                isInertPreview = true,
            )
        }
    }
}
