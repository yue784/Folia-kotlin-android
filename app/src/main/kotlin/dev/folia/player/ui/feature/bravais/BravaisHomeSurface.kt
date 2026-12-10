package dev.folia.player.ui.feature.bravais

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSeamVariant
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 一级页签（sonnet `homeSources.ts:123-131` 的装配顺序）。
 * [glyph] 是「一个字」短形（bravaisSeamTabLabels.abbreviateSeamTabLabel 的中文结果）：
 * 歌单 / 推荐 / 专辑 / 本地 / Navidrome / 云盘 / 探索 → 歌 / 推 / 专 / 本 / N / 云 / 探。
 *
 * 顺序按 sonnet 的 tabs 装配表排（playlist → radio → albums → local → navidrome → cloud → explore），
 * 不再是之前那套「本地/专辑」插在前面的顺序——书脊上竖排单字读起来要和 sonnet 一致。
 * 注意：sonnet 的 `radio` 页签文案是「推荐」（`home.radioTab`），不是「电台」。
 */
enum class BravaisViewTab(val key: String, val label: String, val glyph: String) {
    PLAYLIST("playlist", "歌单", "歌"),
    RADIO("radio", "推荐", "推"),
    ALBUMS("albums", "专辑", "专"),
    LOCAL("local", "本地", "本"),
    NAVIDROME("navidrome", "Navidrome", "N"),
    CLOUD("cloud", "云盘", "云"),
    EXPLORE("explore", "探索", "探"),
}

/** 二级切换（`local` 页签下的本地四行：文件夹 / 专辑 / 歌手 / 歌单）。 */
enum class BravaisSection(val key: String, val label: String) {
    FOLDERS("folders", "文件夹"),
    ALBUMS("albums", "专辑"),
    ARTISTS("artists", "歌手"),
    PLAYLISTS("playlists", "歌单"),
}

/** bravais 卡片的 UI 模型（feature 不依赖 state 层类型，契约 03 号 §4）。 */
data class BravaisCardUi(
    val id: String,
    val name: String,
    val subtitle: String,
    val tag: String,
    val coverAlbumId: Long,
    /** 在线集合的远端封面（本地为空，走 [coverAlbumId]）。 */
    val coverUrl: String? = null,
    val trackCount: Int,
    /** 曲目卡（集合页里的歌）：单击就地展开，再点播放；集合卡（歌单/专辑）单击进层。 */
    val isTrack: Boolean = false,
)

/** 播放条是浮层：缝的底部工具列给它让位（约胶囊高 + 上下外边距）。 */
private val PlayerClearance = 88.dp

/**
 * Bravais 首页 surface：一面墙（[BravaisStage]）+ 墙正中间裂开的缝（[BravaisSeam]）。
 *
 * 与 grid 首页**并列**：这套 surface 自己画墙、自己排磁贴、自己导航；
 * 两者唯一共享的是底部播放条（在 HomeScreen 里统一叠加）。
 *
 * 页签是 7 个一级页签（playlist / local / albums / navidrome / radio / cloud / explore）；
 * `local` 下再挂 4 个二级切换（文件夹 / 专辑 / 歌手 / 歌单）。
 */
