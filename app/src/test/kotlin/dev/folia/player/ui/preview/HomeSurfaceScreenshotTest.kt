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
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisHomeSurface
import dev.folia.player.ui.feature.bravais.BravaisSection
import dev.folia.player.ui.feature.bravais.BravaisViewTab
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
                ),
            )
        }
    }

    private fun sampleCards(): Map<BravaisSection, List<BravaisCardUi>> = mapOf(
        BravaisSection.PLAYLISTS to List(9) { i ->
            BravaisCardUi(
                id = "pl-$i",
                name = listOf("深夜书桌", "雨天爵士", "旧唱片", "清晨咖啡", "公路电影", "练习曲")[i % 6] + " ${i + 1}",
                subtitle = "${12 + i * 3} 首",
                tag = "歌单",
                coverAlbumId = -1,
                trackCount = 12 + i * 3,
            )
        },
        BravaisSection.ALBUMS to List(9) { i ->
            BravaisCardUi(
                id = "al-$i",
                name = "专辑 ${i + 1}",
                subtitle = "某位乐手",
                tag = "专辑",
                coverAlbumId = (i + 1).toLong(),
                trackCount = 10,
            )
        },
        BravaisSection.FOLDERS to emptyList(),
        BravaisSection.ARTISTS to emptyList(),
    )

    @Test
    fun bravaisHomePhone() {
        render("bravais-home-phone") {
            CompositionLocalProvider(
                LocalFoliaColors provides FoliaColors.from(DomainFoliaTheme.MIDNIGHT),
            ) {
                Box(Modifier.fillMaxSize().background(Color(0xFF101014))) {
                    BravaisHomeSurface(
                        cardsBySection = sampleCards(),
                        radioCards = sampleRadioCards(),
                        wallLook = LibraryWallLookState(look = LibraryWallLook.SOLID),
                        loadCover = { _, _ -> null },
                        onSelectCard = {},
                        onOpenSearch = {},
                        onOpenSettings = {},
                        onOpenPlayer = {},
                        initialTab = BravaisViewTab.RADIO,
                    )
                }
            }
        }
    }
}
