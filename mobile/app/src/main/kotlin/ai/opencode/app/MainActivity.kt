package ai.opencode.app

import ai.opencode.feature.system.LeftToRight
import ai.opencode.feature.system.NotificationDestination
import ai.opencode.feature.system.SystemAction
import ai.opencode.feature.system.share.ShareConversation
import ai.opencode.server.LocalNetworkPermission
import ai.opencode.server.OpenCodePairingLink
import ai.opencode.server.ServerSharedKeys
import ai.opencode.server.OpenCodeServer
import ai.opencode.server.TranscriptCachePersistence
import ai.opencode.core.dependencies.dependency
import ai.opencode.core.diagnostics.PerfFrameSampler
import ai.opencode.core.diagnostics.PerfTimeline
import ai.opencode.core.sharing.shared
import ai.opencode.core.ui.ThemeSharedKeys
import ai.opencode.feature.composer.DictationPermissionClient
import ai.opencode.feature.system.notifications.NotificationPermission
import ai.opencode.feature.system.notifications.NotificationPermissionClient
import ai.opencode.feature.voice.VoiceMicrophonePermission
import android.Manifest
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.CompletableDeferred
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.ViewGroup
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import ai.opencode.devtools.DevTools
import ai.opencode.devtools.DevToolsOverlay
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import io.github.xc3qaq.opencodefold.port.StartupSplashOverlay
import ai.opencode.feature.drawer.HomeFeature
import ai.opencode.feature.drawer.SessionKeyboardShortcutHandler
import ai.opencode.feature.drawer.SessionKeyboardShortcutHost
import ai.opencode.feature.system.SessionWindowTarget
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The app's window. Its [Store] lives in a retained [RootStore] so configuration changes keep state
 * and in-flight effects. [route] turns intents into [AppFeature.Action]s.
 */
class MainActivity : ComponentActivity(), SessionKeyboardShortcutHost {
    private val root: RootStore by viewModels()
    private val store get() = root.store

