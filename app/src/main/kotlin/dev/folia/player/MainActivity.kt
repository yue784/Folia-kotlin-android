package dev.folia.player

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.drawable.ColorDrawable
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import dagger.hilt.android.AndroidEntryPoint
import dev.folia.domain.device.AndroidLayout
import dev.folia.domain.device.Orientation
import dev.folia.domain.account.AccountStatus
import dev.folia.domain.model.AppCommand
import dev.folia.domain.model.LibrarySuiteId
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.PlaybackEntryView
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.ThemeMode
import dev.folia.domain.model.Track
import dev.folia.domain.model.isBravaisActive
import dev.folia.domain.sorting.describeLocalSort
import dev.folia.domain.navigation.CollectionNavigationSnapshot
import dev.folia.domain.navigation.CollectionOrigin
import dev.folia.player.integration.LaunchTrace
import dev.folia.player.integration.RunLog
import dev.folia.player.platform.RomCompat
import dev.folia.player.service.PlaybackService
import dev.folia.player.state.collection.CollectionNavController
import dev.folia.player.state.collection.CollectionNavSaver
import dev.folia.player.state.collection.LocalCollections
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.insets.ProvidePhoneInsets
import dev.folia.player.ui.insets.ProvideUiScale
import dev.folia.domain.model.HudProjection
import dev.folia.player.ui.player.HudProjectionViewModel
import dev.folia.player.ui.player.PlayerScreen
import dev.folia.player.ui.feature.chrome.AppChrome
import dev.folia.player.ui.feature.chrome.LocalAppChrome
import dev.folia.player.ui.theme.LocalWallLights
import dev.folia.player.ui.feature.morph.LocalMorphFlight
import dev.folia.player.ui.feature.morph.MorphFlight
import dev.folia.player.ui.feature.morph.MorphFlightController
import dev.folia.player.ui.feature.morph.MorphFlightOverlay
import dev.folia.player.ui.feature.bravais.BravaisCoverFlightOverlay
import dev.folia.player.ui.feature.bravais.BravaisCoverFlightState
import dev.folia.player.ui.feature.bravais.BravaisHandoffController
import dev.folia.player.ui.feature.bravais.LocalBravaisCoverFlight
import dev.folia.player.ui.feature.bravais.LocalBravaisHandoff
import dev.folia.player.ui.feature.bravais.LocalBravaisHandoffIncoming
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisWallHandoff
import dev.folia.player.ui.screen.home.CollectionSurfaceHost
import dev.folia.player.ui.screen.home.BravaisExploreScreen
import dev.folia.player.ui.screen.home.BravaisPlaylistScreen
import dev.folia.player.ui.screen.home.GridPlaylistScreen
import dev.folia.player.ui.screen.home.DirectoryScreen
import dev.folia.player.ui.screen.command.CommandEntry
import dev.folia.player.ui.screen.command.CommandPalette
import dev.folia.player.ui.screen.command.ArtistAction
import dev.folia.player.ui.screen.command.GridAction
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardType
import dev.folia.player.state.home.LocalSection
import dev.folia.player.ui.screen.command.DirectoryAction
import dev.folia.player.ui.screen.command.LocalArtistSurface
import dev.folia.player.ui.screen.command.LocalDirectorySurface
import dev.folia.player.ui.screen.command.LocalPanelSurface
import dev.folia.player.ui.screen.command.LocalScratchpadSurface
import dev.folia.player.ui.screen.command.PageSurfaceScope
import dev.folia.player.ui.screen.command.PanelAction
import dev.folia.player.ui.screen.command.ScratchpadAction
import dev.folia.player.ui.screen.command.GridLookSurface
import dev.folia.player.ui.screen.command.GridSurfaceScope
import dev.folia.player.ui.screen.command.LocalGridSurface
import dev.folia.player.ui.screen.command.MotionSurface
import dev.folia.player.ui.screen.command.PosterTintSurface
import dev.folia.player.ui.screen.command.QueueSurface
import dev.folia.player.ui.screen.command.SearchSurface
import dev.folia.player.ui.screen.command.SleepTimerSurface
import dev.folia.player.ui.screen.command.SuiteSurface
import dev.folia.player.ui.screen.command.VolumeSurface
import dev.folia.player.ui.screen.command.WallLookSurface
import dev.folia.player.ui.account.AccountViewModel
import dev.folia.player.ui.account.LoginWindow
import dev.folia.player.ui.screen.home.HomeScreen
import dev.folia.player.ui.screen.lattice.LatticeScreen
import dev.folia.player.ui.feature.scratchpad.LocalScratchpadHost
import dev.folia.player.ui.feature.scratchpad.ScratchpadHostOverlay
import dev.folia.player.ui.feature.scratchpad.ScratchpadHostState
import dev.folia.player.ui.feature.scratchpad.ScratchpadStrings
import dev.folia.player.ui.search.PlaylistPickerDialog
import dev.folia.player.ui.feature.explore.ExploreScreen
import dev.folia.player.ui.feature.playlist.PlaylistAddTarget
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.feature.ponder.PonderHost
import dev.folia.player.ui.feature.ponder.PonderViewModel
import dev.folia.player.ui.screen.ponder.PonderLibraryScreen
import dev.folia.player.ui.search.SearchScreen
import dev.folia.player.ui.settings.SettingsScreen
import dev.folia.player.ui.update.UpdatePromptHost
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.settings.ThemeViewModel
import dev.folia.player.ui.themepark.ThemeParkScreen
import dev.folia.player.ui.state.device.DeviceProfileViewModel
import dev.folia.player.ui.state.suite.LibrarySuiteViewModel
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaThemeRoot
import dev.folia.player.ui.theme.resolveTheme
import dev.folia.player.ui.theme.LocalPerformanceMode
import dev.folia.player.ui.theme.LocalReducedMorph
import dev.folia.player.ui.theme.LocalReducedTransitionOverlay
import dev.folia.domain.settings.MotionSettingsKeys
import dev.folia.player.ui.theme.FoliaFrameGateClock
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.theme.resolveFrameRateCap
import dev.folia.player.ui.theme.rememberSystemPrefersReducedMotion
import dev.folia.player.ui.theme.resolveReducedMotionSurface