@Composable
fun BravaisHomeSurface(
    cardsBySection: Map<BravaisSection, List<BravaisCardUi>>,
    /** 「推荐」页签：各平台的私人 FM / 每日推荐 / 推荐歌单。 */
    radioCards: List<BravaisCardUi> = emptyList(),
    /** 打开时停在哪个页签（默认歌单；出图 / 深链用）。 */
    initialTab: BravaisViewTab = BravaisViewTab.PLAYLIST,
    wallLook: LibraryWallLookState,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onSelectCard: (BravaisCardUi) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlayer: () -> Unit,
    /** 登录 / 账户（侧栏底部工具列的人形图标）。 */
    onOpenLogin: () -> Unit = {},
    /** 「⋯」更多：打开命令面板（sonnet「⋯」菜单的等价物，含目录 / 扫描 / 播放页 / 设置等真实动作）。 */
    onOpenCommands: () -> Unit = {},
    /** 「播放队列」：进 Lattice（sonnet 工具格 `queue` 的同一去向）。 */
    onOpenQueue: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** 当前播放曲目所属专辑（-1 / null = 没有在播）：用来给对应磁贴勾「正在播放」描边。 */
    nowPlayingAlbumId: Long? = null,
    /** 「降低拼贴动态」：影响墙的翻牌 / 缝开合 / 倾斜。 */
    reducedMotion: Boolean = dev.folia.player.ui.theme.LocalReducedMotion.current,
    /** 「禁用首页动态背景」：关掉时整层不倾斜。 */
    dynamicBackground: Boolean = true,
) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var section by rememberSaveable { mutableStateOf(BravaisSection.FOLDERS) }
    // -1 = 跟随视口默认（窄屏书脊 / 宽屏完整信息条）；其它值是用户手动展开 / 收起的档位。
    var levelOverride by rememberSaveable { mutableStateOf(-1) }

    // 一级页签 → 墙内容：本地只有歌单 / 专辑 / 文件夹 / 歌手，其余页签空墙（提示）。
    val cards = when (tab) {
        BravaisViewTab.PLAYLIST -> cardsBySection[BravaisSection.PLAYLISTS].orEmpty()
        BravaisViewTab.RADIO -> radioCards
        BravaisViewTab.LOCAL -> cardsBySection[section].orEmpty()
        BravaisViewTab.ALBUMS -> cardsBySection[BravaisSection.ALBUMS].orEmpty()
        else -> emptyList()
    }
    val density = LocalDensity.current.density
    // 当前播放对应的墙卡：按封面专辑 id 对齐（曲目卡的 coverAlbumId 就是专辑 id）。
    val currentCardId = cards.firstOrNull {
        nowPlayingAlbumId != null && it.coverAlbumId >= 0 && it.coverAlbumId == nowPlayingAlbumId
    }?.id

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val widthDp = constraints.maxWidth / density
        val autoLevel = BravaisSeamSpec.defaultLevel(widthDp)
        val level = if (levelOverride < 0) autoLevel else BravaisSeamLevel.entries[levelOverride]

        BravaisStage(
            items = cards,
            look = wallLook,
            loadCover = loadCover,
            onSelectItem = onSelectCard,
            surface = BravaisSurface.HOME,
            seamLevel = level,
            modifier = Modifier.fillMaxSize(),
            seamLabel = tab.label,
            currentCardId = currentCardId,
            reducedMotion = reducedMotion,
            dynamicBackground = dynamicBackground,
            seam = {
                BravaisSeam(
                    model = BravaisSeamModel(
                        variant = BravaisSeamSpec.variant(BravaisSurface.HOME, level),
                        // short 是一字短形：书脊放不下全名时用它（源码 bravaisSeamTabLabels）。
                        tabs = BravaisViewTab.entries.map {
                            BravaisSeamTab(key = it.key, label = it.label, short = it.glyph)
                        },
                        selectedTabKey = tab.key,
                        sections = if (tab == BravaisViewTab.LOCAL) {
                            BravaisSection.entries.map { BravaisSeamTab(key = it.key, label = it.label) }
                        } else {
                            emptyList()
                        },
                        selectedSectionKey = section.key,
                    ),
                    actions = BravaisSeamActions(
                        // 窄屏默认书脊：点一下展开；再点收起（回到视口默认）。
                        onToggleLevel = {
                            levelOverride = when (level) {
                                BravaisSeamLevel.FULL -> BravaisSeamLevel.SPINE.ordinal
                                else -> BravaisSeamLevel.FULL.ordinal
                            }
                        },
                        onSelectTab = { key ->
                            BravaisViewTab.entries.firstOrNull { it.key == key }?.let { tab = it }
                        },
                        onSelectSection = { key ->
                            BravaisSection.entries.firstOrNull { it.key == key }?.let { section = it }
                        },
                        onSearch = onOpenSearch,
                        onSettings = onOpenSettings,
                        onOpenPlayer = onOpenPlayer,
                        onAccount = onOpenLogin,
                        // 「⋯」打开命令面板，不再错接到设置。命令面板里已有目录 / 重新扫描 /
                        // 打开播放页 / 设置等真实条目，与 sonnet「⋯」菜单是同一类动作清单。
                        onMore = onOpenCommands,
                        onQueue = onOpenQueue,
                    ),
                    compact = level == BravaisSeamLevel.SPINE,
                    bottomInset = PlayerClearance,
                    seeThrough = wallLook.look != LibraryWallLook.SOLID,
                    seamClear = wallLook.seamClear,
                    // 换页签 / 换二级 / 换档 = 换一屏内容：整块翻一次（契约 18 号 §4.2 D4）。
                    contentKey = "${tab.key}/${section.key}/${level.name}",
                )
            },
        )

        if (cards.isEmpty()) {
            // 空墙说明（BravaisWallHint）：缝两侧较宽的一边，等宽取右边（bravaisFrame.wallHintSpan）。
            val seamW = BravaisSeamSpec.openWidth(BravaisSurface.HOME, level, widthDp)
            EmptyWallHint(
                tab = tab,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = (widthDp / 2f + seamW / 2f + FoliaSpacing.sm.value).dp,
                    ),
            )
        }
    }
}

/** 空墙说明（BravaisWallHint）：只在没有内容时出现，位置与 sonnet 一致——居中，不挡住缝。 */
@Composable
private fun EmptyWallHint(tab: BravaisViewTab, modifier: Modifier = Modifier) {
    val colors = FoliaTheme.colors
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "${tab.label} · 0 个",
                color = colors.textTertiary,
                fontSize = FoliaType.hint,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(FoliaSpacing.sm))
            Text(
                text = "这里还没有内容",
                color = colors.primary.copy(alpha = 0.4f),
                fontSize = FoliaType.row,
            )
        }
    }
}