    /** The microphone prompt in flight (one at a time; a second ask joins it). */
    private var microphoneRequest: CompletableDeferred<Boolean>? = null
    private val microphoneLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        microphoneRequest?.complete(granted)
        microphoneRequest = null
    }
    private var localNetworkRequest: CompletableDeferred<Boolean>? = null
    private val localNetworkLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        localNetworkRequest?.complete(granted)
        localNetworkRequest = null
    }
    private var removeRequesters: List<() -> Unit> = emptyList()
    override var sessionKeyboardShortcuts: SessionKeyboardShortcutHandler? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        LeftToRight.configuration(newBase)?.let(::applyOverrideConfiguration)
    }

    private class TouchModeExit(val at: Long, val hadFocus: Boolean)
    private val typedNavigationKeys = setOf(KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
    private var touchModeLeft: TouchModeExit? = null

    /**
     * A typed key with nothing focused would give key focus to the first control (Home's ☰), so the
     * key that leaves touch mode takes that focus back. Space and Return are consumed on press to
     * leave touch mode, so for those the release does.
     */
    private fun dropsTypedFocus(event: KeyEvent): Boolean {
        val exit = touchModeLeft ?: return false
        val consumedPress = event.action == KeyEvent.ACTION_UP && event.keyCode in typedNavigationKeys
        if (event.action != KeyEvent.ACTION_DOWN && !consumedPress) return false
        touchModeLeft = null
        val focused = currentFocus
        if (event.downTime > exit.at || exit.hadFocus || focused == null) return false
        val content = findViewById<ViewGroup>(android.R.id.content)
        val focusability = content.descendantFocusability
        content.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        focused.clearFocus()
        content.descendantFocusability = focusability
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // A process started for a backup or restore runs a plain Application, so nothing is installed.
        if (application !is OpenCodeApplication) {
            super.onCreate(savedInstanceState)
            Process.killProcess(Process.myPid())
            return
        }
        if (io.github.xc3qaq.opencodefold.port.LocalServer.progress?.first != 100 &&
            io.github.xc3qaq.opencodefold.port.RuntimeInstall(this).needsCheck
        ) {
            super.onCreate(savedInstanceState)
            startActivity(Intent(this, io.github.xc3qaq.opencodefold.port.Launch::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            finish()
            return
        }
        // Debug lab hooks run before anything reads the store.
        if (savedInstanceState == null) LabLaunch.apply(intent)
        // The transcript cache decodes off the main thread; the store's first read takes it.
        dependency(TranscriptCachePersistence).prefetch()
        // The window's store: the first window's, or a further window's on its own session.
        root.resolve(this, RootStore.target(intent, savedInstanceState))
        val splash = installSplashScreen()
        LaunchBloomController.start()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> store.send(AppFeature.Action.ForegroundChanged(true))
                    // Take what the share sheet left.
                    Lifecycle.Event.ON_RESUME -> {
                        SceneWindows.resumed(root)
                        store.send(AppFeature.Action.PendingSharesRequested)
                        registerPermissionRequesters()
                        ensureLocalServerSaved()
                    }
                    Lifecycle.Event.ON_PAUSE -> {
                        removeRequesters.forEach { it() }
                        removeRequesters = emptyList()
                    }
                    Lifecycle.Event.ON_STOP -> if (!isChangingConfigurations) store.send(AppFeature.Action.ForegroundChanged(false))
                    else -> Unit
                }
            },
        )
        // Developer tools (summon gesture, Tuning Panel, perf HUD): inert outside debug builds unless Developer Mode is on.
        if (savedInstanceState == null) {
            DevTools.handleLaunchIntent(intent)
            PerfTimeline.appLaunched()
            PerfFrameSampler.startIfRequested()
        }
        keepCallOnBack()
        setContent { DevToolsOverlay { AppView(store) } }
        var landing: StartupSplashOverlay? = null
        if (savedInstanceState == null && intent.getBooleanExtra("fromSplash", false)) {
            val content = findViewById<ViewGroup>(android.R.id.content)
            landing = StartupSplashOverlay(this, initialProgress = 1f)
            content.addView(landing, ViewGroup.LayoutParams(-1, -1))
        }
        splash.setKeepOnScreenCondition {
            val keep = LaunchBloomController.keepsCover(store.state.isColdLaunchContentReady)
            if (!keep) landing?.let { overlay ->
                landing = null
                overlay.postOnAnimation {
                    overlay.fadeOut { (overlay.parent as? ViewGroup)?.removeView(overlay) }
                }
            }
            keep
        }
        window.decorView.viewTreeObserver.addOnTouchModeChangeListener { inTouchMode ->
            touchModeLeft = if (inTouchMode) null else TouchModeExit(SystemClock.uptimeMillis(), currentFocus != null)
        }
        val callback = window.callback
        window.callback = object : Window.Callback by callback {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean = dropsTypedFocus(event) ||
                sessionKeyboardShortcuts?.onKeyEvent(event) == true ||
                callback.dispatchKeyEvent(event)
        }
        if (root.follows) followShownSession()
        followAppearanceNightMode()
        // A recreated activity already handled its launch intent.
        if (savedInstanceState == null) handle(intent)
    }

    /**
     * Back with a call live puts the window behind the others instead of closing it, so the call is
     * still there on coming back. Added before the content, so it runs first.
     */
    private fun keepCallOnBack() {
        val callback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                moveTaskToBack(true)
            }
        }
        onBackPressedDispatcher.addCallback(this, callback)
        lifecycleScope.launch {
            store.states.map { it.hasLiveCall }.distinctUntilChanged().collect { callback.isEnabled = it }
        }
    }

    /**
     * Calls and dictation ask for the microphone as they start; a call's first ask also asks for
     * notifications, for its ongoing notification.
     */
    private fun registerPermissionRequesters() {
        removeRequesters.forEach { it() }
        removeRequesters = listOf(
            dependency(VoiceMicrophonePermission).register {
                val granted = requestMicrophone()
                val notifications = dependency(NotificationPermissionClient)
                if (granted && notifications.status() == NotificationPermission.NotDetermined) notifications.request()
                granted
            },
            dependency(DictationPermissionClient).register { requestMicrophone() },
            dependency(LocalNetworkPermission).register { requestLocalNetwork() },
        )
    }

    private suspend fun requestLocalNetwork(): Boolean {
        val pending = localNetworkRequest ?: CompletableDeferred<Boolean>().also {
            localNetworkRequest = it
            localNetworkLauncher.launch(LocalNetworkPermission.PERMISSION)
        }
        return pending.await()
    }

    private suspend fun requestMicrophone(): Boolean {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return true
        val pending = microphoneRequest ?: CompletableDeferred<Boolean>().also {
            microphoneRequest = it
            microphoneLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
        return pending.await()
    }

    /** The splash's day/night colour follows the app's night mode, so that mirrors Appearance. */
    private fun followAppearanceNightMode() {
        if (Build.VERSION.SDK_INT < 31) return
        val uiModeManager = getSystemService(UiModeManager::class.java)
        lifecycleScope.launch {
            shared(ThemeSharedKeys.appearanceColorScheme).flow.collect { scheme ->
                val mode = when (scheme.isDark) {
                    true -> UiModeManager.MODE_NIGHT_YES
                    false -> UiModeManager.MODE_NIGHT_NO
                    null -> UiModeManager.MODE_NIGHT_AUTO
                }
                uiModeManager.setApplicationNightMode(mode)
            }
        }
    }

    /** On a tablet the window's restorable value follows the session it shows. */
    private fun followShownSession() {
        lifecycleScope.launch {
            store.states.collect { state ->
                val pending = root.pendingTarget ?: return@collect
                val home = state.home ?: return@collect
                if (root.shown?.sessionID == pending.sessionID) {
                    root.pendingTarget = null
                    return@collect
                }
                if (!home.snapshotLoaded || home.server.persistenceID != pending.serverID) return@collect
                root.pendingTarget = null
                store.send(AppFeature.Action.Home(HomeFeature.Action.SessionTapped(pending.sessionID)))
            }
        }
    }

    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        sessionKeyboardShortcuts?.let { data += it.group(this) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!root.follows) return
        val shown = root.shown ?: root.pendingTarget ?: return
        outState.putString(SessionWindowTarget.EXTRA_SERVER_ID, shown.serverID)
        outState.putString(SessionWindowTarget.EXTRA_SESSION_ID, shown.sessionID)
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (isTopResumedActivity) SceneWindows.resumed(root)
    }

    override fun onDestroy() {
        if (isFinishing) root.activityFinished()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // A window asked again for its own session shows it.
        if (intent.action == SessionWindowTarget.ACTION && root.follows) {
            val next = RootStore.target(intent, null) ?: return
            if (next != root.shown) store.send(AppFeature.Action.Home(HomeFeature.Action.SessionTapped(next.sessionID)))
            return
        }
        handle(intent)
    }

    private var localConnectJob: kotlinx.coroutines.Job? = null

    private fun handle(intent: Intent?) {
        if (intent?.action == "io.github.xc3qaq.opencodefold.action.CONNECT_LOCAL") {
            connectLocalServer(intent.getStringExtra("url"), intent.getStringExtra("password"))
            return
        }
        val action = route(intent) ?: return
        LaunchBloomController.completeColdLaunch()
        if (action is AppFeature.Action.NotificationOpened) {
            // The window showing that session, else the one in use on its server, else the one
            // doing the app-wide work.
            val window = SceneWindows.window(action.destination, receiving = root)
            if (window !== root) SceneWindows.bringToFront(window, this)
            window.store.send(action)
            return
        }
        store.send(action)
    }

    // 拉起本地服务并等到 /api/info 用当前密码鉴权通过后再让 Mobile 连接
    private fun connectLocalServer(hintUrl: String?, hintPassword: String?) {
        localConnectJob?.cancel()
        localConnectJob = lifecycleScope.launch {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    startForegroundService(Intent(this@MainActivity, io.github.xc3qaq.opencodefold.port.LocalServer::class.java))
                }
                val password = getSharedPreferences("runtime", MODE_PRIVATE)
                    .getString("server_password", null)?.takeIf { it.isNotBlank() }
                    ?: hintPassword.orEmpty()
                val auth = "Basic " + android.util.Base64.encodeToString(
                    "opencode:$password".toByteArray(), android.util.Base64.NO_WRAP)
                val deadline = System.currentTimeMillis() + 60_000
                while (localConnectJob?.isActive == true && System.currentTimeMillis() < deadline) {
                    val envUrl = runCatching { android.system.Os.getenv("OPENCODE_SERVER_URL") }.getOrNull()
                    val port = java.io.File(filesDir, "port").takeIf { it.exists() }
                        ?.readText()?.trim()?.toIntOrNull()
                    val candidates = listOfNotNull(envUrl, port?.let { "http://127.0.0.1:$it" }, hintUrl)
                        .map { it.trimEnd('/') }.distinct()
                    for (url in candidates) {
                        val ok = runCatching {
                            val http = java.net.URL("$url/api/info").openConnection() as java.net.HttpURLConnection
                            try {
                                http.connectTimeout = 1500
                                http.readTimeout = 1500
                                http.setRequestProperty("Authorization", auth)
                                http.responseCode == 200
                            } finally {
                                http.disconnect()
                            }
                        }.getOrDefault(false)
                        if (ok) return@withContext url to password
                    }
                    kotlinx.coroutines.delay(500)
                }
                null
            } ?: return@launch
            store.send(AppFeature.Action.LocalServerConnect(result.first, result.second))
        }
    }

    // 本地连接始终保留在已保存服务器列表里；已连其它远程服务器时只补回列表、不抢当前连接
    private fun ensureLocalServerSaved() {
        if (localConnectJob?.isActive == true) return
        val savedList = shared(ServerSharedKeys.savedServers)
        if (savedList.value.any { it.isLocalConnection }) return
        val envUrl = runCatching { android.system.Os.getenv("OPENCODE_SERVER_URL") }.getOrNull()
        val port = java.io.File(filesDir, "port").takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull()
        val localUrl = (envUrl ?: port?.let { "http://127.0.0.1:$it" })?.trimEnd('/')
        val password = getSharedPreferences("runtime", MODE_PRIVATE).getString("server_password", null)
        val state = store.state
        val onRemote = state.connection == AppFeature.State.Connection.Connected && state.home?.server?.isLocalConnection == false
        if (onRemote && localUrl != null && !password.isNullOrEmpty()) {
            val entry = OpenCodeServer(url = localUrl, username = "opencode", password = password)
            savedList.update { servers -> servers + entry }
        } else {
            connectLocalServer(localUrl, password)
        }
    }

    companion object {
        /** A notification tap, an `opencode://` system action link, or a pairing link. */
        fun route(intent: Intent?): AppFeature.Action? {
            intent ?: return null
            if (intent.action == "io.github.xc3qaq.opencodefold.action.CONNECT_LOCAL") {
                val url = intent.getStringExtra("url")?.takeIf { it.isNotBlank() } ?: return null
                val password = intent.getStringExtra("password").orEmpty()
                return AppFeature.Action.LocalServerConnect(url, password)
            }
            if (intent.action == NotificationDestination.ACTION_OPEN) {
                val server = intent.getStringExtra(NotificationDestination.EXTRA_SERVER) ?: return null
                val session = intent.getStringExtra(NotificationDestination.EXTRA_SESSION) ?: return null
                return AppFeature.Action.NotificationOpened(NotificationDestination(server, session))
            }
            if (intent.action != Intent.ACTION_VIEW) return null
            val url = intent.dataString ?: return null
            val host = intent.data?.host?.lowercase()
            if (host == "scrawl" || host == "tether") return null
            // Continue in OpenCode: the share waiting in Shares/ says where to go.
            if (ShareConversation.isContinueURL(url)) return AppFeature.Action.PendingSharesRequested
            SystemAction.fromUrl(url)?.let { return AppFeature.Action.SystemActionReceived(it) }
            if (!OpenCodePairingLink.shouldHandleOpenURL(url)) return null
            return AppFeature.Action.PairingURLOpened(url)
        }
    }
}