@OptIn(UnstableApi::class)
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: PlayerViewModel by viewModels()
    private val themeViewModel: ThemeViewModel by viewModels()
    private val deviceViewModel: DeviceProfileViewModel by viewModels()
    private val settingsViewModel: SettingsViewModel by viewModels()

    /** 上一次 onStop 的时刻。用来算「退到后台多久就被拉回来了」。 */
    private var stoppedAt = 0L

    /**
     * Android 13+ 媒体通知权限：不申请则 MediaSessionService 的前台通知不显示，
     * 锁屏/通知栏卡片和后台保活都会失效。首次进入时申请一次即可。
     */
    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* 拒绝也不阻塞播放 */ }

    /**
     * 溯源：每次回到前台都把「是谁把这次启动递进来的」记一行。
     *
     * 查「切到后台又自己弹回来」时，光看 onPause/onResume 分不出是谁干的。
     * `referrer` 能直接指认调用方（系统媒体卡片通常是 `android-app://com.android.systemui`
     * 或 `com.miui.*`），`flags` 里带 `NEW_TASK` 说明是从通知 / 服务侧拉起。
     */
    override fun onStart() {
        super.onStart()
        val gap = if (stoppedAt == 0L) -1L else System.currentTimeMillis() - stoppedAt
        val source = describeLaunch()
        // 留在内存里一条，设置页直接可读：查「被系统拉回前台」不用开日志。
        LaunchTrace.record(source, gap)
        RunLog.i("Life", "onStart ← $source｜距上次退到后台 ${gap}ms")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        RunLog.i("Life", "onNewIntent ← ${describeLaunch()}")
    }

    override fun onStop() {
        stoppedAt = System.currentTimeMillis()
        super.onStop()
    }

    private fun describeLaunch(): String {
        val current = intent
        val flags = current?.flags ?: 0
        return buildString {
            append("action=").append(current?.action ?: "-")
            append(" flags=0x").append(Integer.toHexString(flags))
            // referrer 是系统告诉我们「这次是谁发起的」的唯一线索。
            referrer?.let { append(" referrer=").append(it) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 排查「后台被拉回前台」时，先把机型与 ROM 判定钉在日志开头。
        RunLog.i(
            "Device",
            "厂商=${Build.MANUFACTURER} 品牌=${Build.BRAND} 机型=${Build.MODEL} " +
                "SDK=${Build.VERSION.SDK_INT} 抑制会话跳转=${RomCompat.suppressMediaSessionActivity}",
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // 契约 22 号 §5.1：边到边，控制系统栏透明；真正的避让交给 PhoneInsets。
        enableEdgeToEdge()
        // 全局动效帧率限制器：给根 Recomposer 装一个带闸门的 MonotonicFrameClock，
        // 等价于上游 frameRateLimiter.ts 包装 window.requestAnimationFrame。
        // Recomposer 的生命周期由 Activity 托管，ON_DESTROY 时自动 cancel。
        val frameGateClock = FoliaFrameGateClock(
            delegate = checkNotNull(AndroidUiDispatcher.CurrentThread[MonotonicFrameClock]) {
                "AndroidUiDispatcher 必须提供 MonotonicFrameClock"
            },
        )
        val rootCompositionContext = View(this).createLifecycleAwareWindowRecomposer(
            coroutineContext = AndroidUiDispatcher.CurrentThread + frameGateClock,
            lifecycle = this.lifecycle,
        )
        setContent(parent = rootCompositionContext) {
            // 根布局只订播放状态的离散变化（status）：整份 snapshot 每 50ms 发一次进度，
            // 在 setContent 里直接 collect 会让整个 App 壳跟着 20Hz 重组（主题、窗口 insets、AppNav 全部重算）。
            val playbackStatus by remember(viewModel) {
                viewModel.snapshot.map { it.status }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = viewModel.snapshot.value.status)
            val tracks by viewModel.tracks.collectAsStateWithLifecycle()
            val themeMode by themeViewModel.mode.collectAsStateWithLifecycle()
            // 自定义 / 按歌曲生成的封面主题（双主题）；null 时用内置午夜/日光主题。
            val overrideDualTheme by themeViewModel.overrideDualTheme.collectAsStateWithLifecycle()
            val deviceProfile by deviceViewModel.profile.collectAsStateWithLifecycle()
            val settings by settingsViewModel.values.collectAsStateWithLifecycle()
            // 帧率上限改动即时生效，无需重建 Composition。
            LaunchedEffect(
                settings[MotionSettingsKeys.FRAME_RATE],
                settings[MotionSettingsKeys.FRAME_RATE_VALUE],
            ) {
                frameGateClock.setMaxFps(resolveFrameRateCap(settings))
            }
            // HUD 投影是窗口级效果（横屏 / 最亮 / 镜像），状态与播放页共用同一实例。
            val hudProjection: HudProjectionViewModel = hiltViewModel()
            val hudActive by hudProjection.active.collectAsStateWithLifecycle()

            // 窗口级副作用（系统栏 / 方向 / 亮度 / 底色）只在 RESUMED 时应用：
            // 部分 ROM（HyperOS 等）会把「后台应用修改窗口」当成显示请求，顺手把
            // Activity 提回前台。回到前台时 resumed 翻真，效果会再补一次。
            val lifecycleOwner = LocalLifecycleOwner.current
            var resumed by remember { mutableStateOf(false) }
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        // 只记"回到前台 / 退到后台"这两个：日志是用来查"切后台被弹回来"的，
                        // onStart/onCreate/onPause 每切一次屏就刷好几行，翻起来反而看不见关键的那条。
                        Lifecycle.Event.ON_RESUME -> {
                            resumed = true
                            RunLog.i("Life", "回到前台")
                        }
                        Lifecycle.Event.ON_PAUSE -> resumed = false
                        // 进后台时把播放现场写一次：位置本来每 5 秒落一次盘，这里补的是
                        // 「刚拖完进度条就划走」——不然最后那几秒会丢。
                        Lifecycle.Event.ON_STOP -> {
                            viewModel.flushPlaybackState()
                            RunLog.i("Life", "退到后台")
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            val configuration = LocalConfiguration.current
            val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val shortSideDp = minOf(configuration.screenWidthDp, configuration.screenHeightDp).toFloat()
            val resolvedType = deviceProfile.resolvedType(shortSideDp)
            val roomy = AndroidLayout.isRoomy(resolvedType, landscape)
            val uiScalePercent = AndroidLayout.effectiveUiScale(deviceProfile, shortSideDp, landscape)

            // 方向（契约 §2.4）：默认「跟随系统」——必须用 SCREEN_ORIENTATION_USER，
            // 它才尊重系统「自动旋转」开关（开=跟随传感器，关=保持当前）。
            // 用 SCREEN_ORIENTATION_UNSPECIFIED / PORTRAIT 都会把自动旋转压掉。
            // HUD 投影期间压过用户偏好：镜头要贴着挡风玻璃，必须是横屏。
            LaunchedEffect(deviceProfile.orientation, hudActive, resumed) {
                if (!resumed) return@LaunchedEffect
                requestedOrientation = when {
                    hudActive -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    deviceProfile.orientation == Orientation.AUTO ->
                        ActivityInfo.SCREEN_ORIENTATION_USER
                    deviceProfile.orientation == Orientation.PORTRAIT ->
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    else -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                }
            }

            // 系统栏图标与窗口底色要跟着主题走：否则浅色主题下是白图标压在白底上（看不见），
            // 且转场缝里会漏出 themes.xml 写死的深色。
            // 图标只有黑白两态、没法渐变，所以**延到过渡半程再翻**，与 isDark 分支同一时机。
            val effectiveDark = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }
            val resolvedTheme = resolveTheme(themeMode)
            var barsDark by remember { mutableStateOf(effectiveDark) }
            LaunchedEffect(effectiveDark) {
                if (barsDark == effectiveDark) return@LaunchedEffect
                delay(300)
                barsDark = effectiveDark
            }
            LaunchedEffect(barsDark, resumed) {
                if (!resumed) return@LaunchedEffect
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !barsDark
                controller.isAppearanceLightNavigationBars = !barsDark
            }
            LaunchedEffect(resolvedTheme.background, resumed) {
                if (!resumed) return@LaunchedEffect
                window.setBackgroundDrawable(
                    ColorDrawable(androidx.compose.ui.graphics.Color(resolvedTheme.background).toArgb()),
                )
            }

            // HUD 投影的亮度：开启时顶满，关闭还原系统亮度（BRIGHTNESS_OVERRIDE_NONE）。
            LaunchedEffect(hudActive, resumed) {
                if (!resumed) return@LaunchedEffect
                window.attributes = window.attributes.apply {
                    screenBrightness = if (hudActive) {
                        HudProjection.BRIGHTNESS_MAX
                    } else {
                        WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                }
            }

            // roomy（平板 / 手机横屏）时系统栏常驻收起（契约 §2.5）。
            LaunchedEffect(roomy, resumed) {
                if (!resumed) return@LaunchedEffect
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                if (roomy) {
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            // 进后台写现场的逻辑已经并入上面的 lifecycle observer。

            // 运行日志：默认关闭；关闭时 RunLog 不分配缓冲，不占运行内存。
            LaunchedEffect(settings["enable_run_log"]) {
                RunLog.setEnabled(settings["enable_run_log"] == "true")
            }

            // `local_library_auto_scan`：启动后自动扫一次媒体库（没有权限时 refresh 会安静返回）。
            LaunchedEffect(settings["local_library_auto_scan"]) {
                if (settings["local_library_auto_scan"] == "true") viewModel.refreshLibrary()
            }

            // 「保持屏幕常亮」设置（契约 23 号 general）：真实作用到窗口。
            val keepAwake = settings["keep_screen_awake"] == "true"
            LaunchedEffect(keepAwake, resumed) {
                if (!resumed) return@LaunchedEffect
                if (keepAwake) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            // 前台服务只为"后台继续响"而存在：用户一按下播放就拉起来。
            //
            // 不等到 PLAYING：在线曲目从点播到出声之间有一段 PREPARING（取流 + 缓冲），
            // 这期间切走应用的话，服务还没起、进程没有前台身份，系统可以把播放掐掉。
            // PREPARING 时 playWhenReady 已为真、列表也不为空，MediaSessionService 的
            // isPlaybackOngoing() 同样成立，会正常进前台，不会被 5 秒规则判为「没调 startForeground」。
            LaunchedEffect(playbackStatus, resumed) {
                // 只在状态真的翻页时写一行，别把每帧都记下来（那会把真正有用的那几条挤掉）。
                val title = viewModel.snapshot.value.currentTrack?.title ?: "-"
                RunLog.i("Playback", "$playbackStatus · $title")
                // 只在界面可见时拉起：Android 12+ 不允许后台启动前台服务，后台再叫一次
                // 只会拿到 ForegroundServiceStartNotAllowedException（崩溃记录的另一种来源）。
                if (!resumed) return@LaunchedEffect
                if (playbackStatus == PlaybackStatus.PLAYING || playbackStatus == PlaybackStatus.PREPARING) {
                    PlaybackService.start(this@MainActivity)
                }
            }

            // 契约 18 号 §4.4：降级动效开关 → 波次同拍、翻牌淡化、整层不倾斜。
            // 静态模式是总闸：一次停掉所有动画与重装饰。
            // 「跟随系统降低动态」对齐上游 useMotionSettingsStore：默认不跟随，
            // 只有用户主动打开且系统动画缩放为 0× 时，才把 6 个动效面一起压住。
            val staticMode = settings["enable_static_mode"] == "true"
            val followSystemReducedMotion = settings["reduce_motion_follow_system"] == "true"
            val systemPrefersReducedMotion = rememberSystemPrefersReducedMotion()
            fun surfaceReduced(key: String): Boolean = resolveReducedMotionSurface(
                surfaceReduced = settings[key] == "true",
                followSystem = followSystemReducedMotion,
                systemPrefersReducedMotion = systemPrefersReducedMotion,
            ) || staticMode
            val reducedMotion = surfaceReduced("reduce_motion_ui_micro_motion")
            // 契约 18 号 §5.1：精简装饰档 → 去噪点 / 暗角 / 大投影。
            val performanceMode = settings["performance_mode"] == "true" || staticMode
            // 「降低拼贴动态」只作用于 bravais 墙；「降低集合变形」只作用于 grid 级联 / morph；
            // 「降低转场覆盖」只作用于缝翻转与进出层。
            val latticeReduced = surfaceReduced("reduce_motion_lattice")
            val reduceMorph = surfaceReduced("reduce_motion_collection_morph")
            val reduceOverlay = surfaceReduced("reduce_motion_transition_overlay")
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
                        FoliaThemeRoot(mode = themeMode, dualTheme = overrideDualTheme) {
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
// 枚举顺序即 backStack 的 ordinal 编码，**只能往末尾追加**（中间插入会让已保存的栈错位）。
private enum class Screen { Home, Search, Collection, Player, Tone, Settings, Lattice, Directory, Ponder, Explore, Playlist }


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
    accountViewModel: AccountViewModel = hiltViewModel(),
    /**
     * 墙面参数的唯一持有者。B1 约束的是**渲染路径**（只有 bravais 读它），命令面板是全局入口，
     * 但这一条命令只在生效 suite 是 bravais 时才登记、`state` 也只在那个 surface 里 collect；
     * 切到 grid 时整条命令不存在，VM 也不会被订阅。
     */
    wallLookViewModel: LibraryWallLookViewModel = hiltViewModel(),
) {
    var backStack by rememberSaveable { mutableStateOf(intArrayOf(Screen.Home.ordinal)) }
    // 集合导航栈（契约 01 §6）：一个栈装专辑 / 歌手 / 歌单，渲染由 CollectionSurfaceHost 按 type 分派。
    // 快照经 CollectionNavSaver 持久化，旋转屏幕与进程回收后栈不丢。
    var collectionSnapshot by rememberSaveable(stateSaver = CollectionNavSaver.Saver) {
        mutableStateOf<CollectionNavigationSnapshot?>(null)
    }
    val collectionNav = remember {
        CollectionNavController(collectionSnapshot) { collectionSnapshot = it }
    }
    // 首页搜索框提交的词：搜索页以它起步（PC runSearch → SearchWorkspace）。
    var searchQuery by rememberSaveable { mutableStateOf("") }
    // 当前打开的歌单（Playlist 路由的参数）；null = 没有选中。
    var selectedPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    // 保存快照里的 ordinal 可能来自旧版本（删过路由项），下标越界会当场崩在启动第一帧。
    val current = Screen.entries.getOrNull(backStack.last()) ?: Screen.Home
    // 命令面板（契约 01 号 command-palette）。纯触摸端：面板始终空词打开。
    var paletteOpen by remember { mutableStateOf(false) }
    // 打开调音台的一次性请求：播放页消费后回填 false，不会在下次进播放页时重放
    // （契约 06 §4.2 的命令面板入口）。
    var openConsole by rememberSaveable { mutableStateOf(false) }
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
    // 切 suite 时丢掉还没用掉的起点磁贴与 shift（major `resetBravaisTransitions`）。
    LaunchedEffect(activeSuite) { collectionNav.resetTransitions() }
    // 命令表的可用性只看这两项（「播放后打开」已在某一档就不列那一条），
    // 不订阅整张设置表：否则拖动叠色强度时命令表会跟着重建。
    val settingsValues by settingsViewModel.values.collectAsStateWithLifecycle()
    // 「本地曲库自动扫描」：开启时挂 MediaStore 的 ContentObserver，媒体库一变就重扫。
    // 值还没读到时不动——否则会在启动瞬间把用户开着的监听关掉，再打开。
    LaunchedEffect(settingsValues["local_library_auto_scan"]) {
        val raw = settingsValues["local_library_auto_scan"]
        if (raw != null) viewModel.setAutoScan(raw == "true")
    }
    // 首页本地页签的可见集（设置 `show_home_tab_*`，缺省全部可见）。
    val homeVisibleSections = buildSet {
        if (settingsValues["show_home_tab_folders"] != "false") add(LocalSection.FOLDERS)
        if (settingsValues["show_home_tab_albums"] != "false") add(LocalSection.ALBUMS)
        if (settingsValues["show_home_tab_artists"] != "false") add(LocalSection.ARTISTS)
    }
    val playbackEntryId = settingsValues["playback_entry_view"]
    // 墙面当前档：只在 bravais 生效时订阅（切到 grid 时连流都不起）。
    // 行上的「点一下轮转」要靠它算下一档，不能拿 StateFlow 的初值去猜。
    val wallLookNow = if (isBravaisActive(activeSuite)) {
        wallLookViewModel.state.collectAsStateWithLifecycle().value
    } else {
        null
    }
    // 集合页发布的作用域（排序 / 信息面板 / 随机播放）。集合页在屏上时这几条命令才存在；
    // 这里逐字段读，变化只让 AppNav 重组，不牵动集合页本身。
    val gridSurface = remember { GridSurfaceScope() }
    val gridAttached = gridSurface.attached
    val gridName = gridSurface.collectionName
    val gridTrackCount = gridSurface.trackCount
    val gridAvailable = gridSurface.available
    val gridSortField = gridSurface.sortField
    val gridSortDirection = gridSurface.sortDirection
    val gridInfoOpen = gridSurface.infoPanelOpen

    // 三处页面级作用域（歌手页 / 播放页面板 / 速记簿）：与集合页同一套「页面发布、面板读取」。
    val artistSurface = remember { PageSurfaceScope<ArtistAction>() }
    val artistAttached = artistSurface.attached
    val artistTitle = artistSurface.title
    val artistDetail = artistSurface.detail
    val artistAvailable = artistSurface.available
    val artistInfoOpen = artistSurface.currentKey == "info"

    val panelSurface = remember { PageSurfaceScope<PanelAction>() }
    val panelAttached = panelSurface.attached
    val panelAvailable = panelSurface.available
    val panelTabLabel = panelSurface.detail

    // 目录页的批选作用域（播放选中 / 入队 / 建歌单 / 全选 / 清空）。
    val directorySurface = remember { PageSurfaceScope<DirectoryAction>() }
    val directoryAttached = directorySurface.attached
    val directoryDetail = directorySurface.detail
    val directoryAvailable = directorySurface.available

    val scratchpadSurface = remember { PageSurfaceScope<ScratchpadAction>() }
    val scratchpadAttached = scratchpadSurface.attached
    val scratchpadTitle = scratchpadSurface.title
    val scratchpadDetail = scratchpadSurface.detail
    val scratchpadAvailable = scratchpadSurface.available
    // 正在播放曲目：集合页里对应卡勾「正在播放」描边。只订阅曲目 id 的变化。
    val currentTrackFlow = remember(viewModel) {
        viewModel.snapshot.map { it.currentTrack?.id }.distinctUntilChanged()
    }
    val currentTrackId by currentTrackFlow.collectAsStateWithLifecycle(initialValue = null)
    // Bravais 聚焦卡：播放/暂停态与播放队列里的曲目 id（只订阅离散值，进度跳动不触发重组）。
    val bravaisPlayingFlow = remember(viewModel) {
        viewModel.snapshot
            .map { it.status == PlaybackStatus.PLAYING || it.status == PlaybackStatus.PREPARING }
            .distinctUntilChanged()
    }
    val bravaisPlaying by bravaisPlayingFlow.collectAsStateWithLifecycle(initialValue = false)
    val bravaisQueueFlow = remember(viewModel) {
        viewModel.queue.map { queue -> queue.mapTo(HashSet()) { it.id } }.distinctUntilChanged()
    }
    val bravaisQueuedIds by bravaisQueueFlow.collectAsStateWithLifecycle(initialValue = emptySet())
    // 搜索结果的「加入歌单」目标：既可能是本地曲目也可能是在线歌曲，统一收进 PlaylistAddTarget。
    var playlistAddTarget by remember { mutableStateOf<PlaylistAddTarget?>(null) }
    // 账户状态：登录按钮（网格主题右下角的头像）与登录窗口共用这一份。
    val accountState by accountViewModel.state.collectAsStateWithLifecycle()
    // 已登录平台的头像 / 昵称：网格主题的账户按钮显示真人头像，未登录时显示人形图标。
    val signedInAccount = remember(accountState.rows) {
        accountState.rows.firstOrNull { it.status == AccountStatus.AUTHENTICATED }?.user
    }
    // 歌单与播放器分开：歌单读写走 Room 仓储，播放器不再持有歌单。
    val playlistViewModel: PlaylistViewModel = hiltViewModel()
    val scratchpadHost = remember { ScratchpadHostState() }
    val ponderViewModel: PonderViewModel = hiltViewModel()
    val playlists by playlistViewModel.summaries.collectAsStateWithLifecycle()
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
        if (backStack.size > 1) {
            backStack = backStack.copyOf(backStack.size - 1)
        }
    }

    fun openPalette() {
        paletteOpen = true
    }

    BackHandler(enabled = backStack.size > 1) { back() }

    // 命令目录：只登记真的有 handler 的项（不做"敬请期待"）。
    val commands = remember(
        viewModel,
        themeViewModel,
        suiteViewModel,
        settingsViewModel,
        activeSuite,
        playbackEntryId,
        wallLookNow,
        gridAttached,
        gridName,
        gridTrackCount,
        gridAvailable,
        gridSortField,
        gridSortDirection,
        gridInfoOpen,
        artistAttached,
        artistTitle,
        artistDetail,
        artistAvailable,
        artistInfoOpen,
        panelAttached,
        panelAvailable,
        panelTabLabel,
        scratchpadAttached,
        scratchpadTitle,
        scratchpadDetail,
        scratchpadAvailable,
    ) {
        fun nextLook(current: LibraryWallLook): LibraryWallLook = when (current) {
            LibraryWallLook.SOLID -> LibraryWallLook.PARTIAL
            LibraryWallLook.PARTIAL -> LibraryWallLook.CLEAR
            LibraryWallLook.CLEAR -> LibraryWallLook.SOLID
        }
        fun toggle(key: String, default: Boolean = false) {
            val on = (settingsViewModel.values.value[key] ?: default.toString()).toBoolean()
            settingsViewModel.set(key, (!on).toString())
        }
        listOfNotNull(
            CommandEntry(
                AppCommand("play-toggle", "播放 / 暂停", "播放", "切换当前曲目的播放状态", listOf("pause", "play", "toggle")),
                viewModel::togglePlayback,
            ),
            CommandEntry(AppCommand("next", "下一首", "播放", "跳到队列里的下一首", listOf("skip", "next")), viewModel::next),
            CommandEntry(AppCommand("prev", "上一首", "播放", "回到队列里的上一首", listOf("previous", "back")), viewModel::previous),
            CommandEntry(AppCommand("shuffle", "打乱队列", "播放", "正在播的这首挪到第一位，其余随机重排", listOf("shuffle", "random")), viewModel::shuffle),
            CommandEntry(
                AppCommand("repeat-cycle", "切换循环模式", "播放", "关 → 列表循环 → 单曲循环", listOf("repeat", "loop")),
                viewModel::cycleRepeatMode,
            ),
            CommandEntry(
                AppCommand("queue-clear", "清空队列", "播放", "停止播放并卸载当前曲目", listOf("clear", "queue")),
                viewModel::clearQueue,
            ),
            // 「播放后打开」三档（sonnet settingsCommands 的 playback-entry-view-*）：
            // 值真的被 navigateAfterPlay 读取，所以只列没选的那两档（选了哪档，哪档就消失）。
            if (playbackEntryId != PlaybackEntryView.PLAYER.id) CommandEntry(
                AppCommand("playback-entry-player", "播放后打开：播放页", "播放", "点播放直接进全屏播放页", listOf("entry view", "player", "播放进入视图")),
                { settingsViewModel.set("playback_entry_view", PlaybackEntryView.PLAYER.id) },
            ) else null,
            if (playbackEntryId != PlaybackEntryView.LATTICE.id) CommandEntry(
                AppCommand("playback-entry-lattice", "播放后打开：队列拼贴", "播放", "点播放进队列海报墙", listOf("entry view", "lattice", "播放进入拼贴")),
                { settingsViewModel.set("playback_entry_view", PlaybackEntryView.LATTICE.id) },
            ) else null,
            if (playbackEntryId != PlaybackEntryView.STAY.id) CommandEntry(
                AppCommand("playback-entry-stay", "播放后留在原处", "播放", "只开始播放，不跳页", listOf("entry view", "stay", "原地播放", "不跳转")),
                { settingsViewModel.set("playback_entry_view", PlaybackEntryView.STAY.id) },
            ) else null,
            // sonnet `settings-toggle-lattice-auto-focus`（键 `lattice_auto_focus_on_song_change`，默认开）：
            // 关掉后队列拼贴不再跟着切歌挪镜头，也不替用户展开当前卡。
            CommandEntry(
                AppCommand(
                    "lattice-auto-focus",
                    "队列拼贴：切歌自动聚焦",
                    "外观",
                    "切歌时把镜头带到正在播的那张卡；关掉则停在原处",
                    listOf("lattice", "auto focus", "follow", "队列拼贴", "切歌自动聚焦", "跟随播放", "拼贴"),
                ),
                { toggle("lattice_auto_focus_on_song_change", default = true) },
            ),
            // sonnet `settings-media-cache`（键 `enable_media_cache`，默认开）+ 同时播放
            // （键 `mix_with_other_audio`，默认开）。两项都在设置页有行，这里给一条快捷拨动。
            CommandEntry(
                AppCommand(
                    "media-cache",
                    "缓存播过的在线歌曲",
                    "存储",
                    "关掉后不再下载新缓存；已经存下的仍能离线播放",
                    listOf("cache", "media cache", "缓存", "离线", "下载"),
                ),
                { toggle("enable_media_cache", default = true) },
            ),
            CommandEntry(
                AppCommand(
                    "mix-with-other-audio",
                    "与其他音源同时播放",
                    "播放",
                    "别的应用出声时不暂停音乐；关掉则按系统默认抢焦点",
                    listOf("mix", "audio focus", "同时播放", "一起响", "焦点"),
                ),
                { toggle("mix_with_other_audio", default = true) },
            ),
            CommandEntry(
                AppCommand("go-home", "回首页", "导航", "回到资料库首页", listOf("home", "library")),
                {
                    collectionNav.clear()
                    backStack = intArrayOf(Screen.Home.ordinal)
                },
            ),
            CommandEntry(AppCommand("open-player", "打开播放页", "导航", "全屏播放页与右侧面板", listOf("player", "now playing")), { navigate(Screen.Player) }),
            CommandEntry(AppCommand("open-lattice", "打开队列拼贴", "导航", "把当前队列铺成一面海报墙", listOf("lattice", "wall", "拼贴")), { navigate(Screen.Lattice) }),
            CommandEntry(
                AppCommand("open-search", "搜索曲库", "导航", "按歌名 / 歌手 / 专辑搜索", listOf("search", "find")),
                { searchQuery = ""; navigate(Screen.Search) },
            ),
            CommandEntry(
                AppCommand("open-directory", "打开目录", "导航", "所有专辑与歌手铺成一张地图", listOf("directory", "map", "目录", "地图", "全部专辑")),
                { navigate(Screen.Directory) },
            ),
            CommandEntry(AppCommand("open-settings", "打开设置", "导航", "外观、播放页、主页与动画", listOf("settings", "preferences")), { navigate(Screen.Settings) }),
            CommandEntry(
                AppCommand("open-explore", "打开探索", "导航", "按音源推荐挑歌，可整批换一换", listOf("explore", "discover", "探索", "推荐", "发现")),
                { navigate(Screen.Explore) },
            ),
            CommandEntry(
                AppCommand("open-ponder", "打开思索目录", "帮助", "所有交互式教程，可重看", listOf("ponder", "tutorial", "guide", "思索", "教程", "引导")),
                { navigate(Screen.Ponder) },
            ),
            CommandEntry(
                AppCommand("ponder-reset", "重新显示引导", "帮助", "把「已看过」清空，下次会重新提示", listOf("ponder", "reset", "思索", "重置", "引导")),
                { ponderViewModel.resetSeen() },
            ),
            CommandEntry(
                AppCommand("new-playlist", "新建歌单", "资料库", "建一张空的 Folia 歌单并打开", listOf("playlist", "new", "歌单", "新建")),
                {
                    playlistViewModel.create("新建歌单") { id ->
                        selectedPlaylistId = id
                        navigate(Screen.Playlist)
                    }
                },
            ),
            CommandEntry(
                AppCommand(
                    "playback-equalizer",
                    "音频效果 · 调音台",
                    "播放",
                    "均衡器、压缩、混响等 8 个模块与方案",
                    listOf("tone", "eq", "equalizer", "调音", "均衡", "音频效果"),
                ),
                { openConsole = true; navigate(Screen.Player) },
            ),
            CommandEntry(AppCommand("theme-system", "主题跟随系统", "外观", "深浅色跟随系统设置", listOf("theme", "system", "auto")), { themeViewModel.setMode(ThemeMode.SYSTEM) }),
            CommandEntry(AppCommand("theme-dark", "切换为深色", "外观", "强制使用午夜墨染", listOf("theme", "dark", "midnight")), { themeViewModel.setMode(ThemeMode.DARK) }),
            CommandEntry(AppCommand("theme-light", "切换为浅色", "外观", "强制使用日光素白", listOf("theme", "light", "daylight")), { themeViewModel.setMode(ThemeMode.LIGHT) }),
            CommandEntry(AppCommand("suite-grid", "资料库切换为网格", "外观", "六边形网格墙首页", listOf("suite", "grid", "网格")), { suiteViewModel.select(LibrarySuiteId.GRID) }),
            CommandEntry(AppCommand("suite-bravais", "资料库切换为 Bravais", "外观", "砖石墙面首页", listOf("suite", "bravais", "墙面")), { suiteViewModel.select(LibrarySuiteId.BRAVAIS) }),
            // 海报叠色（sonnet latticePosterTintSurface）：这一屏改的就是墙上卡片正在用的那几项。
            CommandEntry(
                AppCommand("poster-tint", "海报叠色", "外观", "叠色开关、自定义色与强度", listOf("tint", "color", "叠色", "着色", "封面")),
                run = { toggle("lattice_poster_tint") },
                // 选择器类命令：点行是「切一档」，面板不关，好接着在右边的预览里看效果。
                dismissOnRun = false,
                surface = {
                    val values by settingsViewModel.values.collectAsStateWithLifecycle()
                    PosterTintSurface(
                        enabled = values["lattice_poster_tint"] != "false",
                        customColor = values["lattice_poster_tint_custom_color"] == "true",
                        color = values["lattice_poster_tint_color"] ?: "#161419",
                        intensity = values["lattice_poster_tint_intensity"]?.toFloatOrNull() ?: 0.5f,
                        onEnabled = { settingsViewModel.set("lattice_poster_tint", it.toString()) },
                        onCustomColor = { settingsViewModel.set("lattice_poster_tint_custom_color", it.toString()) },
                        onColor = { settingsViewModel.set("lattice_poster_tint_color", it) },
                        onIntensity = { settingsViewModel.set("lattice_poster_tint_intensity", it.toString()) },
                    )
                },
            ),
            // Bravais 墙面（sonnet libraryWallLookCommands 的四个 picker）：只在墙面正在用时出现，
            // 点行按「实色 → 部分透明 → 全透明」轮转，右边的预览里能接着调窗数与信息条。
            if (wallLookNow != null) CommandEntry(
                AppCommand("wall-look", "墙面透光", "外观", "透光档位、窗数、信息条与叠页边", listOf("bravais", "wall", "透光", "墙面", "信息条", "窗")),
                run = { wallLookViewModel.setLook(nextLook(wallLookNow.look)) },
                dismissOnRun = false,
                surface = {
                    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
                    WallLookSurface(
                        state = wallLook,
                        onLook = wallLookViewModel::setLook,
                        onWindows = wallLookViewModel::setWindowsPerBlock,
                        onSeamDirection = wallLookViewModel::setSeamDirection,
                        onSeamStyle = wallLookViewModel::setSeamStyle,
                        onSeamClear = wallLookViewModel::setSeamClear,
                        onStackEdges = wallLookViewModel::setCollectionStackEdges,
                    )
                },
            ) else null,
            CommandEntry(
                AppCommand("static-mode", "切换静态模式", "动画", "停掉所有动画与重装饰（省电）", listOf("static", "reduce", "motion")),
                { toggle("enable_static_mode") },
            ),
            CommandEntry(
                AppCommand("reduce-motion", "切换降低动态", "动画", "减少控件微动效", listOf("reduce", "motion", "animation")),
                { toggle("reduce_motion_ui_micro_motion") },
            ),
            CommandEntry(
                AppCommand("performance-mode", "切换精简装饰", "动画", "去掉噪点、暗角与大投影", listOf("performance", "gpu", "speed")),
                { toggle("performance_mode") },
            ),
            CommandEntry(
                AppCommand("rescan", "重新扫描曲库", "资料库", "重新读取设备上的音频文件", listOf("scan", "refresh", "rescan")),
                viewModel::refreshLibrary,
            ),
            // ---- 以下带 surface：选中即预览，值是真的、改了立刻生效（契约 11 §1.4）----
            CommandEntry(
                AppCommand("volume", "输出音量", "播放", "拖动滑块直接改音量", listOf("volume", "音量", "sound")),
                run = { viewModel.setVolume(if (viewModel.volume.value > 0f) 0f else 1f) },
                surface = {
                    val volume by viewModel.volume.collectAsStateWithLifecycle()
                    VolumeSurface(volume = volume, onChange = viewModel::setVolume)
                },
            ),
            CommandEntry(
                AppCommand("queue", "查看队列", "播放", "当前队列：点一首直接跳播", listOf("queue", "队列", "up next")),
                run = { navigate(Screen.Player) },
                surface = {
                    val queue by viewModel.queue.collectAsStateWithLifecycle()
                    val currentTrackId by remember(viewModel) {
                        viewModel.snapshot.map { it.currentTrack?.id }.distinctUntilChanged()
                    }.collectAsStateWithLifecycle(initialValue = viewModel.snapshot.value.currentTrack?.id)
                    QueueSurface(
                        tracks = queue,
                        currentTrackId = currentTrackId,
                        onPlayAt = viewModel::playAt,
                        onShuffle = viewModel::shuffle,
                        onClear = viewModel::clearQueue,
                    )
                },
            ),
            CommandEntry(
                AppCommand("sleep-timer", "睡眠定时", "播放", "到点暂停，不卸载当前曲目", listOf("sleep", "timer", "睡眠", "定时")),
                run = { viewModel.startSleepTimer(30) },
                surface = {
                    val deadline by viewModel.sleepDeadline.collectAsStateWithLifecycle()
                    SleepTimerSurface(
                        deadline = deadline,
                        onStart = viewModel::startSleepTimer,
                        onCancel = viewModel::cancelSleepTimer,
                    )
                },
            ),
            CommandEntry(
                AppCommand("grid-look", "网格外观", "外观", "全出血、方卡、最小缩放与透明度", listOf("grid", "card", "网格", "封面")),
                run = { toggle("grid_view_full_bleed_cover") },
                surface = {
                    val values by settingsViewModel.values.collectAsStateWithLifecycle()
                    GridLookSurface(
                        minScale = values["grid_view_min_card_scale"]?.toFloatOrNull() ?: FoliaHexGrid.minScaleDefault,
                        minOpacity = values["grid_view_min_card_opacity"]?.toFloatOrNull() ?: FoliaHexGrid.minOpacityDefault,
                        fullBleed = values["grid_view_full_bleed_cover"] == "true",
                        squareCards = values["grid_view_square_card"] == "true",
                        onMinScale = { settingsViewModel.set("grid_view_min_card_scale", it.toString()) },
                        onMinOpacity = { settingsViewModel.set("grid_view_min_card_opacity", it.toString()) },
                        onFullBleed = { settingsViewModel.set("grid_view_full_bleed_cover", it.toString()) },
                        onSquareCards = { settingsViewModel.set("grid_view_square_card", it.toString()) },
                    )
                },
            ),
            CommandEntry(
                AppCommand("suite-look", "资料库外观", "外观", "网格 / Bravais 与深浅色", listOf("suite", "theme", "外观", "墙面")),
                run = { suiteViewModel.select(if (activeSuite == LibrarySuiteId.BRAVAIS) LibrarySuiteId.GRID else LibrarySuiteId.BRAVAIS) },
                surface = {
                    val suite by suiteViewModel.active.collectAsStateWithLifecycle()
                    val themeMode by themeViewModel.mode.collectAsStateWithLifecycle()
                    SuiteSurface(
                        suite = suite,
                        onSuite = suiteViewModel::select,
                        options = suiteViewModel.options,
                        themeLabel = when (themeMode) {
                            ThemeMode.SYSTEM -> "跟随系统"
                            ThemeMode.DARK -> "深色"
                            ThemeMode.LIGHT -> "浅色"
                        },
                        onThemeSystem = { themeViewModel.setMode(ThemeMode.SYSTEM) },
                        onThemeDark = { themeViewModel.setMode(ThemeMode.DARK) },
                        onThemeLight = { themeViewModel.setMode(ThemeMode.LIGHT) },
                    )
                },
            ),
            CommandEntry(
                AppCommand("motion-look", "动态效果", "动画", "静态模式与三档降动态", listOf("motion", "animation", "动画", "静态")),
                run = { toggle("enable_static_mode") },
                surface = {
                    val values by settingsViewModel.values.collectAsStateWithLifecycle()
                    MotionSurface(
                        staticMode = values["enable_static_mode"] == "true",
                        reduceMicro = values["reduce_motion_ui_micro_motion"] == "true",
                        reduceLattice = values["reduce_motion_lattice"] == "true",
                        reduceOverlay = values["reduce_motion_transition_overlay"] == "true",
                        onSet = { key, on -> settingsViewModel.set(key, on.toString()) },
                    )
                },
            ),
            CommandEntry(
                AppCommand("login", "登录在线服务器", "账户", "网易云扫码 / Navidrome 账号密码", listOf("login", "account", "登录", "账户", "netease", "网易云", "扫码", "navidrome")),
                run = { accountViewModel.openLogin(null) },
            ),
            // ---- 集合页作用域（sonnet gridCommands 在本端有宿主的那几条）----
            // 网格自己发布「现在支持哪些动作」（文件夹 / 全部歌曲才排序），所以这里不重复判断类型，
            // 只问 gridAvailable：分支规则留在页面里，面板与按钮不会各说一套。
            if (gridAttached && GridAction.SORT_FILE_NAME in gridAvailable) CommandEntry(
                AppCommand(
                    "grid-sort-file-name",
                    "按文件名排序",
                    "集合",
                    "「$gridName」按文件名重新排列 · ${describeLocalSort(gridSortField, gridSortDirection)}",
                    listOf("sort", "filename", "按文件名", "排序"),
                ),
                { gridSurface.run(GridAction.SORT_FILE_NAME) },
            ) else null,
            if (gridAttached && GridAction.SORT_MODIFIED_DATE in gridAvailable) CommandEntry(
                AppCommand(
                    "grid-sort-modified-date",
                    "按修改时间排序",
                    "集合",
                    "「$gridName」按文件最后修改时间排列 · ${describeLocalSort(gridSortField, gridSortDirection)}",
                    listOf("sort", "date", "mtime", "按修改时间", "排序"),
                ),
                { gridSurface.run(GridAction.SORT_MODIFIED_DATE) },
            ) else null,
            if (gridAttached && GridAction.SORT_ALBUM_TRACK in gridAvailable) CommandEntry(
                AppCommand(
                    "grid-sort-album-track",
                    "按音轨号排序",
                    "集合",
                    "「$gridName」按专辑与音轨号排列 · ${describeLocalSort(gridSortField, gridSortDirection)}",
                    listOf("sort", "track", "按音轨号", "排序"),
                ),
                { gridSurface.run(GridAction.SORT_ALBUM_TRACK) },
            ) else null,
            if (gridAttached && GridAction.TOGGLE_SORT_DIRECTION in gridAvailable) CommandEntry(
                AppCommand(
                    "grid-sort-direction",
                    "反转排序方向",
                    "集合",
                    "「$gridName」当前${gridSortDirection.label} → 点一次变${gridSortDirection.reversed().label}",
                    listOf("reverse", "ascending", "descending", "倒序", "升序", "降序"),
                ),
                { gridSurface.run(GridAction.TOGGLE_SORT_DIRECTION) },
            ) else null,
            if (gridAttached && GridAction.TOGGLE_INFO_PANEL in gridAvailable) CommandEntry(
                AppCommand(
                    "grid-toggle-info-panel",
                    "显示或收起集合信息",
                    "集合",
                    "「$gridName」左侧的信息与操作面板 · 当前${if (gridInfoOpen) "已展开" else "已收起"}",
                    listOf("collection info", "cut in panel", "合集信息", "信息面板"),
                ),
                { gridSurface.run(GridAction.TOGGLE_INFO_PANEL) },
            ) else null,
            if (gridAttached && GridAction.SHUFFLE_PLAY in gridAvailable) CommandEntry(
                AppCommand(
                    "grid-shuffle-play-filtered",
                    "随机播放这个集合",
                    "集合",
                    "「$gridName」共 $gridTrackCount 首，打乱顺序后从随机一首开始",
                    listOf("shuffle", "random", "随机播放", "乱序"),
                ),
                { gridSurface.run(GridAction.SHUFFLE_PLAY) },
            ) else null,

            // ---- 目录页作用域（sonnet directoryCommands 在本端有宿主的那几条）----
            if (directoryAttached && DirectoryAction.PLAY_SELECTION in directoryAvailable) CommandEntry(
                AppCommand(
                    "directory-play-selection",
                    "播放选中的卡片",
                    "目录",
                    "按卡片顺序展开选中集合里的曲目并开始播放 · $directoryDetail",
                    listOf("directory", "play selection", "批量播放", "目录"),
                ),
                { directorySurface.run(DirectoryAction.PLAY_SELECTION) },
            ) else null,
            if (directoryAttached && DirectoryAction.ENQUEUE_SELECTION in directoryAvailable) CommandEntry(
                AppCommand(
                    "directory-enqueue-selection",
                    "选中卡片加入队列",
                    "目录",
                    "把选中集合里的曲目接到队列末尾 · $directoryDetail",
                    listOf("directory", "enqueue", "批量入队", "目录"),
                ),
                { directorySurface.run(DirectoryAction.ENQUEUE_SELECTION) },
            ) else null,
            if (directoryAttached && DirectoryAction.CREATE_PLAYLIST in directoryAvailable) CommandEntry(
                AppCommand(
                    "directory-create-playlist",
                    "用选中卡片建歌单",
                    "目录",
                    "填一个名字，把选中的曲目存成一张本地歌单 · $directoryDetail",
                    listOf("directory", "playlist", "新建歌单", "目录"),
                ),
                { directorySurface.run(DirectoryAction.CREATE_PLAYLIST) },
            ) else null,
            if (directoryAttached && DirectoryAction.SELECT_ALL in directoryAvailable) CommandEntry(
                AppCommand(
                    "directory-select-all",
                    "全选目录里的卡片",
                    "目录",
                    "把这张墙上的所有集合都选上 · $directoryDetail",
                    listOf("directory", "select all", "全选", "目录"),
                ),
                { directorySurface.run(DirectoryAction.SELECT_ALL) },
            ) else null,
            if (directoryAttached && DirectoryAction.CLEAR_SELECTION in directoryAvailable) CommandEntry(
                AppCommand(
                    "directory-clear-selection",
                    "清空目录选择",
                    "目录",
                    "取消所有选中，动作栏随之收起",
                    listOf("directory", "clear", "取消选择", "目录"),
                ),
                { directorySurface.run(DirectoryAction.CLEAR_SELECTION) },
            ) else null,

            // ---- 歌手页作用域（sonnet artistCommands 在本端有宿主的那几条）----
            if (artistAttached && ArtistAction.PLAY_TOP in artistAvailable) CommandEntry(
                AppCommand(
                    "artist-play-top",
                    "播放热门歌曲",
                    "歌手",
                    "「$artistTitle」· $artistDetail · 从第一首顺序播放",
                    listOf("artist", "play", "歌手", "热门"),
                ),
                { artistSurface.run(ArtistAction.PLAY_TOP) },
            ) else null,
            if (artistAttached && ArtistAction.SHUFFLE_PLAY in artistAvailable) CommandEntry(
                AppCommand(
                    "artist-shuffle-play",
                    "随机播放这位歌手",
                    "歌手",
                    "「$artistTitle」· $artistDetail · 打乱后从随机一首开始",
                    listOf("artist", "shuffle", "随机", "歌手"),
                ),
                { artistSurface.run(ArtistAction.SHUFFLE_PLAY) },
            ) else null,
            if (artistAttached && ArtistAction.ENQUEUE_TOP in artistAvailable) CommandEntry(
                AppCommand(
                    "artist-enqueue-top",
                    "热门歌曲加入队列",
                    "歌手",
                    "把「$artistTitle」的热门歌曲整体接到队列末尾",
                    listOf("artist", "queue", "入队", "歌手"),
                ),
                { artistSurface.run(ArtistAction.ENQUEUE_TOP) },
            ) else null,
            if (artistAttached && ArtistAction.OPEN_ALL_SONGS in artistAvailable) CommandEntry(
                AppCommand(
                    "artist-open-all-songs",
                    "查看这位歌手的全部歌曲",
                    "歌手",
                    "「$artistTitle」· $artistDetail · 压入只含该歌手的集合页",
                    listOf("artist", "all songs", "全部歌曲", "歌手"),
                ),
                { artistSurface.run(ArtistAction.OPEN_ALL_SONGS) },
            ) else null,
            if (artistAttached && ArtistAction.TOGGLE_INFO in artistAvailable) CommandEntry(
                AppCommand(
                    "artist-toggle-info",
                    "显示或收起歌手信息",
                    "歌手",
                    "「$artistTitle」左侧的信息面板 · 当前${if (artistInfoOpen) "已展开" else "已收起"}",
                    listOf("artist", "info", "简介", "信息"),
                ),
                { artistSurface.run(ArtistAction.TOGGLE_INFO) },
            ) else null,

            // ---- 播放页面板作用域（sonnet panelCommands 的子集）----
            if (panelAttached && PanelAction.OPEN in panelAvailable) CommandEntry(
                AppCommand(
                    "panel-open",
                    "打开播放页面板",
                    "面板",
                    "右侧玻璃面板：封面 · 文件夹 · 控制 · 播放列表 · 账户",
                    listOf("panel", "面板", "sid", "打开"),
                ),
                { panelSurface.run(PanelAction.OPEN) },
            ) else null,
            if (panelAttached && PanelAction.CLOSE in panelAvailable) CommandEntry(
                AppCommand("panel-close", "收起播放页面板", "面板", "当前页签：$panelTabLabel", listOf("panel", "面板", "关闭", "收起")),
                { panelSurface.run(PanelAction.CLOSE) },
            ) else null,
            *panelTabEntries(panelAttached, panelAvailable, panelTabLabel, panelSurface),
            if (panelAttached && PanelAction.OPEN_CONSOLE in panelAvailable) CommandEntry(
                AppCommand(
                    "panel-open-console",
                    "打开调音台",
                    "面板",
                    "四段均衡 / 输出路由 / 方案条（面板内的音频效果入口）",
                    listOf("eq", "equalizer", "调音", "均衡器"),
                ),
                { panelSurface.run(PanelAction.OPEN_CONSOLE) },
            ) else null,
            if (panelAttached && PanelAction.OPEN_SCRATCHPAD in panelAvailable) CommandEntry(
                AppCommand(
                    "panel-open-scratchpad",
                    "打开速记簿",
                    "面板",
                    "写给当前这首曲子的草稿，停手 0.7 秒自动保存",
                    listOf("scratchpad", "note", "速记", "便签"),
                ),
                { panelSurface.run(PanelAction.OPEN_SCRATCHPAD) },
            ) else null,

            // ---- 速记簿作用域（sonnet scratchpadCommands 的子集）----
            if (scratchpadAttached && ScratchpadAction.PREV_TRACK in scratchpadAvailable) CommandEntry(
                AppCommand(
                    "scratchpad-prev-track",
                    "上一篇速记",
                    "速记簿",
                    "「$scratchpadTitle」· $scratchpadDetail · 切到上一首写过东西的曲子",
                    listOf("scratchpad", "prev", "上一篇", "速记"),
                ),
                { scratchpadSurface.run(ScratchpadAction.PREV_TRACK) },
            ) else null,
            if (scratchpadAttached && ScratchpadAction.NEXT_TRACK in scratchpadAvailable) CommandEntry(
                AppCommand(
                    "scratchpad-next-track",
                    "下一篇速记",
                    "速记簿",
                    "「$scratchpadTitle」· $scratchpadDetail · 切到下一首写过东西的曲子",
                    listOf("scratchpad", "next", "下一篇", "速记"),
                ),
                { scratchpadSurface.run(ScratchpadAction.NEXT_TRACK) },
            ) else null,
            if (scratchpadAttached && ScratchpadAction.CLEAR_CURRENT in scratchpadAvailable) CommandEntry(
                AppCommand(
                    "scratchpad-clear-current",
                    "清空当前速记",
                    "速记簿",
                    "「$scratchpadTitle」的草稿会被清空（只影响这一首）",
                    listOf("scratchpad", "clear", "清空", "速记"),
                ),
                { scratchpadSurface.run(ScratchpadAction.CLEAR_CURRENT) },
            ) else null,
            if (scratchpadAttached && ScratchpadAction.CLOSE in scratchpadAvailable) CommandEntry(
                AppCommand("scratchpad-close", "关闭速记簿", "速记簿", "回到播放页", listOf("scratchpad", "close", "关闭", "速记")),
                { scratchpadSurface.run(ScratchpadAction.CLOSE) },
            ) else null,

            CommandEntry(
                AppCommand("search-now", "搜索…", "导航", "输入关键词后回车进搜索页", listOf("search", "find", "搜索")),
                run = { navigate(Screen.Search) },
                surface = {
                    SearchSurface(
                        onSubmit = { word ->
                            searchQuery = word
                            paletteOpen = false
                            navigate(Screen.Search)
                        },
                    )
                },
            ),
        )
    }

    // 设置与搜索都是覆盖层而非整屏（契约 12 §2.3）：
    // - SettingsModal 是 `fixed inset-0 z-[100]`；
    // - SearchWorkspace 是 `fixed inset-0 z-50`（有集合在场时 z-[5]），主界面**不卸载**。
    // 所以底下继续画「进入覆盖层之前那一屏」，覆盖层只叠在上面：关掉搜索/设置时，
    // 首页的滚动位置、集合页的相机、播放页的面板开合都还在（之前当整屏做，返回即重建）。
    val settingsOpen = current == Screen.Settings
    var themeParkOpen by rememberSaveable { mutableStateOf(false) }
    // 搜索层挂载条件：栈里有 Search，且它上面只允许叠 Settings（设置是从搜索里打开的，
    // 关掉设置要落回搜索）。一旦上面是集合/播放页，说明搜索已被盖住（sonnet 是 z-[5] 被盖住
    // 但保持挂载；本端卸载，靠保存槽恢复）。
    val searchIndex = backStack.indexOfLast { Screen.entries[it] == Screen.Search }
    val searchMounted = searchIndex >= 0 && backStack.drop(searchIndex + 1).all {
        val above = Screen.entries[it]
        above == Screen.Settings || above == Screen.Search
    }
    val base = backStack.reversed()
        .firstOrNull { Screen.entries[it] != Screen.Settings && Screen.entries[it] != Screen.Search }
        ?.let { Screen.entries[it] } ?: Screen.Home

    // 移形换影（D9）：覆盖层挂在导航根上，跨页面存活。
    val morph = remember { MorphFlightController() }
    // 专辑封面飞行（major `bravaisCoverFlight`）：跨首页墙与专辑海报存活，挂在导航根上。
    val coverFlight = remember { BravaisCoverFlightState() }
    // 资料库墙 ↔ Lattice 的翻牌交接（major `useBravaisWallHandoff`）。
    val handoff = remember { BravaisHandoffController() }
    // 两个固定调用点交替承载主屏与交接层：离开侧始终留在自己原来的层，进来侧挂到空闲层，
    // 落位时只撤掉离开侧那层——任何一屏都不会在切换中被搬家重挂（否则闪一帧、队列拼贴重排）。
    var layerA by remember { mutableStateOf<Screen?>(base) }
    var layerB by remember { mutableStateOf<Screen?>(null) }
    var primaryIsA by remember { mutableStateOf(true) }
    var displayedBase by remember { mutableStateOf(base) }
    var handoffActive by remember { mutableStateOf(false) }
    val handoffWindowSize = LocalWindowInfo.current.containerSize
    LaunchedEffect(base) {
        val from = displayedBase
        val to = base
        if (from == to) return@LaunchedEffect
        fun setPrimary(screen: Screen) {
            if (primaryIsA) {
                layerA = screen
                layerB = null
            } else {
                layerB = screen
                layerA = null
            }
            displayedBase = screen
        }
        // 上一次交接还没结束又切了屏：直接落位到最新屏，不叠加两段动画（否则会卡在中间空屏）。
        val interrupted = handoff.session != null
        handoff.finish()
        handoffActive = false
        if (interrupted) {
            setPrimary(to)
            return@LaunchedEffect
        }
        fun isBravaisHandoffScreen(s: Screen): Boolean = isBravaisActive(activeSuite) && when (s) {
            Screen.Home, Screen.Collection, Screen.Explore, Screen.Playlist -> true
            else -> false
        }
        val cross = (isBravaisHandoffScreen(from) && to == Screen.Lattice) ||
            (from == Screen.Lattice && isBravaisHandoffScreen(to))
        if (!cross) {
            // 网格主题切屏直接换主层：旧屏立即卸载，不保留整层淡出，避免两套网格卡片同屏重叠；
            // 跨屏连续性由导航根上的移形换影封面（去程 / 返程）承接。
            setPrimary(to)
            return@LaunchedEffect
        }
        val direction = if (to == Screen.Lattice) {
            BravaisWallHandoff.Direction.TO_LATTICE
        } else {
            BravaisWallHandoff.Direction.FROM_LATTICE
        }
        val mode = if (homeReducedMotion || reduceTransitionOverlay) {
            BravaisWallHandoff.Mode.FADE
        } else {
            BravaisWallHandoff.Mode.FLIP
        }
        val closeWait = BravaisWallHandoff.handoffCloseWaitMs(
            openWidth = 120f,
            tiltDeg = -4f,
            seeThrough = false,
            reducedMotion = homeReducedMotion,
        )
        // FLIP 的换屏分两步：onFlipStart 把进来侧挂到空闲层，onFinish 把进来侧转为新主层并只撤掉离开侧。
        // 因此 FLIP 模式下 finally 的 onSwitch 绝不能再调 setPrimary（那会把进来侧清掉、再把离开侧搬到主层，
        // 随后 onFinish 又按旧主层清空，结果两层全 null = 永久黑屏）；FADE 仍由 onSwitch 直接换屏。
        val flip = mode == BravaisWallHandoff.Mode.FLIP
        handoff.start(
            direction = direction,
            mode = mode,
            origin = BravaisWallHandoff.Point(handoffWindowSize.width / 2f, handoffWindowSize.height / 2f),
            closeWaitMs = closeWait,
            reduced = homeReducedMotion,
            onSwitch = if (flip) {
                {}
            } else {
                { setPrimary(to) }
            },
            onFlipStart = {
                handoffActive = true
                if (primaryIsA) layerB = to else layerA = to
                displayedBase = to
            },
            onFinish = {
                handoffActive = false
                // 进来侧一直待在自己的空闲层不动；落位时只撤离开侧那层，并翻主层标记。
                if (primaryIsA) {
                    layerA = null
                    primaryIsA = false
                } else {
                    layerB = null
                    primaryIsA = true
                }
                displayedBase = to
            },
        )
    }
    DisposableEffect(Unit) { onDispose { handoff.finish() } }
    // 搜索覆盖层的保存槽（关掉搜索再打开、或从搜索结果进歌手页再回来，滚动与页签都还在）。
    val searchStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    // 纯触摸端：不接外接键盘，没有全局键位表。所有动作都必须有一条能点的路径
    // （首页/播放页/设置里的按钮、命令面板里的条目），这也是「假按钮」检查的前提。
    // 全应用的底部胶囊与墙面工具面板要能跳这几处：动作只有导航栈知道，放进 CompositionLocal，
    // 任何一屏的 HomePlayerBar 都能取到（对应 sonnet `wallToolsHost` 交给面板的公共动作）。
    val appChrome = remember {
        AppChrome(
            openPlayer = { navigate(Screen.Player) },
            openSettings = { navigate(Screen.Settings) },
            openQueue = { navigate(Screen.Lattice) },
            openSearch = { openPalette() },
        )
    }

    val scratchpadCovered = searchMounted || settingsOpen || themeParkOpen || paletteOpen ||
        playlistAddTarget != null || accountState.login.providerId != null

    CompositionLocalProvider(
        LocalMorphFlight provides morph,
        LocalGridSurface provides gridSurface,
        LocalArtistSurface provides artistSurface,
        LocalPanelSurface provides panelSurface,
        LocalScratchpadSurface provides scratchpadSurface,
        LocalScratchpadHost provides scratchpadHost,
        LocalDirectorySurface provides directorySurface,
        LocalAppChrome provides appChrome,
        // 墙面灯光（`lattice_lights_on`，默认开）：墙面的熄灯层与右下面板里的「开灯 / 关灯」共用这一份。
        LocalWallLights provides (settingsValues[WALL_LIGHTS_KEY] != "false"),
    ) {
        // 教程的「当前页」：决定点灯泡时打开哪一个主题。用 current（含覆盖层）而不是 base，
        // 这样在搜索/设置里点灯泡，得到的是搜索/设置的教程。
        val ponderPageId = when (current) {
            Screen.Home -> "home"
            Screen.Search -> "search"
            Screen.Player -> "player"
            Screen.Settings -> "settings"
            Screen.Playlist -> "playlist"
            Screen.Explore -> "explore"
            Screen.Ponder -> "ponder"
            else -> current.name.lowercase()
        }
        PonderHost(
            pageId = ponderPageId,
            onOpenLibrary = { navigate(Screen.Ponder) },
        ) {
        CompositionLocalProvider(LocalBravaisCoverFlight provides coverFlight) {
        CompositionLocalProvider(LocalBravaisHandoff provides handoff) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { scratchpadHost.handlePreviewKey(it, scratchpadCovered) }
                .onKeyEvent { scratchpadHost.handleKey(it, scratchpadCovered) },
        ) {
            val baseContent: @Composable (Screen) -> Unit = { screen ->
            when (screen) {
                Screen.Home -> HomeScreen(
                    onOpenSettings = { navigate(Screen.Settings) },
                    onOpenLogin = { accountViewModel.openLogin(null) },
                    onOpenCommands = { openPalette() },
                    onOpenSearch = { query ->
                        searchQuery = query
                        navigate(Screen.Search)
                    },
                    onOpenPlayer = { navigate(Screen.Player) },
                    // bravais 缝工具格的「队列」：与 sonnet 的 queue 一样进队列拼贴（Lattice）。
                    onOpenQueue = { navigate(Screen.Lattice) },
                    onOpenCollection = { card ->
                        if (card.type == HomeCardType.PERSONAL_FM) {
                            // 私人 FM 不是集合：按平台要一批歌起播，然后进电台形态（不进集合栈）。
                            viewModel.startPersonalFm(card.providerId.orEmpty())
                            navigate(Screen.Lattice)
                        } else {
                            // 在线歌单 / 每日推荐与本地集合走**同一个栈、同一套渲染**：曲目由宿主现拉，
                            // 网格主题铺网格、墙面主题铺墙，不再另开一屏列表。
                            collectionNav.openRoot(LocalCollections.fromHomeCard(card), CollectionOrigin.HOME)
                            navigate(Screen.Collection)
                        }
                    },
                    accountAvatarUrl = signedInAccount?.avatarUrl,
                    accountSignedIn = signedInAccount != null,
                    onOpenDirectory = { navigate(Screen.Directory) },
                    onOpenPlaylist = { id ->
                        selectedPlaylistId = id
                        navigate(Screen.Playlist)
                    },
                    onOpenExplore = { navigate(Screen.Explore) },
                    reducedMotion = homeReducedMotion,
                    dynamicBackground = homeDynamicBackground,
                    visibleSections = homeVisibleSections,
                    showDirectoryEntry = settingsValues["show_home_directory_entry"] != "false",
                )

                // 目录页（GridMap）：所有专辑 + 歌手铺成一张六边形墙，点卡压栈进集合。
                // 返回栈 = Home → Directory → Collection，故集合的 onExit 天然回到目录、目录再回首页。
                Screen.Directory -> DirectoryScreen(
                    descriptors = LocalCollections.allCollections(tracks),
                    loadCover = viewModel::loadCover,
                    onBack = ::back,
                    onOpenCollection = { descriptor ->
                        collectionNav.openRoot(descriptor, CollectionOrigin.DIRECTORY)
                        navigate(Screen.Collection)
                    },
                    tracks = tracks,
                    onPlaySelection = { list ->
                        viewModel.playQueue(list, 0)
                        navigateAfterPlay()
                    },
                    onEnqueueSelection = viewModel::enqueue,
                    onCreatePlaylist = { name, list ->
                        playlistViewModel.create(name) { id ->
                            playlistViewModel.addLocalTracks(id, list.map { it.id })
                        }
                    },
                    // 标题长按 = 命令面板（触摸端没有 Ctrl+K，与首页 / 集合页同一入口）。
                    onOpenCommands = { openPalette() },
                    // 底部共享播放条（与首页/集合同一个 HomePlayerBar）。
                    onOpenPlayer = { navigate(Screen.Player) },
                    onOpenAccount = { accountViewModel.openLogin(null) },
                    accountAvatarUrl = signedInAccount?.avatarUrl,
                    accountSignedIn = signedInAccount != null,
                )

                Screen.Collection -> CollectionSurfaceHost(
                    nav = collectionNav,
                    tracks = tracks,
                    loadCover = viewModel::loadCover,
                    onPlay = { list, startIndex ->
                        viewModel.playQueue(list, startIndex)
                        navigateAfterPlay()
                    },
                    onPlayShuffled = { list ->
                        viewModel.playQueue(list.shuffled(), 0)
                        navigateAfterPlay()
                    },
                    // 在线集合点一首：曲目不在本地曲库，换回平台歌走取流 → 落盘 → 播。
                    onPlayOnline = { song ->
                        viewModel.playOnline(song) { navigateAfterPlay() }
                    },
                    // 在线集合整单起播：把整张歌单交给播放器，切歌时引擎逐首懒解析。
                    onPlayOnlineQueue = { songs, index ->
                        viewModel.playOnlineQueue(songs, index)
                        navigateAfterPlay()
                    },
                    onEnqueueOnline = { songs -> viewModel.enqueueOnline(songs) },
                    onEnqueue = { list -> viewModel.enqueue(list) },
                    onExit = ::back,
                    currentTrackId = currentTrackId,
                    isPlaying = bravaisPlaying,
                    queueTrackIds = bravaisQueuedIds,
                    onTogglePlayback = viewModel::togglePlayback,
                    // 点歌单 = 在 bravais 这一套主题里翻到 collection 层（仍铺墙，−4°），不切 suite。
                    isBravais = isBravaisActive(activeSuite),
                    onOpenPlayer = { navigate(Screen.Player) },
                    // 网格主题右下角的账户键：与首页同一个入口，进集合页也不消失。
                    onOpenAccount = { accountViewModel.openLogin(null) },
                    accountAvatarUrl = signedInAccount?.avatarUrl,
                    accountSignedIn = signedInAccount != null,
                    // 集合页的命令入口：标题长按（触摸端的 Ctrl+K）。
                    onOpenCommands = { openPalette() },
                    reducedMotion = homeReducedMotion,
                    dynamicBackground = homeDynamicBackground,
                    reduceTransitionOverlay = reduceTransitionOverlay,
                )

                // 搜索由下方覆盖层单独画（见 searchMounted）：它盖住主界面，但主界面不卸载。
                Screen.Search -> Unit

                Screen.Player -> PlayerScreen(
                    onOpenCommands = { openPalette() },
                    onOpenSettings = { navigate(Screen.Settings) },
                    onOpenSearch = { searchQuery = ""; navigate(Screen.Search) },
                    onBack = ::back,
                    // 「歌曲墙」槽位：打开队列拼贴（契约 18 号 §4.6）。
                    onOpenWall = { navigate(Screen.Lattice) },
                    // 命令面板的调音台入口：请求置位 → Sheet 打开 → 回填消费。
                    openConsole = openConsole,
                    onConsoleOpened = { openConsole = false },
                )

                Screen.Lattice -> LatticeScreen(
                    onBack = ::back,
                    onOpenPlayer = { navigate(Screen.Player) },
                    onGoHome = { navigate(Screen.Home) },
                )

                // 调音页已并入播放页的调音台 Sheet（契约 06 附决策）：这个路由只保留槽位，
                // 不删枚举是因为 backStack 存的是 ordinal，删中间项会让旧快照错位。
                Screen.Tone -> Unit

                // 设置由下方覆盖层单独画（见 settingsOpen），这里不占位。
                Screen.Settings -> Unit

                Screen.Ponder -> PonderLibraryScreen(
                    onBack = ::back,
                    onStart = { targetId ->
                        // 先退回上一屏再开始：教程覆盖层要框住真实界面，停在目录上只会框住列表。
                        back()
                        ponderViewModel.start(targetId)
                    },
                )

                // 探索：皮肤不切换。墙面用墙（分区 = 缝上页签），网格用横向卡片流。
                Screen.Explore -> {
                    val openCollection: (String, String, String) -> Unit = { providerId, playlistId, name ->
                        collectionNav.openRoot(
                            LocalCollections.fromHomeCard(
                                HomeCard(
                                    id = "online:$providerId:$playlistId",
                                    name = name,
                                    type = HomeCardType.ONLINE_PLAYLIST,
                                    trackIds = emptyList<String>(),
                                    trackCount = 0,
                                    providerId = providerId,
                                ),
                            ),
                            CollectionOrigin.HOME,
                        )
                        navigate(Screen.Collection)
                    }
                    if (isBravaisActive(activeSuite)) {
                        BravaisExploreScreen(
                            onBack = ::back,
                            onOpenCollection = openCollection,
                            onPlaySongs = { songs, index -> viewModel.playOnlineQueue(songs, index) },
                            onOpenPlayer = { navigate(Screen.Player) },
                            onEnqueueSongs = { songs -> viewModel.enqueueOnline(songs) },
                            currentTrackId = currentTrackId,
                            isPlaying = bravaisPlaying,
                            queueTrackIds = bravaisQueuedIds,
                            onTogglePlayback = viewModel::togglePlayback,
                            loadCover = viewModel::loadCover,
                            reducedMotion = homeReducedMotion,
                            dynamicBackground = homeDynamicBackground,
                            reduceTransitionOverlay = reduceTransitionOverlay,
                        )
                    } else {
                        ExploreScreen(
                            onBack = ::back,
                            onOpenCollection = openCollection,
                            onPlaySongs = { songs, index -> viewModel.playOnlineQueue(songs, index) },
                            onOpenPlayer = { navigate(Screen.Player) },
                            onOpenLogin = { accountViewModel.openLogin(null) },
                            // 底部共享播放条的账户钮与首页/集合同源：传同一份登录态/头像。
                            onOpenAccount = { accountViewModel.openLogin(null) },
                            accountAvatarUrl = signedInAccount?.avatarUrl,
                            accountSignedIn = signedInAccount != null,
                        )
                    }
                }

                // 歌单：墙面进详情是墙；网格进六边形歌单墙（GridPlaylistScreen，复用同一份 PlaylistViewModel/墙/弹窗）。
                Screen.Playlist -> {
                    val id = selectedPlaylistId
                    if (id != null) {
                        if (isBravaisActive(activeSuite)) {
                            BravaisPlaylistScreen(
                                playlistId = id,
                                tracks = tracks,
                                loadCover = viewModel::loadCover,
                                onBack = ::back,
                                onPlay = { list, index ->
                                    viewModel.playQueue(list, index)
                                    navigateAfterPlay()
                                },
                                onOpenPlayer = { navigate(Screen.Player) },
                                onEnqueue = viewModel::enqueue,
                                currentTrackId = currentTrackId,
                                isPlaying = bravaisPlaying,
                                queueTrackIds = bravaisQueuedIds,
                                onTogglePlayback = viewModel::togglePlayback,
                                reducedMotion = homeReducedMotion,
                                dynamicBackground = homeDynamicBackground,
                                reduceTransitionOverlay = reduceTransitionOverlay,
                            )
                        } else {
                            GridPlaylistScreen(
                                playlistId = id,
                                tracks = tracks,
                                loadCover = viewModel::loadCover,
                                onBack = ::back,
                                onPlay = { list, index ->
                                    viewModel.playQueue(list, index)
                                    navigateAfterPlay()
                                },
                                onEnqueue = viewModel::enqueue,
                                onOpenPlayer = { navigate(Screen.Player) },
                                currentTrackId = currentTrackId,
                                isPlaying = bravaisPlaying,
                                onTogglePlayback = viewModel::togglePlayback,
                                onOpenCommands = { openPalette() },
                                onOpenAccount = { accountViewModel.openLogin(null) },
                                accountAvatarUrl = signedInAccount?.avatarUrl,
                                accountSignedIn = signedInAccount != null,
                            )
                        }
                    }
                }
            }
            }
            // 两个固定调用点交替承载主屏与交接屏；用 zIndex 保证离开侧在下、进来侧在上，
            // 而 composition 位置永不变动（避免切换时闪一帧或队列拼贴重新排布）。
            val incomingLayer = handoffActive && !primaryIsA
            val incomingLayerB = handoffActive && primaryIsA
            val screenA = layerA
            if (screenA != null) {
                CompositionLocalProvider(LocalBravaisHandoffIncoming provides incomingLayer) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .zIndex(if (incomingLayer) 1f else 0f),
                    ) {
                        baseContent(screenA)
                    }
                }
            }
            val screenB = layerB
            if (screenB != null) {
                CompositionLocalProvider(LocalBravaisHandoffIncoming provides incomingLayerB) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .zIndex(if (incomingLayerB) 1f else 0f),
                    ) {
                        baseContent(screenB)
                    }
                }
            }
            if (handoffActive) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .zIndex(2f)
                        .clickable(
                            enabled = true,
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) {},
                )
            }
            // 搜索覆盖层（契约 12 §2.3）：盖在主界面之上，主界面保持挂载 —— 关掉搜索时
            // 首页 / 集合页 / 播放页都停在离开时的位置，不重新初始化。
            // 搜索自己也有一个保存槽：从搜索结果进歌手页再返回，滚动位置与页签原样恢复
            // （sonnet 的搜索层在集合打开时仍挂载，本端用保存槽达到同样的返回体验）。
            // 账户状态在搜索页之前读：S7/L4 的「登录已过期」角标与重登提示要用它。
            if (searchMounted) {
                searchStates.SaveableStateProvider("search") {
                    SearchScreen(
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
                        // 搜索结果点歌手名 → 打开歌手页（origin=SEARCH：返回时回到搜索，不丢关键词）。
                        onOpenArtist = { track ->
                            collectionNav.openRoot(LocalCollections.artistOf(track, tracks), CollectionOrigin.SEARCH)
                            navigate(Screen.Collection)
                        },
                        preparingTitle = preparingOnline?.name,
                        onlineError = onlineError,
                        expiredProviderIds = if (accountState.navidrome.authExpired) setOf("navidrome") else emptySet(),
                        onRelogin = { accountViewModel.openLogin(null) },
                        onEnqueue = { viewModel.enqueue(listOf(it)) },
                        onSaveToPlaylist = { playlistAddTarget = PlaylistAddTarget.Local(it) },
                        onSaveOnlineToPlaylist = { playlistAddTarget = PlaylistAddTarget.Online(it) },
                        onCollect = { scratchpadHost.collect(listOf(it), ScratchpadStrings.originSearch) },
                    )
                }
            }

            // 搜索结果的「加入歌单」：弹在搜索层之上，选完即写回 Folia 歌单（Room）。
            playlistAddTarget?.let { target ->
                PlaylistPickerDialog(
                    title = target.title,
                    playlists = playlists,
                    onAdd = { playlistId ->
                        playlistViewModel.add(playlistId, target)
                        playlistAddTarget = null
                    },
                    onCreate = { name ->
                        playlistViewModel.create(name) { id -> playlistViewModel.add(id, target) }
                        playlistAddTarget = null
                    },
                    onDismiss = { playlistAddTarget = null },
                )
            }

            PerfDiagnosticsOverlay(enabled = settingsValues["perf_diagnostics"] == "true")
            if (settingsOpen) {
                SettingsScreen(
                    viewModel = themeViewModel,
                    onBack = ::back,
                    onOpenThemePark = { themeParkOpen = true },
                )
            }
            if (themeParkOpen) {
                ThemeParkScreen(
                    viewModel = themeViewModel,
                    onDismiss = { themeParkOpen = false },
                )
            }
            if (paletteOpen) {
                CommandPalette(
                    entries = commands,
                    onDismiss = { paletteOpen = false },
                )
            }
            MorphFlightOverlay(
                controller = morph,
                loadCover = { albumId, size -> viewModel.loadCover(albumId, size) },
            )
            // 登录窗口挂在导航根上（sonnet 的 LoginHost 就是这样）：换页面不卸载，正在进行的登录不中断。
            if (accountState.login.providerId != null) {
                LoginWindow(accountViewModel = accountViewModel)
            }

            // 速记簿：全局非模态面板 / 展开整页 / 左缘热区 / 标签浮层（盖在页面之上，模态窗口之下）。
            ScratchpadHostOverlay(
                host = scratchpadHost,
                player = viewModel,
                playlistViewModel = playlistViewModel,
                playlists = playlists,
                covered = scratchpadCovered,
                showHandle = settingsValues["scratchpad_show_handle"] != "false",
                handleStyle = settingsValues["scratchpad_handle_style"] ?: "strip",
                handlePosition = (settingsValues["scratchpad_handle_position"]?.toFloatOrNull() ?: 0.5f).coerceIn(0f, 1f),
                onSetting = { key, value -> settingsViewModel.set(key, value) },
            )
            // 启动时的更新提示（对照 sonnet `useStartupUpdatePrompt`）：挂在导航根上，换页不重置计时。
            UpdatePromptHost()
            // 封面飞行画在最上层：不拦截指针，落地后自动撤掉。
            BravaisCoverFlightOverlay(coverFlight)
        }
        }
        }
        }
    }
}

