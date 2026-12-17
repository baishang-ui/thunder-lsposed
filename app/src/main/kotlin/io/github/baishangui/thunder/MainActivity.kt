package io.github.baishangui.thunder

import android.os.Bundle
import androidx.activity.ComponentActivity
import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.*
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.nav.core.NavBackStack
import io.github.suqi8.coui.kmp.nav.core.NavDisplay
import io.github.suqi8.coui.kmp.nav.core.NavKey
import io.github.suqi8.coui.kmp.nav.core.navBackStackOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data object SettingsHome : NavKey

private enum class MainTab(val label: Int) {
    Home(R.string.workbench_tab_home),
    Adjust(R.string.workbench_tab_adjust),
    Settings(R.string.workbench_tab_settings);

    val icon get() = when (this) {
        Home -> COUIIcons.Home
        Adjust -> COUIIcons.Tune
        Settings -> COUIIcons.Settings
    }
}

private val SettingsBackStackSaver = Saver<NavBackStack, String>(
    save = { stack -> (stack.lastOrNull() as? SettingsDestination)?.let { "${it.page.name}|${it.parameterId.orEmpty()}" }.orEmpty() },
    restore = { route ->
        val page = SettingsPage.entries.firstOrNull { it.name == route.substringBefore('|') }
        val parameter = WorkbenchCatalog.parameter(route.substringAfter('|', ""))?.takeIf { it.section.page == page }
        if (page == null) navBackStackOf(SettingsHome)
        else navBackStackOf(SettingsHome, SettingsDestination(page, parameter?.id))
    },
)

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableIntStateOf(0)
    private var bannerTestPending = false
    override fun onResume() { super.onResume(); resumeTick++; RemoteSettings.refreshScope() }
    override fun onStop() {
        super.onStop()
        if (bannerTestPending) {
            bannerTestPending = false
            TestNotification.postAfterAppStops(applicationContext)
        }
    }
    private fun startBannerTest(): String {
        TestNotification.prepare(this)?.let { return it }
        if (bannerTestPending) return "正在返回桌面，请稍候查看测试横幅"
        bannerTestPending = true
        if (!moveTaskToBack(true)) {
            bannerTestPending = false
            return "未能返回桌面，请重试横幅测试"
        }
        return "已安排横幅测试：返回桌面约 1 秒后发送，点击通知可回到 thunder"
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        val prefs = SettingsProvider.preferences(this)
        val appearancePreferences = getSharedPreferences("coui_appearance", MODE_PRIVATE)
        val loaded = Bundle().apply { prefs.all.forEach { (k,v) -> when(v) { is Boolean -> putBoolean(k,v); is Int -> putInt(k,v) } } }
        setContent {
            val editor = remember {
                val saved = Settings.from(loaded)
                SettingsEditorState(saved, SettingsWriter.latest ?: saved)
            }
            val draft = editor.draft
            val appearance = remember { AppAppearance(appearancePreferences) }
            var selectedTab by rememberSaveable { mutableStateOf(MainTab.Home) }
            val backStack = rememberSaveable(saver = SettingsBackStackSaver) { navBackStackOf(SettingsHome) }
            fun openDestination(destination: SettingsDestination) {
                if (backStack.lastOrNull() == SettingsHome) backStack.add(destination)
            }
            fun closeDetail() {
                if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
            }
            var searching by rememberSaveable { mutableStateOf(false) }
            var query by rememberSaveable { mutableStateOf("") }
            val focus = LocalFocusManager.current
            fun stopSearch() {
                focus.clearFocus()
                searching = false
                query = ""
            }
            var restartFeedback by rememberSaveable { mutableStateOf(false) }
            var reset by rememberSaveable { mutableStateOf(false) }
            var imported by rememberSaveable(stateSaver=Settings.saver) { mutableStateOf(Settings()) }
            var importConfirm by rememberSaveable { mutableStateOf(false) }
            var exportText by rememberSaveable { mutableStateOf("") }
            var message by rememberSaveable { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var refresh by remember { mutableIntStateOf(0) }
            val restartState by ScopeRestart.restartState.collectAsState()
            val rootState by RootAccess.state.collectAsState()
            LaunchedEffect(restartState) {
                if (restartState.message.isNotEmpty()) { message=restartState.message; refresh++ }
            }
            val scope=rememberCoroutineScope()
            val dark=when(draft.theme) { 1->false; 2->true; else->isSystemInDarkTheme() }
            SideEffect { WindowCompat.getInsetsController(window,window.decorView).apply {
                isAppearanceLightStatusBars=!dark; isAppearanceLightNavigationBars=!dark
            } }
            val history = remember { ControlHistory() }
            val writeResult by SettingsWriter.result.collectAsState()
            SideEffect {
                editor.pendingWrite()?.let { SettingsWriter.submit(this@MainActivity, it) }
            }
            LaunchedEffect(writeResult) {
                writeResult.settings?.let { editor.acceptSaved(it, SettingsWriter.latest) }
                if (writeResult.error != null) message = "自动保存失败：${writeResult.error}"
            }
            val snackbar = remember { SnackbarHostState() }
            LaunchedEffect(message) { if (message.isNotEmpty()) { snackbar.showSnackbar(message); message = "" } }
            val notificationPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                message=if(granted) startBannerTest() else "未允许通知权限，暂时无法发送测试通知。可再次点击测试或在系统设置中开启通知。"
            }
            fun testNotification() {
                if(TestNotification.permissionGranted(this@MainActivity)) message=startBannerTest()
                else notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            val importLauncher=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if(uri!=null) { busy=true;scope.launch {
                    val result=withContext(Dispatchers.IO) { runCatching {
                        val bytes=contentResolver.openInputStream(uri)?.use { it.readNBytes(65537) } ?: error("无法读取文件")
                        require(bytes.size<=65536) { "配置不能超过 64 KB" };Settings.parse(bytes.toString(Charsets.UTF_8))
                    } }
                    busy=false;result.onSuccess { imported=it;importConfirm=true }.onFailure { message="导入失败：${it.message ?: "配置格式错误"}" }
                } }
            }
            val exportLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
                if(uri!=null) { val snapshot=exportText;busy=true;scope.launch {
                    val result=withContext(Dispatchers.IO) { runCatching {
                        contentResolver.openOutputStream(uri,"wt")?.use { it.write(snapshot.toByteArray(Charsets.UTF_8)) } ?: error("无法写入文件")
                    } }
                    busy=false;message=if(result.isSuccess) "配置已导出" else "导出失败：${result.exceptionOrNull()?.message}"
                } }
            }
            AppTheme(draft, dark, appearance) {
                val adjustScroll = rememberScrollState()
                val settingsScroll = rememberScrollState()
                val screen: @Composable (SettingsDestination?) -> Unit = { destination ->
                    val currentDetail = destination?.page
                    val root = currentDetail == null
                    val intro = root && selectedTab == MainTab.Home
                    val adjust = root && selectedTab == MainTab.Adjust
                    val active = backStack.lastOrNull() == (destination ?: SettingsHome)
                    val searchState = rememberTopAppBarSearchState(active = adjust && searching)
                    val pageScroll = when {
                        adjust -> adjustScroll
                        root -> settingsScroll
                        else -> rememberScrollState()
                    }
                    BackHandler(enabled = active && root && !intro && !searching) { selectedTab = MainTab.Home }
                    fun restart() {
                        if (!restartState.running) ScopeRestart.restart(this@MainActivity, draft)
                        restartFeedback = true
                    }
                    CompositionLocalProvider(LocalControlScope provides (currentDetail?.name ?: selectedTab.name)) {
                        SettingsScaffold(title = if (intro) null else currentDetail?.title ?: stringResource(selectedTab.label),
                            snackbar = snackbar, back = if (root) null else ::closeDetail,
                            searchState = searchState.takeIf { adjust },
                            toolbarContent = {
                                if (adjust) TopAppBarSearchBar(query, { query = it }, searching, { expanded ->
                                    if (expanded) searching = true else stopSearch()
                                }, cancelText = stringResource(R.string.coui_cancel), label = stringResource(R.string.coui_search_settings),
                                    onSearch = { focus.clearFocus() })
                            }, bottomBar = {
                                if (root && !searching) FloatingNavigationBar {
                                    MainTab.entries.forEach { tab ->
                                        key(tab) {
                                            FloatingNavigationBarItem(selected = selectedTab == tab,
                                                onClick = { selectedTab = tab }, icon = tab.icon, label = stringResource(tab.label))
                                        }
                                    }
                                }
                            }, backgroundContent = { if (intro) ModuleHomeBackground() }) { padding ->
                            if (intro) ModuleHome(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding))
                            else if (!adjust || searchState.isContentVisible) Box(
                                Modifier.fillMaxSize().then(if (adjust) Modifier.topAppBarSearchContent(searchState) else Modifier),
                                contentAlignment = Alignment.TopCenter) {
                                val insets = Modifier.padding(padding).consumeWindowInsets(padding)
                                Column(Modifier.widthIn(max = 640.dp).fillMaxSize()
                                    .then(if (root) Modifier else insets).verticalScroll(pageScroll)
                                    .then(if (root) insets else Modifier).padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    when (currentDetail) {
                                        null -> if (adjust) FunctionWorkbench(draft, { editor.draft = it }, ::openDestination)
                                            else AppSettingsMenu(!busy && !restartState.running,
                                                { openDestination(SettingsDestination(it)) }, ::restart)
                                        SettingsPage.Appearance -> AppearanceSettings(draft, appearance) { editor.draft = it }
                                        SettingsPage.Configuration -> {
                                            SettingsMenuGroup("备份与迁移") {
                                                item { BasicComponent(title = "导出配置", summary = "保存一份 JSON 备份",
                                                    startAction = { SettingsIcon(COUIIcons.Share) }, enabled = !busy, onClick = {
                                                        exportText = draft.json()
                                                        exportLauncher.launch("thunder-${SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())}.json")
                                                    }) }
                                                item { BasicComponent(title = "从 JSON 导入", summary = "先预览，再替换当前参数",
                                                    startAction = { SettingsIcon(COUIIcons.Import) }, enabled = !busy, onClick = {
                                                        importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                                                    }) }
                                            }
                                            SettingsMenuGroup("恢复默认") {
                                                item { BasicComponent(title = "恢复全部默认设置", summary = "恢复界面外观和全部效果参数",
                                                    startAction = { SettingsIcon(COUIIcons.Reset) }, enabled = !busy, onClick = { reset = true }) }
                                            }
                                        }
                                        SettingsPage.Runtime -> {
                                            val activation = RemoteSettings.activation
                                            val status = remember(resumeTick, refresh, activation, RemoteSettings.status,
                                                RemoteSettings.scopeStatus, rootState) { runtimeStatus() }
                                            SettingsMenuGroup(stringResource(R.string.workbench_permissions)) {
                                                item { ModuleStatusRow("LSPosed", activation.label,
                                                    if (activation != RemoteSettings.Activation.Connected) activation.hint else "",
                                                    activation == RemoteSettings.Activation.Connected) }
                                                item {
                                                    val ready = RemoteSettings.scopeStatus.startsWith("作用域已完整")
                                                    ModuleStatusRow("作用域", if (ready) "已完整启用" else "待检查",
                                                        if (ready) "" else RemoteSettings.scopeStatus, ready)
                                                }
                                                item {
                                                    val checking = rootState == RootAccessState.Checking
                                                    ModuleStatusRow("Root", rootState.label,
                                                        if (rootState !in setOf(RootAccessState.Unchecked, RootAccessState.Granted)) rootState.hint else "",
                                                        rootState == RootAccessState.Granted, checking,
                                                        verify = if (checking || restartState.running) null else ({ RootAccess.verify() }))
                                                }
                                            }
                                            SettingsMenuGroup(null) {
                                                item { BasicComponent(title = status.first, summary = status.second) }
                                                item { BasicComponent(title = "刷新状态", enabled = !busy,
                                                    startAction = { SettingsIcon(COUIIcons.Refresh) },
                                                    onClick = { RemoteSettings.refreshScope(); refresh++ }) }
                                                item { BasicComponent(title = "复制运行报告", startAction = { SettingsIcon(COUIIcons.Copy) },
                                                    onClick = {
                                                        val text = "thunder ${BuildConfig.VERSION_NAME} · ${android.os.Build.DISPLAY}\n${runtimeStatus().second}"
                                                        getSystemService(android.content.ClipboardManager::class.java)
                                                            .setPrimaryClip(android.content.ClipData.newPlainText("thunder 运行报告", text))
                                                        message = "运行报告已复制"
                                                    }) }
                                            }
                                        }
                                        SettingsPage.About -> SettingsGroup {
                                            UiText("thunder", 24, bold = true)
                                            Summary("版本", BuildConfig.VERSION_NAME)
                                            Summary("适配系统", "ColorOS 17")
                                            UiText("COUI 2.0.0 · LSPosed API 102", 13, muted = true)
                                        }
                                        else -> WorkbenchEditor(currentDetail, destination.parameterId, draft,
                                            { editor.draft = it }, ::testNotification, ::restart)
                                    }
                                }
                            }
                            if (adjust && searchState.isResultsVisible) {
                                Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
                                    .topAppBarSearchResults(searchState),
                                    contentAlignment = Alignment.TopCenter) {
                                    WorkbenchSearchResults(query, draft) { target -> focus.clearFocus(); openDestination(target) }
                                }
                            }
                            if(active && restartFeedback) SettingsDialog(
                                if(restartState.running) "正在重启系统界面" else "重启结果",
                                {restartFeedback=false},
                                positive = DialogButtonBarAction(if (restartState.running) "收起" else "完成", recommended = true) { restartFeedback = false }
                            ) {
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                                    if(restartState.running) InfiniteProgressIndicator(Modifier.size(24.dp))
                                    UiText(restartState.message,14,modifier=Modifier.weight(1f))
                                }
                            }
                            if(active && reset) SettingsDialog("恢复默认设置", { reset = false },
                                negative = DialogButtonBarAction("取消") { reset = false },
                                neutral = DialogButtonBarAction("恢复") { editor.draft = Settings(); reset = false }) {
                                UiText("将界面外观和效果参数恢复为默认值，并自动保存。",14,muted=true)
                            }
                            if(active && importConfirm) SettingsDialog("导入此配置？", { importConfirm = false },
                                negative = DialogButtonBarAction("取消") { importConfirm = false },
                                positive = DialogButtonBarAction("导入", recommended = true) {
                                    editor.draft = imported; importConfirm = false; message = "已导入，正在自动保存"
                                }) {
                                UiText("导入后会替换当前配置并自动保存。",14,muted=true)
                                Summary("下拉模糊",if(imported.panel.blur) "${imported.panel.radius} px" else "系统默认")
                                Summary("压暗 / 混色",if(imported.panel.tint) "${alphaPercent(imported.panel.color)}%" else "系统默认")
                                Summary("横幅背景混色",if(imported.banner.tint) "${alphaPercent(imported.banner.color)}%" else "系统默认")
                                Summary("磁贴背景混色",if(imported.cardArea.tint) "${alphaPercent(imported.cardArea.color)}%" else "系统默认")
                                Summary("通知条背景混色",if(imported.notificationArea.tint) "${alphaPercent(imported.notificationArea.color)}%" else "系统默认")
                            }
                        }
                    }
                }
                CompositionLocalProvider(LocalControlHistory provides history) {
                    NavDisplay(backStack = backStack, modifier = Modifier.fillMaxSize(), onBack = ::closeDetail) {
                        entry<SettingsHome>(contentKey = { "home" }) { screen(null) }
                        entry<SettingsDestination>(contentKey = { "${it.page.name}|${it.parameterId.orEmpty()}" }) { screen(it) }
                    }
                }
            }
        }
    }
    private fun runtimeStatus(): Pair<String,String> {
        val cloud=createDeviceProtectedStorageContext().getSharedPreferences("runtime_cloud",0)
        val cloudTime=cloud.getLong("time",0)
        val cloudReport=if(cloudTime>0L && cloud.getLong("elapsed",-1)<=android.os.SystemClock.elapsedRealtime())
            "\n插件独立进程 PID ${cloud.getInt("pid",-1)} · Hook ${cloud.getInt("hook_version",0)} · 配置 ${cloud.getLong("revision",-1)}\n插件报告 ${SimpleDateFormat("MM-dd HH:mm:ss",Locale.CHINA).format(Date(cloudTime))}\n插件命中：${cloud.getString("hits", "")}\n插件参数：${cloud.getString("effective", "")}\n插件异常：${cloud.getString("error", "")}" else ""
        val frameworkReport="LSPosed 激活：${RemoteSettings.activation.label}\n${RemoteSettings.status}\n${RemoteSettings.scopeStatus}\nRoot 权限：${RootAccess.state.value.label}"
        val r=createDeviceProtectedStorageContext().getSharedPreferences("runtime",0)
        val time=r.getLong("time",0)
        val hookVersion=r.getInt("hook_version",0)
        val reportElapsed=r.getLong("elapsed",-1)
        if(reportElapsed>android.os.SystemClock.elapsedRealtime()) return "等待本次开机报告" to "$frameworkReport\n系统界面记录来自上次开机，请同步配置并刷新。"
        if(time==0L) return "等待系统界面报告" to "$frameworkReport$cloudReport\n首次启用或升级模块后请正常重启手机，然后下拉通知或触发横幅，再刷新查看。"
        val error=r.getString("error","").orEmpty()
        val pending=r.getLong("revision",-1)!=SettingsProvider.preferences(this).getLong("revision",0)
        val title=when { hookVersion!=BuildConfig.VERSION_CODE->"等待本版 Hook 启动"; error.isNotEmpty()->"部分接口需要检查";pending->"等待系统界面读取配置";else->"已收到系统界面报告" }
        val hits=r.getString("hits","").orEmpty().ifEmpty { "尚未触发" }
        return title to "$frameworkReport\nSystemUI PID ${r.getInt("pid",-1)} · Hook $hookVersion · 配置 ${r.getLong("revision",-1)}\n最近报告 ${SimpleDateFormat("MM-dd HH:mm:ss",Locale.CHINA).format(Date(time))}\n命中：$hits\n实际参数：${r.getString("effective", "尚未触发绘制")}"+(if(error.isNotEmpty()) "\n异常：$error" else "")+cloudReport
    }

}

private fun alphaPercent(c: Int)=TintColor.percent(c)
@Composable private fun ModuleStatusRow(title: String, status: String, hint: String, ready: Boolean,
    checking: Boolean = false, verify: (() -> Unit)? = null) {
    BasicComponent(
        title = title,
        summary = hint.takeIf(String::isNotBlank),
        startAction = {
            SettingsIcon(when (title) {
                "LSPosed" -> COUIIcons.Link
                "作用域" -> COUIIcons.GridView
                else -> COUIIcons.Lock
            }, active = ready)
        },
        endActions = {
            if (checking) InfiniteProgressIndicator(Modifier.size(20.dp))
            else if (verify != null) TextButton("验证", onClick = verify)
            else UiText(status, 13, muted = !ready)
        },
        bottomAction = if (verify != null) ({ UiText(status, 13, muted = !ready) }) else null,
    )
}
@Composable private fun Summary(title: String,value: String) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        UiText(title,13,muted=true,modifier=Modifier.padding(end=12.dp))
        UiText(value,13,bold=true)
    }
}
