package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.LibraryWallSeamDirection
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.player.ui.feature.bravais.BravaisCardKind
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisHomeGroup
import dev.folia.player.ui.feature.bravais.BravaisHomeSection
import dev.folia.player.ui.feature.bravais.BravaisHomeShortcut
import dev.folia.player.ui.feature.bravais.BravaisHomeSurface
import dev.folia.player.ui.feature.bravais.BravaisHomeTool
import dev.folia.player.ui.feature.bravais.BravaisMenuItem
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.LocalFoliaColors
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 界面出图（视觉校对用，不参与产品逻辑）。
 *
 * 这台机器没有 KVM，跑不了 Android 模拟器；改用 Robolectric 的原生图形后端在 JVM 上
 * 真实栅格化 Compose 画面，按手机档位（393×852dp）出 PNG，用来核对「按钮有没有被挤掉 /
 * 竖排文字有没有断行 / 材质层次对不对」这类肉眼才能发现的问题。
 *
 * 注意：画面里有常驻动画（墙的呼吸 / 封面转圈），`waitForIdle` 永远等不到空闲，
 * 所以这里不用 `captureToImage`，直接把 decorView 画进 Bitmap。
 *
 * 产物：app/build/screenshots 下的 PNG。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class HomeSurfaceScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun render(name: String, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent(content)
        // 手动推几帧：让首帧组合 / 测量 / 布局都落地。
        // 高度/淡入都是动画：推到 1s 之后再截，否则量到的是动画中间态（展开态会少一截）。
        compose.mainClock.advanceTimeBy(1000)

        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(
            view.width.coerceAtLeast(1),
            view.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        view.draw(Canvas(bitmap))
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun sampleRadioCards(): List<BravaisCardUi> = buildList {
        listOf("网易云音乐" to "netease", "酷狗音乐" to "kugou", "QQ 音乐" to "qq").forEach { (label, id) ->
            add(
                BravaisCardUi(
                    id = "fm:$id",
                    name = "私人 FM",
                    subtitle = "$label · 一直播下去",
                    tag = "私人 FM",
                    coverAlbumId = -1,
                    trackCount = 0,
                    kind = BravaisCardKind.ONLINE,
                    special = true,
                ),
            )
            add(
                BravaisCardUi(
                    id = "daily:$id",
                    name = "每日推荐",
                    subtitle = "$label · 今天为你挑的",
                    tag = "每日推荐",
                    coverAlbumId = -1,
                    trackCount = 0,
                    kind = BravaisCardKind.ONLINE,
                    special = true,
                ),
            )
        }
        repeat(6) { i ->
            add(
                BravaisCardUi(
                    id = "online:netease:pl$i",
                    name = "推荐歌单 ${i + 1}",
                    subtitle = "网易云音乐 · ${20 + i * 7} 首",
                    tag = "在线",
                    coverAlbumId = -1,
                    trackCount = 20 + i * 7,
                    kind = BravaisCardKind.ONLINE,
                ),
            )
        }
    }

    private fun sampleFoliaCards(): List<BravaisCardUi> = List(9) { i ->
        BravaisCardUi(
            id = "pl-$i",
            name = listOf("深夜书桌", "雨天爵士", "旧唱片", "清晨咖啡", "公路电影", "练习曲")[i % 6] + " ${i + 1}",
            subtitle = "${12 + i * 3} 首",
            tag = "歌单",
            coverAlbumId = -1,
            trackCount = 12 + i * 3,
            kind = BravaisCardKind.PLAYLIST,
        )
    }

    private fun sampleOnlineCards(): List<BravaisCardUi> = List(6) { i ->
        BravaisCardUi(
            id = "online:netease:lib$i",
            name = "我的歌单 ${i + 1}",
            subtitle = "网易云音乐 · ${11 + i * 4} 首",
            tag = "在线",
            coverAlbumId = -1,
            trackCount = 11 + i * 4,
            kind = BravaisCardKind.ONLINE,
        )
    }

    private fun sampleAlbumCards(): List<BravaisCardUi> = List(9) { i ->
        BravaisCardUi(
            id = "al-$i",
            name = "专辑 ${i + 1}",
            subtitle = "某位乐手",
            tag = "专辑",
            coverAlbumId = (i + 1).toLong(),
            trackCount = 10,
            kind = BravaisCardKind.ALBUM,
            artists = listOf("某位乐手"),
            album = "专辑 ${i + 1}",
        )
    }

    private fun sampleArtistCards(): List<BravaisCardUi> = List(6) { i ->
        BravaisCardUi(
            id = "ar-$i",
            name = "歌手 ${i + 1}",
            subtitle = "${3 + i % 4} 张专辑",
            tag = "歌手",
            coverAlbumId = -1,
            trackCount = 12,
            kind = BravaisCardKind.ARTIST,
        )
    }

    private fun sampleGroups(): List<BravaisHomeGroup> = listOf(
        BravaisHomeGroup(
            key = "folia",
            label = "Folia",
            short = "F",
            cards = mapOf("folia" to sampleFoliaCards()),
            pageTools = listOf(
                BravaisHomeTool("home-folia-new-playlist", "新建歌单", FoliaIcons.PlaylistAdd, onClick = {}),
                BravaisHomeTool("home-folia-import-playlist", "导入歌单", FoliaIcons.QueueMusic, onClick = {}),
            ),
            menu = listOf(
                BravaisMenuItem(id = "home-folia-refresh", label = "刷新", icon = FoliaIcons.Refresh, onClick = {}),
            ),
        ),
        BravaisHomeGroup(
            key = "online",
            label = "在线",
            short = "在",
            sections = listOf(
                BravaisHomeSection("playlist", "歌单", "歌"),
                BravaisHomeSection("radio", "推荐", "推"),
            ),
            cards = mapOf(
                "playlist" to sampleOnlineCards(),
                "radio" to sampleRadioCards(),
            ),
            shortcuts = listOf(
                BravaisHomeShortcut("personal-fm", "私人 FM", "私人FM", FoliaIcons.Radio, onClick = {}),
                BravaisHomeShortcut("daily", "每日推荐", "每日推荐", FoliaIcons.CalendarPlus, onClick = {}),
                BravaisHomeShortcut("explore", "探索", "探索", FoliaIcons.Compass, onClick = {}),
            ),
            pageTools = listOf(
                BravaisHomeTool("online-refresh", "刷新", FoliaIcons.Refresh, onClick = {}),
            ),
        ),
        BravaisHomeGroup(
            key = "local",
            label = "本地",
            short = "本",
            sections = listOf(
                BravaisHomeSection("folders", "文件夹", "文"),
                BravaisHomeSection("albums", "专辑", "专"),
                BravaisHomeSection("artists", "歌手", "歌"),
            ),
            cards = mapOf(
                "folders" to emptyList(),
                "albums" to sampleAlbumCards(),
                "artists" to sampleArtistCards(),
            ),
            shortcuts = listOf(
                BravaisHomeShortcut("all-songs", "全部歌曲", "全部歌曲", FoliaIcons.LibraryMusic, onClick = {}),
            ),
            pageTools = listOf(
                BravaisHomeTool("local-directory", "目录", FoliaIcons.FolderTree, onClick = {}),
                BravaisHomeTool("local-refresh", "刷新", FoliaIcons.Refresh, onClick = {}),
            ),
        ),
    )

    private fun renderHome(
        name: String,
        look: LibraryWallLookState,
        initialGroupKey: String,
        initialSectionKey: String,
    ) {
        render(name) {
            CompositionLocalProvider(
                LocalFoliaColors provides FoliaColors.from(DomainFoliaTheme.MIDNIGHT),
            ) {
                Box(Modifier.fillMaxSize().background(Color(0xFF101014))) {
                    BravaisHomeSurface(
                        groups = sampleGroups(),
                        wallLook = look,
                        loadCover = { _, _ -> null },
                        onSelectCard = {},
                        onOpenSearch = {},
                        onOpenSettings = {},
                        onOpenPlayer = {},
                        onOpenLogin = {},
                        onOpenQueue = {},
                        onOpenCommands = {},
                        initialGroupKey = initialGroupKey,
                        initialSectionKey = initialSectionKey,
                    )
                }
            }
        }
    }

    /** 手机竖屏默认：方向 auto → 横条 + 书脊（393×852，高 52）。 */
    @Test
    fun bravaisHomePhone() {
        renderHome(
            name = "bravais-home-phone",
            look = LibraryWallLookState(look = LibraryWallLook.SOLID),
            initialGroupKey = "online",
            initialSectionKey = "radio",
        )
    }

    /** 手机横屏（852×393）：AUTO 切成竖缝，宽度 < 900 → 竖书脊 64dp；验证横屏下工具/定位/返回与竖缝不互相压住。 */
    @Test
    @Config(qualifiers = "w852dp-h393dp-xxhdpi")
    fun bravaisHomePhoneLandscape() {
        renderHome(
            name = "bravais-home-phone-landscape",
            look = LibraryWallLookState(look = LibraryWallLook.SOLID),
            initialGroupKey = "local",
            initialSectionKey = "albums",
        )
    }

    /** 手机竖屏 + 方向强制竖向 → 竖书脊（64dp）；本地专辑墙。 */
    @Test
    fun bravaisHomePhoneVertical() {
        renderHome(
            name = "bravais-home-phone-vertical",
            look = LibraryWallLookState(
                look = LibraryWallLook.SOLID,
                seamDirection = LibraryWallSeamDirection.VERTICAL,
            ),
            initialGroupKey = "local",
            initialSectionKey = "albums",
        )
    }

    /** 宽视口（横屏 1600×1200）：竖缝 + 首页宽信息条（272dp 书背 + 目录页）。 */
    @Test
    @Config(qualifiers = "w1600dp-h1200dp-xxhdpi")
    fun bravaisHomeWide() {
        renderHome(
            name = "bravais-home-wide",
            look = LibraryWallLookState(look = LibraryWallLook.SOLID),
            initialGroupKey = "online",
            initialSectionKey = "radio",
        )
    }

    /** 宽视口 + 关掉首页宽信息条 → 120dp 窄缝完整形态（方向强竖向；在线歌单页）。 */
    @Test
    @Config(qualifiers = "w900dp-h1200dp-xxhdpi")
    fun bravaisHomeNarrowFull() {
        renderHome(
            name = "bravais-home-narrow-full",
            look = LibraryWallLookState(
                look = LibraryWallLook.SOLID,
                seamDirection = LibraryWallSeamDirection.VERTICAL,
                homeWideSeam = false,
            ),
            initialGroupKey = "online",
            initialSectionKey = "playlist",
        )
    }
}