/**
 * 面板页签命令（六个页签各一条）。
 *
 * 只列 [available] 里真有的：`NAVI` 未登录时不可见，命令面板就不该出现「切换到在线页」。
 * 返回数组是为了在命令目录里用 `*` 展开到 `listOfNotNull`，不用把六条写死六遍。
 */
private fun panelTabEntries(
    attached: Boolean,
    available: Set<PanelAction>,
    currentLabel: String,
    surface: PageSurfaceScope<PanelAction>,
): Array<CommandEntry> {
    if (!attached) return emptyArray()
    return PANEL_TABS.mapNotNull { (action, label, aliases) ->
        if (action !in available) {
            null
        } else {
            CommandEntry(
                AppCommand(action.id, "切换到$label", "面板", "播放页面板 · 当前$currentLabel", aliases),
                { surface.run(action) },
            )
        }
    }.toTypedArray()
}

/** 页签顺序与面板页签栏一致（封面 / 歌词 / 在线 / 控制 / 播放列表 / 音质）。 */
private val PANEL_TABS: List<Triple<PanelAction, String, List<String>>> = listOf(
    Triple(PanelAction.TAB_COVER, "封面", listOf("cover", "封面")),
    Triple(PanelAction.TAB_LYRICS, "歌词", listOf("lyrics", "lyric", "歌词")),
    Triple(PanelAction.TAB_NAVI, "在线", listOf("navi", "navidrome", "在线", "服务器")),
    Triple(PanelAction.TAB_CONTROLS, "控制", listOf("controls", "控制", "音量")),
    Triple(PanelAction.TAB_QUEUE, "播放列表", listOf("queue", "playlist", "播放列表", "队列")),
    Triple(PanelAction.TAB_ACCOUNT, "音质", listOf("account", "音质", "账户", "登录")),
)

