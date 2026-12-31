package io.github.xc3qaq.opencodefold.port

import ai.opencode.app.BuildConfig
import ai.opencode.core.motion.Motion
import ai.opencode.core.motion.MotionPhase
import ai.opencode.core.motion.PageTransitions
import ai.opencode.core.motion.rememberReduceMotion
import ai.opencode.core.ui.*
import ai.opencode.feature.settings.*
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

private enum class Page(val title: String) {
    HOME("设置"), INTERFACE("界面"), RUNTIME("运行环境"), DEVICE("设备权限"), ABOUT("关于项目"), CREDITS("项目鸣谢")
}

internal fun shizukuNotice(uid: Int, enabled: Boolean): String? {
    if (uid != 0) return null
    val prefix = if (enabled) "" else "开启后，"
    return "Shizuku 当前由 Root 激活。${prefix}智能体可通过 Shizuku 使用 Root 权限，不受「Root 权限」开关影响。"
}

class SettingsActivity : ComponentActivity() {
    private val runtime by lazy { RuntimeInstall(this) }
    private val device by lazy { DeviceShell(this) }
    private var enabled by mutableStateOf(emptySet<DeviceTool>())
    private var shizuku by mutableStateOf(ToolAccess.NoService)
    private var shizukuServiceUid by mutableIntStateOf(-1)
    private var root by mutableStateOf(ToolAccess.NoSu)
    private var page by mutableStateOf(Page.HOME)

