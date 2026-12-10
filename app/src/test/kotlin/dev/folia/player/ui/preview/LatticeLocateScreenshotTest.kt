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
import dev.folia.domain.model.BravaisLayoutStyle
import dev.folia.domain.model.BravaisScalePolicy
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisStage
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
 * 队列拼贴（歌词墙）进墙时的定位出图。
 *
 * 核对点：`autoExpandCardId` 指向队列中第 8 首时，镜头应当已经挪到那张卡、
 * 并且它就地把整块让位展开——而不是停在原点只露出一角墙。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class LatticeLocateScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun render(name: String, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent(content)
        compose.mainClock.advanceTimeBy(1200)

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

    private fun queue(count: Int): List<BravaisCardUi> = List(count) { i ->
        BravaisCardUi(
            id = "t$i",
            name = "队列第 ${i + 1} 首",
            subtitle = "某位乐手",
            tag = "%02d".format(i + 1),
            coverAlbumId = -1,
            trackCount = 1,
            isTrack = true,
        )
    }

    @Test
    fun latticeLocatePhone() {
        val items = queue(18)
        render("lattice-locate-phone") {
            CompositionLocalProvider(
                LocalFoliaColors provides FoliaColors.from(DomainFoliaTheme.MIDNIGHT),
            ) {
                Box(Modifier.fillMaxSize().background(Color(0xFF101014))) {
                    BravaisStage(
                        items = items,
                        look = LibraryWallLookState(look = LibraryWallLook.SOLID),
                        loadCover = { _, _ -> null },
                        onSelectItem = {},
                        surface = BravaisSurface.COLLECTION,
                        seamLevel = BravaisSeamLevel.HIDDEN,
                        scalePolicy = BravaisScalePolicy.LATTICE,
                        layoutStyle = BravaisLayoutStyle.SCATTER,
                        modifier = Modifier.fillMaxSize(),
                        currentCardId = "t7",
                        reducedMotion = true,
                        dynamicBackground = false,
                        autoExpandCardId = "t7",
                        followPlayingSong = true,
                        seam = {},
                    )
                }
            }
        }
    }

    /** 关掉「切歌自动聚焦」后：不摆相机、不展开，停在墙的初始位置。 */
    @Test
    fun latticeNoFollowPhone() {
        val items = queue(18)
        render("lattice-no-follow-phone") {
            CompositionLocalProvider(
                LocalFoliaColors provides FoliaColors.from(DomainFoliaTheme.MIDNIGHT),
            ) {
                Box(Modifier.fillMaxSize().background(Color(0xFF101014))) {
                    BravaisStage(
                        items = items,
                        look = LibraryWallLookState(look = LibraryWallLook.SOLID),
                        loadCover = { _, _ -> null },
                        onSelectItem = {},
                        surface = BravaisSurface.COLLECTION,
                        seamLevel = BravaisSeamLevel.HIDDEN,
                        scalePolicy = BravaisScalePolicy.LATTICE,
                        layoutStyle = BravaisLayoutStyle.SCATTER,
                        modifier = Modifier.fillMaxSize(),
                        currentCardId = "t7",
                        reducedMotion = true,
                        dynamicBackground = false,
                        autoExpandCardId = "t7",
                        followPlayingSong = false,
                        seam = {},
                    )
                }
            }
        }
    }
}
