package dev.folia.player

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import dagger.hilt.android.AndroidEntryPoint
import dev.folia.domain.device.AndroidLayout
import dev.folia.domain.device.Orientation
import dev.folia.domain.model.AppCommand
import dev.folia.domain.model.LibrarySuiteId
import dev.folia.domain.model.PlaybackEntryView
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.ThemeMode
import dev.folia.domain.model.Track
import dev.folia.domain.model.isBravaisActive
import dev.folia.player.service.PlaybackService
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardType
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.insets.ProvidePhoneInsets
import dev.folia.player.ui.insets.ProvideUiScale
import dev.folia.player.ui.player.PlayerScreen
import dev.folia.player.ui.feature.morph.LocalMorphFlight
import dev.folia.player.ui.feature.morph.MorphFlightController
import dev.folia.player.ui.feature.morph.MorphFlightOverlay
import dev.folia.player.ui.screen.home.BravaisCollectionScreen
import dev.folia.player.ui.screen.home.CollectionScreen
import dev.folia.player.ui.screen.command.CommandEntry
import dev.folia.player.ui.screen.command.CommandPalette
import dev.folia.player.ui.screen.home.HomeScreen
import dev.folia.player.ui.screen.lattice.LatticeScreen
import dev.folia.player.ui.search.SearchScreen
import dev.folia.player.ui.settings.SettingsScreen
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.settings.ThemeViewModel
import dev.folia.player.ui.state.device.DeviceProfileViewModel
import dev.folia.player.ui.state.suite.LibrarySuiteViewModel
import dev.folia.player.ui.theme.FoliaThemeRoot
import dev.folia.player.ui.theme.LocalPerformanceMode
import dev.folia.player.ui.theme.LocalReducedMorph
import dev.folia.player.ui.theme.LocalReducedTransitionOverlay
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.tone.ToneScreen

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: PlayerViewModel by viewModels()
    private val themeViewModel: ThemeViewModel by viewModels()
    private val deviceViewModel: DeviceProfileViewModel by viewModels()
    private val settingsViewModel: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 契约 22 号 §5.1：边到边，控制系统栏透明；真正的避让交给 PhoneInsets。
        enableEdgeToEdge()
        setContent {
            val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
            val tracks by viewModel.tracks.collectAsStateWithLifecycle()
            val themeMode by themeViewModel.mode.collectAsStateWithLifecycle()
            // 按歌曲自动切换主题（封面取色）：只覆盖 accent，不写回偏好。
            val dynamicAccent by themeViewModel.dynamicAccent.collectAsStateWithLifecycle()
            val deviceProfile by deviceViewModel.profile.collectAsStateWithLifecycle()
            val settings by settingsViewModel.values.collectAsStateWithLifecycle()

            val configuration = LocalConfiguration.current
            val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val shortSideDp = minOf(configuration.screenWidthDp, configuration.screenHeightDp).toFloat()
            val resolvedType = deviceProfile.resolvedType(shortSideDp)
            val roomy = AndroidLayout.isRoomy(resolvedType, landscape)
            val uiScalePercent = AndroidLayout.effectiveUiScale(deviceProfile, shortSideDp, landscape)

            // 方向锁定（契约 §2.4）：默认 portrait；用户可强制横屏。
            LaunchedEffect(deviceProfile.orientation) {
                requestedOrientation = when (deviceProfile.orientation) {
                    Orientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    Orientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                }
            }

            // roomy（平板 / 手机横屏）时系统栏常驻收起（契约 §2.5）。
            LaunchedEffect(roomy) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                if (roomy) {
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            // `local_library_auto_scan`：启动后自动扫一次媒体库（没有权限时 refresh 会安静返回）。
            LaunchedEffect(settings["local_library_auto_scan"]) {
                if (settings["local_library_auto_scan"] == "true") viewModel.refreshLibrary()
            }

            // 「保持屏幕常亮」设置（契约 23 号 general）：真实作用到窗口。
            val keepAwake = settings["keep_screen_awake"] == "true"
            LaunchedEffect(keepAwake) {
                if (keepAwake) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            // 前台服务只为"后台继续响"而存在：第一次真正播放时才拉起来。
            LaunchedEffect(snapshot.status) {
                if (snapshot.status == PlaybackStatus.PLAYING) PlaybackService.start(this@MainActivity)
            }

            // 契约 18 号 §4.4：降级动效开关 → 波次同拍、翻牌淡化、整层不倾斜。
            // 静态模式是总闸：一次停掉所有动画与重装饰。
            val staticMode = settings["enable_static_mode"] == "true"
            val reducedMotion = settings["reduce_motion_ui_micro_motion"] == "true" ||
                settings["reduce_motion_follow_system"] == "true" ||
                staticMode
            // 契约 18 号 §5.1：精简装饰档 → 去噪点 / 暗角 / 大投影。
            val performanceMode = settings["transition_performance"] == "true" || staticMode
            // 「降低拼贴动态」只作用于 bravais 墙；「降低集合变形」只作用于 grid 级联 / morph；
            // 「降低转场覆盖」只作用于缝翻转与进出层。
            val latticeReduced = settings["reduce_motion_lattice"] == "true" || staticMode
            val reduceMorph = settings["reduce_motion_collection_morph"] == "true" || staticMode
            val reduceOverlay = settings["reduce_motion_transition_overlay"] == "true" || staticMode
            val homeDynamicBackground = settings["disable_home_dynamic_background"] != "true"
            val openPlayerOnLaunch = settings["open_player_on_launch"] == "true" ||
                settings["auto_jump_to_visualizer_on_launch"] == "true"

            ProvidePhoneInsets(bypass = roomy) {
                ProvideUiScale(scalePercent = uiScalePercent) {
                    CompositionLocalProvider(
                        LocalReducedMotion provides reducedMotion,
                        LocalPerformanceMode provides performanceMode,
                        LocalReducedMorph provides reduceMorph,
                        LocalReducedTransitionOverlay provides reduceOverlay,
                    ) {
                        FoliaThemeRoot(mode = themeMode, accentHex = dynamicAccent) {
                            AppNav(
                                viewModel = viewModel,
                                themeViewModel = themeViewModel,
                                tracks = tracks,
                                homeReducedMotion = reducedMotion || latticeReduced,
                                homeDynamicBackground = homeDynamicBackground,
                                reduceTransitionOverlay = reduceOverlay,
                                openPlayerOnLaunch = openPlayerOnLaunch,
                                // 「按下播放后进入哪个视图」：只有用户显式设置过才生效（键不存在 = 保持原行为）。
                                playbackEntryView = settings["playback_entry_view"]
                                    ?.let(PlaybackEntryView::fromId),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 顶层目的地：页面之间只通过回调通信，互不持有对方；返回键按栈逐层退出。 */
private enum class Screen { Home, Search, Collection, Player, Tone, Settings, Lattice }

/** 集合页参数（首页卡）跨进程重建保存：曲库内容驱动，不含可失效句柄；null 表示未打开集合页。 */
private val CollectionSaver = Saver<HomeCard?, Map<String, Any>>(
    save = { card ->
        card?.let {
            mapOf(
                "id" to it.id,
                "name" to it.name,
                "type" to it.type.name,
                "description" to it.description,
                "coverAlbumId" to it.coverAlbumId,
                "isVirtual" to it.isVirtual,
                "trackIds" to ArrayList(it.trackIds),
            )
        }
    },
    restore = { saved ->
        @Suppress("UNCHECKED_CAST")
        HomeCard(
            id = saved["id"] as String,
            name = saved["name"] as String,
            type = HomeCardType.valueOf(saved["type"] as String),
            trackIds = saved["trackIds"] as List<String>,
            trackCount = (saved["trackIds"] as List<String>).size,
            description = saved["description"] as String,
            coverAlbumId = saved["coverAlbumId"] as Long,
            isVirtual = saved["isVirtual"] as Boolean,
        )
    },
)

@Composable
private fun AppNav(
    viewModel: PlayerViewModel,
    themeViewModel: ThemeViewModel,
    tracks: List<Track>,
    homeReducedMotion: Boolean,
    homeDynamicBackground: Boolean,
    reduceTransitionOverlay: Boolean,
    openPlayerOnLaunch: Boolean,
    /** 用户显式设置的「播放后去处」；null = 从未设置，保持"点了就播、不跳页"。 */
    playbackEntryView: PlaybackEntryView?,
    suiteViewModel: LibrarySuiteViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    var backStack by rememberSaveable { mutableStateOf(intArrayOf(Screen.Home.ordinal)) }
    // 当前打开的集合（首页卡）：栈顶是 Collection 时必有值。
    var collection by rememberSaveable(stateSaver = CollectionSaver) { mutableStateOf<HomeCard?>(null) }
    // 首页搜索框提交的词：搜索页以它起步（PC runSearch → SearchWorkspace）。
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val current = Screen.entries[backStack.last()]
    // 命令面板（契约 01 号 command-palette）。
    var paletteOpen by remember { mutableStateOf(false) }
    // 扫码登录窗口。与设置同理，是覆盖层而不是导航目的：底下的首页继续画着，
    // 关掉窗口就还在原处（sonnet 的 LoginHost 挂在 AppSurface 最外层）。
    var loginOpen by remember { mutableStateOf(false) }
    // 与 HomeScreen / LoginWindow 里的是同一个 Activity 级实例（hiltViewModel 同 owner 同类型同实例）。
    val authViewModel: dev.folia.player.ui.auth.OnlineAuthViewModel = hiltViewModel()
    // 「启动时进入播放页 / 打开播放器」：设置异步载入后只导航一次，不跟用户返回抢。
    var launchHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openPlayerOnLaunch) {
        if (openPlayerOnLaunch && !launchHandled && current != Screen.Player) {
            launchHandled = true
            backStack = backStack + Screen.Player.ordinal
        }
    }
    // 生效 suite：导航只读它决定「这一屏由谁画」，永不写它（契约 13 号 B11）。
    val activeSuite by suiteViewModel.active.collectAsStateWithLifecycle()
    // 正在播放曲目：集合页里对应卡勾「正在播放」描边。只订阅曲目 id 的变化。
    val currentTrackFlow = remember(viewModel) {
        viewModel.snapshot.map { it.currentTrack?.id }.distinctUntilChanged()
    }
    val currentTrackId by currentTrackFlow.collectAsStateWithLifecycle(initialValue = null)
    // 在线播放的准备状态：搜索页显示「正在准备…」与失败原因（契约 01 §9）。
    val preparingOnline by viewModel.onlinePreparing.collectAsStateWithLifecycle()
    val onlineError by viewModel.onlineError.collectAsStateWithLifecycle()

    fun navigate(screen: Screen) {
        backStack = backStack + screen.ordinal
    }

    /** 契约 20 号 §4.3 `playback_entry_view`：起播后去哪儿（未设置则不动）。 */
    fun navigateAfterPlay() {
        val target = when (playbackEntryView) {
            PlaybackEntryView.PLAYER -> Screen.Player
            PlaybackEntryView.LATTICE -> Screen.Lattice
            PlaybackEntryView.STAY, null -> return
        }
        if (current != target) navigate(target)
    }

    fun back() {
        if (backStack.size > 1) backStack = backStack.copyOf(backStack.size - 1)
    }

    BackHandler(enabled = backStack.size > 1) { back() }

    // 命令目录：只登记真的有 handler 的项（不做"敬请期待"）。
    val commands = remember(viewModel, themeViewModel, suiteViewModel, settingsViewModel) {
        fun toggle(key: String) {
            val on = settingsViewModel.values.value[key] == "true"
            settingsViewModel.set(key, (!on).toString())
        }
        listOf(
            CommandEntry(
                AppCommand("play-toggle", "播放 / 暂停", "播放", "切换当前曲目的播放状态", listOf("pause", "play", "toggle")),
                viewModel::togglePlayback,
            ),
            CommandEntry(AppCommand("next", "下一首", "播放", "跳到队列里的下一首", listOf("skip", "next")), viewModel::next),
            CommandEntry(AppCommand("prev", "上一首", "播放", "回到队列里的上一首", listOf("previous", "back")), viewModel::previous),
            CommandEntry(AppCommand("shuffle", "打乱队列", "播放", "当前曲目保持原位，其余随机重排", listOf("shuffle", "random")), viewModel::shuffle),
            CommandEntry(
                AppCommand("repeat-cycle", "切换循环模式", "播放", "关 → 列表循环 → 单曲循环", listOf("repeat", "loop")),
                viewModel::cycleRepeatMode,
            ),
            CommandEntry(
                AppCommand("queue-clear", "清空队列", "播放", "停止播放并卸载当前曲目", listOf("clear", "queue")),
                viewModel::clearQueue,
            ),
            CommandEntry(AppCommand("go-home", "回首页", "导航", "回到资料库首页", listOf("home", "library")), { backStack = intArrayOf(Screen.Home.ordinal) }),
            CommandEntry(AppCommand("open-player", "打开播放页", "导航", "全屏播放页与右侧面板", listOf("player", "now playing")), { navigate(Screen.Player) }),
            CommandEntry(AppCommand("open-lattice", "打开队列拼贴", "导航", "把当前队列铺成一面海报墙", listOf("lattice", "wall", "拼贴")), { navigate(Screen.Lattice) }),
            CommandEntry(
                AppCommand("open-search", "搜索曲库", "导航", "按歌名 / 歌手 / 专辑搜索", listOf("search", "find")),
                { searchQuery = ""; navigate(Screen.Search) },
            ),
            CommandEntry(AppCommand("open-settings", "打开设置", "导航", "外观、播放页、主页与动画", listOf("settings", "preferences")), { navigate(Screen.Settings) }),
            CommandEntry(AppCommand("open-tone", "打开调音", "导航", "调音策略与预设", listOf("tone", "eq", "sound")), { navigate(Screen.Tone) }),
            CommandEntry(AppCommand("theme-system", "主题跟随系统", "外观", "深浅色跟随系统设置", listOf("theme", "system", "auto")), { themeViewModel.setMode(ThemeMode.SYSTEM) }),
            CommandEntry(AppCommand("theme-dark", "切换为深色", "外观", "强制使用午夜墨染", listOf("theme", "dark", "midnight")), { themeViewModel.setMode(ThemeMode.DARK) }),
            CommandEntry(AppCommand("theme-light", "切换为浅色", "外观", "强制使用日光素白", listOf("theme", "light", "daylight")), { themeViewModel.setMode(ThemeMode.LIGHT) }),
            CommandEntry(AppCommand("suite-grid", "资料库切换为网格", "外观", "六边形网格墙首页", listOf("suite", "grid", "网格")), { suiteViewModel.select(LibrarySuiteId.GRID) }),
            CommandEntry(AppCommand("suite-bravais", "资料库切换为 Bravais", "外观", "砖石墙面首页", listOf("suite", "bravais", "墙面")), { suiteViewModel.select(LibrarySuiteId.BRAVAIS) }),
            CommandEntry(
                AppCommand("static-mode", "切换静态模式", "动画", "停掉所有动画与重装饰（省电）", listOf("static", "reduce", "motion")),
                { toggle("enable_static_mode") },
            ),
            CommandEntry(
                AppCommand("reduce-motion", "切换降低动态", "动画", "减少控件微动效", listOf("reduce", "motion", "animation")),
                { toggle("reduce_motion_ui_micro_motion") },
            ),
            CommandEntry(
                AppCommand("performance-mode", "切换性能模式", "动画", "去掉噪点、暗角与大投影", listOf("performance", "gpu", "speed")),
                { toggle("transition_performance") },
            ),
            CommandEntry(
                AppCommand("rescan", "重新扫描曲库", "资料库", "重新读取设备上的音频文件", listOf("scan", "refresh", "rescan")),
                viewModel::refreshLibrary,
            ),
        )
    }

    // 设置是覆盖层而非整屏：sonnet 的 SettingsModal 是 `fixed inset-0 z-[100]`，
    // 挂在 AppSurface 之上（SettingsModal.tsx:1145-1147），底下的主界面保持可见。
    // 所以这里底下继续画「进入设置之前那一屏」，设置只叠在最上层。
    val settingsOpen = current == Screen.Settings
    val base = if (settingsOpen) {
        backStack.dropLast(1).lastOrNull { Screen.entries[it] != Screen.Settings }
            ?.let { Screen.entries[it] } ?: Screen.Home
    } else {
        current
    }

    // 移形换影（D9）：覆盖层挂在导航根上，跨页面存活。
    val morph = remember { MorphFlightController() }
    CompositionLocalProvider(LocalMorphFlight provides morph) {
        Box(Modifier.fillMaxSize()) {
    when (base) {
        Screen.Home -> HomeScreen(
            onOpenSettings = { navigate(Screen.Settings) },
            onOpenCommands = { paletteOpen = true },
            onOpenSearch = { query ->
                searchQuery = query
                navigate(Screen.Search)
            },
            onOpenPlayer = { navigate(Screen.Player) },
            onOpenCollection = { card ->
                collection = card
                navigate(Screen.Collection)
            },
            onOpenLogin = {
                authViewModel.open()
                loginOpen = true
            },
            reducedMotion = homeReducedMotion,
            dynamicBackground = homeDynamicBackground,
        )

        Screen.Collection -> {
            val card = collection
            if (card == null) {
                back()
            } else if (isBravaisActive(activeSuite)) {
                // 点歌单 = 在 bravais 这一套主题里翻到 collection 层（仍铺墙，−4°），不切 suite。
                BravaisCollectionScreen(
                    card = card,
                    tracks = tracks,
                    loadCover = viewModel::loadCover,
                    onBack = ::back,
                    onPlay = { list, startIndex ->
                        viewModel.playQueue(list, startIndex)
                        navigateAfterPlay()
                    },
                    onOpenPlayer = { navigate(Screen.Player) },
                    currentTrackId = currentTrackId,
                    reducedMotion = homeReducedMotion,
                    dynamicBackground = homeDynamicBackground,
                    reduceTransitionOverlay = reduceTransitionOverlay,
                )
            } else {
                CollectionScreen(
                    card = card,
                    tracks = tracks,
                    loadCover = viewModel::loadCover,
                    onBack = ::back,
                    onPlay = { list, startIndex ->
                        viewModel.playQueue(list, startIndex)
                        navigateAfterPlay()
                    },
                    currentTrackId = currentTrackId,
                )
            }
        }

        Screen.Search -> SearchScreen(
            tracks = tracks,
            initialQuery = searchQuery,
            onBack = ::back,
            onPick = { track ->
                // 搜索结果真实播放：以当前曲库为队列、命中曲为起点
                val index = tracks.indexOf(track)
                if (index >= 0) viewModel.playAt(index)
                navigateAfterPlay()
            },
            onPlayOnline = { song ->
                viewModel.playOnline(song) { navigateAfterPlay() }
            },
            preparingTitle = preparingOnline?.name,
            onlineError = onlineError,
        )

        Screen.Player -> PlayerScreen(
            onOpenCommands = { paletteOpen = true },
            onOpenTone = { navigate(Screen.Tone) },
            onOpenSettings = { navigate(Screen.Settings) },
            onBack = ::back,
            // 「歌曲墙」槽位：打开队列拼贴（契约 18 号 §4.6）。
            onOpenWall = { navigate(Screen.Lattice) },
        )

        Screen.Lattice -> LatticeScreen(
            onBack = ::back,
            onOpenPlayer = { navigate(Screen.Player) },
        )

        Screen.Tone -> ToneScreen(onBack = ::back)

        // 设置由下方覆盖层单独画（见 settingsOpen），这里不占位。
        Screen.Settings -> Unit
    }
            if (settingsOpen) {
                SettingsScreen(viewModel = themeViewModel, onBack = ::back)
            }
            if (loginOpen) {
                dev.folia.player.ui.auth.LoginWindow(onClose = { loginOpen = false })
            }
            if (paletteOpen) {
                CommandPalette(entries = commands, onDismiss = { paletteOpen = false })
            }
            MorphFlightOverlay(
                controller = morph,
                loadCover = { albumId, size -> viewModel.loadCover(albumId, size) },
            )
        }
    }
}