    private val received = Shizuku.OnBinderReceivedListener { refreshShizuku() }
    private val disconnected = Shizuku.OnBinderDeadListener { refreshShizuku() }
    private val permission = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == 1) {
            refreshShizuku()
            if (result == PackageManager.PERMISSION_GRANTED) {
                if (shizuku == ToolAccess.Ready) setTool(DeviceTool.SHIZUKU, true)
                else shizuku.reason?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        page = savedInstanceState?.getString("page")?.let(Page::valueOf) ?: Page.HOME
        enabled = device.enabled()
        Shizuku.addBinderReceivedListener(received)
        Shizuku.addBinderDeadListener(disconnected)
        Shizuku.addRequestPermissionResultListener(permission)
        setContent {
            OpenCodeAppTheme {
                val reduce = rememberReduceMotion()
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                val slide = with(LocalDensity.current) { PageTransitions.SlideDistance.roundToPx() }
                val aboutPop = remember(reduce) {
                    NavDisplay.popTransitionSpec {
                        ContentTransform(EnterTransition.None, fadeOut(Motion.swap.animation(MotionPhase.Exit, reduce)),
                            targetContentZIndex = -1f, sizeTransform = null)
                    }
                }
                NavDisplay(
                    backStack = when (page) {
                        Page.HOME -> listOf(Page.HOME)
                        Page.CREDITS -> listOf(Page.HOME, Page.ABOUT, Page.CREDITS)
                        else -> listOf(Page.HOME, page)
                    },
                    onBack = ::back,
                    transitionSpec = { PageTransitions.forward(slide, rtl, reduce) },
                    popTransitionSpec = { PageTransitions.backward(slide, rtl, reduce) },
                    predictivePopTransitionSpec = { PageTransitions.predictiveBack(slide, rtl, reduce) },
                    entryProvider = { route ->
                        NavEntry(route, metadata = if (route == Page.ABOUT) aboutPop else emptyMap()) { Screen(route) }
                    },
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("page", page.name)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        enabled = device.enabled()
        if (page == Page.DEVICE) refreshPermissions()
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(received)
        Shizuku.removeBinderDeadListener(disconnected)
        Shizuku.removeRequestPermissionResultListener(permission)
        super.onDestroy()
    }

    private fun back() {
        page = when (page) {
            Page.HOME -> {
                finish()
                return
            }
            Page.CREDITS -> Page.ABOUT
            else -> Page.HOME
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Screen(route: Page) {
        val list = rememberLazyListState()
        val behavior = rememberOpenCodeLargeTopBarScrollBehavior(list)
        val canvas = OpenCodeTheme.colors.groupedCanvas
        MaterialTheme(typography = SettingsText.typography) {
            Scaffold(
                modifier = Modifier.nestedScroll(behavior.nestedScrollConnection),
                containerColor = canvas,
                topBar = {
                    OpenCodeLargeTopBar(route.title, behavior, containerColor = canvas,
                        navigation = { OpenCodeTopBarBackButton(::back) })
                },
            ) { insets ->
                Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxWidth(), state = list,
                        contentPadding = PaddingValues(bottom = 24.dp)) {
                        when (route) {
                            Page.HOME -> home()
                            Page.INTERFACE -> item { InterfaceOptions() }
                            Page.RUNTIME -> item { RuntimeOptions() }
                            Page.DEVICE -> permissions()
                            Page.ABOUT -> aboutProject { page = Page.CREDITS }
                            Page.CREDITS -> projectCredits()
                        }
                    }
                }
            }
        }
    }

    private fun LazyListScope.home() {
        settingsSection("categories") {
            CompositionLocalProvider(LocalSettingsRowIcons provides true) {
                SettingsRow("界面", "desktopcomputer", value = modeTitle(UiMode.mode(this@SettingsActivity))) {
                    page = Page.INTERFACE
                }
                SettingsDivider(inset = true)
                SettingsRow("运行环境", "server.rack", value = if (runtime.installed) runtime.description else "未安装") {
                    page = Page.RUNTIME
                }
                SettingsDivider(inset = true)
                SettingsRow("设备权限", "key.fill", value = enabled.joinToString("、") { it.title }.ifEmpty { "全部关闭" }) {
                    refreshPermissions()
                    page = Page.DEVICE
                }
                SettingsDivider(inset = true)
                SettingsRow(Page.ABOUT.title, "info.circle", value = "OpenCode Fold ${BuildConfig.VERSION_NAME}") {
                    page = Page.ABOUT
                }
            }
        }
    }

    private fun modeTitle(mode: String) = if (mode == UiMode.MODE_MOBILE) "OpenCode Mobile" else "OpenCode Desktop"

    @Composable
    private fun InterfaceOptions() {
        var selected by rememberSaveable { mutableStateOf(UiMode.mode(this)) }
        SettingsSection {
            for (mode in listOf(UiMode.MODE_DESKTOP, UiMode.MODE_MOBILE)) {
                if (mode == UiMode.MODE_MOBILE) SettingsDivider()
                SettingsRowFrame(Modifier.selectable(selected == mode, role = Role.RadioButton, onClick = { selected = mode })) {
                    SettingsRowText(modeTitle(mode), null, Modifier.weight(1f))
                    if (selected == mode) OpenCodeIcon(SFSymbol.Checkmark, null, tint = OpenCodeTheme.colors.selection)
                }
            }
        }
        OpenCodePrimaryButton("保存并打开", onClick = {
            UiMode.setMode(this, selected)
            startActivity(Intent(this, Launch::class.java).setAction(UiMode.ACTION_OPEN_MAIN)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            finish()
        }, modifier = Modifier.padding(16.dp).fillMaxWidth())
    }

    @Composable
    private fun RuntimeOptions() {
        var mirror by remember { mutableStateOf(runtime.mirror) }
        var confirm by remember { mutableStateOf(false) }
        val installed = runtime.installed
        val size by produceState(if (installed) "计算中…" else "—", installed) {
            if (installed) value = withContext(Dispatchers.IO) { containerSize() }
        }
        SettingsSection {
            SettingsValueRow("状态", when {
                !installed -> "未安装"
                LocalServer.updating && LocalServer.progress?.first != -1 -> "更新中"
                runtime.needsUpdate -> "待更新"
                else -> "已安装"
            })
            SettingsDivider()
            SettingsValueRow("运行环境", runtime.description)
            SettingsDivider()
            SettingsValueRow("容器占用", size)
            SettingsDivider()
            SettingsValueRow("可用空间", "%.1f GiB".format(runtime.available / 1073741824.0))
            SettingsDivider()
            SettingsMenuRow("下载源", if (mirror) "国内镜像" else "官方源", mirror,
                options = listOf(SettingsMenuOption(false, "官方源"), SettingsMenuOption(true, "国内镜像")),
                onSelect = { mirror = it; runtime.mirror = it })
        }
        SettingsSection(header = "重置") {
            SettingsButtonRow("一键重装", onClick = {
                if (LocalServer.reinstalling || LocalServer.progress?.first in 0..99) {
                    Toast.makeText(this@SettingsActivity, "环境正在安装中，请稍候", Toast.LENGTH_SHORT).show()
                } else confirm = true
            }, destructive = true)
        }
        if (confirm) OpenCodeAlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("确认一键重装？") },
            text = {
                Text("容器内的项目、Documents 文件、会话历史、配置、模型密钥、登录凭据和已安装的软件包都会被永久删除。\n\n手机内部存储（/sdcard）和系统授权不受影响。重装需重新下载约 ${mib(runtime.downloadSize)}，完成后重新选择界面。")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    LocalServer.requestReinstall(applicationContext)
                    startActivity(Intent(this, Launch::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    finish()
                }) { Text("全部删除并重装", color = OpenCodeTheme.colors.destructive) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } },
        )
    }

    private fun containerSize(): String {
        val total = runCatching {
            Files.walk(File(filesDir, "ubuntu").toPath()).use { paths ->
                paths.filter { !Files.isSymbolicLink(it) }.mapToLong { runCatching { Files.size(it) }.getOrDefault(0L) }.sum()
            }
        }.getOrElse { return "—" }
        val gb = total / 1073741824.0
        return if (gb >= 0.1) "%.2f GiB".format(gb) else mib(total)
    }

    private fun LazyListScope.permissions() {
        val notice = shizukuNotice(shizukuServiceUid, DeviceTool.SHIZUKU in enabled)
        settingsSection("tools", footer = notice?.let { footerText(it) }) {
            PermissionRow(DeviceTool.SHELL, ToolAccess.Ready,
                "AI 可以用 OpenCode Fold 的应用权限在手机上执行命令，例如查询 Android 版本。")
            SettingsDivider()
            PermissionRow(DeviceTool.SHIZUKU, shizuku,
                "智能体可以通过 Shizuku 执行系统命令，权限取决于 Shizuku 的激活方式。")
            SettingsDivider()
            PermissionRow(DeviceTool.ROOT, root,
                "允许 AI 直接通过 su 以超级用户身份执行命令，包括修改系统文件和其他应用的数据。此开关不影响 Shizuku。")
        }
    }

    @Composable
    private fun PermissionRow(tool: DeviceTool, access: ToolAccess, description: String) {
        var showHelp by remember { mutableStateOf(false) }
        val checked = tool in enabled
        val active = access.canToggle(checked)
        SettingsRowFrame(Modifier.toggleable(checked, enabled = active, role = Role.Switch, onValueChange = {
            when {
                !it -> setTool(tool, false)
                tool == DeviceTool.ROOT -> checkRoot(true)
                tool == DeviceTool.SHIZUKU -> requestShizuku()
                else -> setTool(tool, true)
            }
        })) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(tool.title, style = SettingsText.title, modifier = Modifier.weight(1f, fill = false),
                    color = if (active) OpenCodeTheme.colors.text else OpenCodeTheme.colors.tertiaryText)
                IconButton(onClick = { showHelp = true }) {
                    OpenCodeIcon(SFSymbol.ExclamationmarkCircle, "${tool.title}说明",
                        size = OpenCodeIconSize.small, tint = OpenCodeTheme.colors.secondaryText)
                }
            }
            OpenCodeSwitch(checked, null, enabled = active)
        }
        if (showHelp) OpenCodeAlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text(tool.title) },
            text = {
                Text(listOfNotNull(description, access.reason, "开启后对本机所有项目和会话生效。").joinToString("\n\n"))
            },
            confirmButton = { TextButton(onClick = { showHelp = false }) { Text("知道了") } },
        )
    }

    private fun setTool(tool: DeviceTool, on: Boolean) {
        device.set(tool, on)
        enabled = device.enabled()
    }

    private fun refreshPermissions() {
        if (root != ToolAccess.Checking) {
            root = if (hasSu()) ToolAccess.Request else ToolAccess.NoSu
            if (root == ToolAccess.Request && DeviceTool.ROOT in enabled) checkRoot(false)
        }
        refreshShizuku()
    }

    private fun refreshShizuku() {
        var uid = -1
        shizuku = runCatching {
            if (!Shizuku.pingBinder()) return@runCatching ToolAccess.NoService
            if (Shizuku.getVersion() < 11) return@runCatching ToolAccess.Outdated
            uid = Shizuku.getUid()
            when {
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> shizukuAccess(uid)
                Shizuku.shouldShowRequestPermissionRationale() -> ToolAccess.Denied
                else -> ToolAccess.Request
            }
        }.getOrDefault(ToolAccess.NoService)
        shizukuServiceUid = if (shizuku == ToolAccess.NoService) -1 else uid
    }

    private fun requestShizuku() {
        refreshShizuku()
        when (shizuku) {
            ToolAccess.Ready -> setTool(DeviceTool.SHIZUKU, true)
            ToolAccess.Request -> runCatching { Shizuku.requestPermission(1) }
                .onFailure { shizuku = ToolAccess.Denied }
            else -> Unit
        }
    }

    private fun checkRoot(enable: Boolean) {
        if (root == ToolAccess.Checking) return
        root = ToolAccess.Checking
        lifecycleScope.launch {
            val granted = withContext(Dispatchers.IO) { runCatching { rootAvailable() }.getOrDefault(false) }
            root = if (granted) ToolAccess.Ready else ToolAccess.Denied
            if (enable && granted) setTool(DeviceTool.ROOT, true)
            if (enable && !granted) Toast.makeText(this@SettingsActivity, "未获得 Root 授权", Toast.LENGTH_SHORT).show()
        }
    }
}