/** 墙面灯光偏好键（sonnet `LATTICE_LIGHTS_ON_KEY`，默认开）。 */
private const val WALL_LIGHTS_KEY = "lattice_lights_on"

/**
 * 性能诊断浮层（设置 `perf_diagnostics`）：实时 FPS 与进程内存。
 *
 * FPS 用帧时钟的 `withFrameNanos` 计数（每 1000ms 汇总一次），和全局帧率闸门走同一个时钟，
 * 开启「限制全局动效帧率」时读数会真实落到上限；内存取 Runtime 的已用 / 上限堆。
 * 关闭开关时整个组合退出，不留协程与浮层。
 */
@Composable
private fun PerfDiagnosticsOverlay(enabled: Boolean) {
    if (!enabled) return
    var fps by remember { mutableIntStateOf(0) }
    var heapMb by remember { mutableIntStateOf(0) }
    var maxHeapMb by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            val start = System.nanoTime()
            var frames = 0
            while (System.nanoTime() - start < 1_000_000_000L) {
                withFrameNanos { frames++ }
            }
            fps = frames
            val runtime = Runtime.getRuntime()
            heapMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)).toInt()
            maxHeapMb = (runtime.maxMemory() / (1024 * 1024)).toInt()
        }
    }
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 8.dp, end = 8.dp),
        contentAlignment = Alignment.TopEnd,
    ) {
        Text(
            text = "$fps FPS · $heapMb/$maxHeapMb MB",
            color = colors.primary,
            fontSize = FoliaType.tag,
            lineHeight = FoliaType.tagLineHeight,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(colors.window.copy(alpha = 0.85f))
                .border(1.dp, colors.line2, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
