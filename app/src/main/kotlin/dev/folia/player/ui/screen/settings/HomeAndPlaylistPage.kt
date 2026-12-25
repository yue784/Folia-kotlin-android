package dev.folia.player.ui.screen.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.LibraryWallLookRules
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.domain.model.LibraryWallSeamDirection
import dev.folia.domain.model.LibraryWallSeamStyle
import dev.folia.domain.model.isBravaisActive
import dev.folia.domain.model.isGridActive
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaPictureChoice
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaSettingBlock
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.state.suite.LibrarySuiteViewModel
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 设置 → 主页与歌单（对应 sonnet `HomePage.tsx` 的分组顺序）。
 *
 * 分组顺序是契约（11 号 §5）：**资料库界面在最前，Bravais 墙面紧随其后，
 * 网格卡片在「首页显示」之后**。把 bravais 分组塞进 grid 分组里就变成「包含」，
 * 所以这里用两个并列的 `if` 做条件渲染，而不是一个分组里再分叉。
 *
 * 分组：
 *  - 资料库界面（suite 选择）；
 *  - Bravais 墙面（Wall Look，仅 bravais）；
 *  - 网格卡片（仅 grid；major `Group def={GRID}`，带实时预览与恢复默认衰减）。
 *
 * 其余主页/速记簿设置仍由 SettingsScreen 的 SpecList 按 schema 铺；网格卡片这几项由
 * [SettingsSchema.customRenderedSpecIds] 排除，避免同一个开关出现两次。
 */
@Composable
fun HomeAndPlaylistPage(
    modifier: Modifier = Modifier,
    suiteViewModel: LibrarySuiteViewModel = hiltViewModel(),
    wallLookViewModel: LibraryWallLookViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val active by suiteViewModel.active.collectAsStateWithLifecycle()
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val values by settingsViewModel.values.collectAsStateWithLifecycle()

    Column(modifier = modifier.fillMaxWidth()) {
        FoliaSettingsGroup(bare = true, first = true) {
            FoliaSettingBlock(
                title = "资料库界面",
                subtitle = active.summary,
                first = true,
            ) {
                FoliaSegmented(
                    options = suiteViewModel.options,
                    selected = active,
                    onSelect = suiteViewModel::select,
                    label = { it.label },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                text = "两套界面是并列的：各自画自己的墙，共用的只有底部播放条与颜色主题。",
                color = FoliaTheme.colors.textTertiary,
                fontSize = FoliaType.hint,
            )
        }

        if (isBravaisActive(active)) {
            BravaisWallGroup(
                state = wallLook,
                onLookChange = wallLookViewModel::setLook,
                onWindowsChange = wallLookViewModel::setWindowsPerBlock,
                onStackEdgesChange = wallLookViewModel::setCollectionStackEdges,
                onHomeFiniteChange = wallLookViewModel::setHomeFinite,
                onHomeWideSeamChange = wallLookViewModel::setHomeWideSeam,
                onCollectionTiltChange = wallLookViewModel::setCollectionTilt,
                onSeamClearChange = wallLookViewModel::setSeamClear,
                onSeamStyleChange = wallLookViewModel::setSeamStyle,
                onSeamDirectionChange = wallLookViewModel::setSeamDirection,
                onBackdropLyricsChange = wallLookViewModel::setBackdropLyrics,
                onBackdropBlurChange = wallLookViewModel::setBackdropBlur,
            )
        }

        if (isGridActive(active)) {
            GridCardsGroup(values = values, onSet = settingsViewModel::set)
        }
    }
}

/**
 * 网格卡片组（对应 major `HomePage.tsx` 的 `Group def={GRID}`）：
 * 顶部实时预览 + 卡片样式 + 全出血 / 方形开关 + 两条衰减滑杆 + 标题行右端「恢复默认衰减」。
 *
 * 预览与墙用同一份 `computeHexCardFrame`；默认值与边界来自 [FoliaHexGrid]（major 出厂 0.45 / 0.4），
 * 设置页不再自己写一份常量。只在生效 suite 为 GRID 时出现，Bravais 墙面不读取这些值。
 */
@Composable
private fun GridCardsGroup(
    values: Map<String, String>,
    onSet: (String, String) -> Unit,
) {
    val fullBleed = values["grid_view_full_bleed_cover"] == "true"
    val square = values["grid_view_square_card"] == "true"
    val minScale = (values["grid_view_min_card_scale"]?.toFloatOrNull() ?: FoliaHexGrid.minScaleDefault)
        .coerceIn(FoliaHexGrid.minScaleMin, FoliaHexGrid.minScaleMax)
    val minOpacity = (values["grid_view_min_card_opacity"]?.toFloatOrNull() ?: FoliaHexGrid.minOpacityDefault)
        .coerceIn(FoliaHexGrid.minOpacityMin, FoliaHexGrid.minOpacityMax)
    val cardStyle = values["grid3d_card_style"] ?: "card"
    val isDefaultFalloff = kotlin.math.abs(minScale - FoliaHexGrid.minScaleDefault) < 0.0005f &&
        kotlin.math.abs(minOpacity - FoliaHexGrid.minOpacityDefault) < 0.0005f

    FoliaSettingsGroup(
        title = "网格卡片",
        action = {
            FoliaButton(
                text = "恢复默认衰减",
                icon = FoliaIcons.Undo,
                variant = FoliaButtonVariant.Quiet,
                enabled = !isDefaultFalloff,
                onClick = {
                    onSet("grid_view_min_card_scale", FoliaHexGrid.minScaleDefault.toString())
                    onSet("grid_view_min_card_opacity", FoliaHexGrid.minOpacityDefault.toString())
                },
            )
        },
        preview = {
            GridCardsPreview(
                minScale = minScale,
                minOpacity = minOpacity,
                fullBleedCover = fullBleed,
                squareCards = square,
            )
        },
        foot = "只作用于网格界面；Bravais 墙面不读取这些值。预览与墙使用同一份衰减公式。",
    ) {
        GridCardSettingsContent(
            minScale = minScale,
            minOpacity = minOpacity,
            fullBleed = fullBleed,
            squareCards = square,
            onMinScale = { onSet("grid_view_min_card_scale", it.toString()) },
            onMinOpacity = { onSet("grid_view_min_card_opacity", it.toString()) },
            onFullBleed = { onSet("grid_view_full_bleed_cover", it.toString()) },
            onSquareCards = { onSet("grid_view_square_card", it.toString()) },
            cardStyle = cardStyle,
            onCardStyle = { onSet("grid3d_card_style", it) },
            first = true,
            showReset = false,
        )
    }
}

/**
 * Bravais 墙面分组（对应 sonnet `BravaisWallGroup.tsx`）。
 *
 * 「每块窗数」只在部分透明档出现、「实色预设」在始终透明开着时禁用——
 * 不是隐藏用户的选择，而是让「这个设置此刻不生效」可见（原值都保留）。
 */
@Composable
private fun BravaisWallGroup(
    state: LibraryWallLookState,
    onLookChange: (LibraryWallLook) -> Unit,
    onWindowsChange: (Int) -> Unit,
    onStackEdgesChange: (Boolean) -> Unit,
    onHomeFiniteChange: (Boolean) -> Unit,
    onHomeWideSeamChange: (Boolean) -> Unit,
    onCollectionTiltChange: (Boolean) -> Unit,
    onSeamClearChange: (Boolean) -> Unit,
    onSeamStyleChange: (LibraryWallSeamStyle) -> Unit,
    onSeamDirectionChange: (LibraryWallSeamDirection) -> Unit,
    onBackdropLyricsChange: (Boolean) -> Unit,
    onBackdropBlurChange: (Boolean) -> Unit,
) {
    val colors = FoliaTheme.colors

    FoliaSettingsGroup(title = "Bravais 墙面") {
        FoliaSettingBlock(
            title = "透光档位",
            subtitle = state.look.summary,
            first = true,
        ) {
            FoliaSegmented(
                options = LibraryWallLook.entries,
                selected = state.look,
                onSelect = onLookChange,
                label = { it.label },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        AnimatedVisibility(
            visible = state.look == LibraryWallLook.PARTIAL,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            FoliaSettingBlock(
                title = "每块开窗数",
                subtitle = "一块 12 个格子，最多开 6 扇窗（${LibraryWallLookRules.windowSharePercent(state.windowsPerBlock)}% 透出）",
            ) {
                FoliaSegmented(
                    options = (LibraryWallLookRules.MIN_WINDOWS_PER_BLOCK..LibraryWallLookRules.MAX_WINDOWS_PER_BLOCK).toList(),
                    selected = LibraryWallLookRules.clampWindowsPerBlock(state.windowsPerBlock),
                    onSelect = onWindowsChange,
                    label = { "$it" },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        FoliaSettingRow(title = "首页有限墙", subtitle = "首页墙不循环重复，只排当前内容（对应 major homeFinite）") {
            FoliaToggle(checked = state.homeFinite, onCheckedChange = onHomeFiniteChange)
        }

        FoliaSettingRow(title = "首页宽信息条", subtitle = "视口宽于 1100dp 时，首页竖缝换成「书背 + 目录页」两栏") {
            FoliaToggle(checked = state.homeWideSeam, onCheckedChange = onHomeWideSeamChange)
        }

        FoliaSettingRow(title = "集合层叠页边", subtitle = "集合页在墙面边缘压出一道页边") {
            FoliaToggle(checked = state.collectionStackEdges, onCheckedChange = onStackEdgesChange)
        }

        FoliaSettingRow(title = "集合页倾斜", subtitle = "竖信息条张开时整层绕缝右缘转 −4°") {
            FoliaToggle(checked = state.collectionTilt, onCheckedChange = onCollectionTiltChange)
        }

        FoliaSettingBlock(title = "信息条方向", subtitle = "自动：竖屏横开、横屏竖开；反向则相反") {
            FoliaSegmented(
                options = LibraryWallSeamDirection.entries,
                selected = state.seamDirection,
                onSelect = onSeamDirectionChange,
                // 分段控件一行四格：用短标签，避免「自动（反向）」被截成省略号。
                label = { direction ->
                    when (direction) {
                        LibraryWallSeamDirection.AUTO -> "自动"
                        LibraryWallSeamDirection.AUTO_REVERSE -> "反向"
                        LibraryWallSeamDirection.VERTICAL -> "竖向"
                        LibraryWallSeamDirection.HORIZONTAL -> "横向"
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        FoliaSettingRow(
            title = "信息条始终透明",
            subtitle = "开启后缝里透出墙后内容，实色预设暂不生效（选择会保留）",
        ) {
            FoliaToggle(checked = state.seamClear, onCheckedChange = onSeamClearChange)
        }

        FoliaSettingBlock(
            title = "实色预设",
            subtitle = if (state.seamClear) {
                "「信息条始终透明」开启时不生效"
            } else {
                "信息条使用实色印刷时的纹理"
            },
        ) {
            FoliaPictureChoice(
                options = LibraryWallSeamStyle.entries,
                selected = state.seamStyle,
                onSelect = onSeamStyleChange,
                label = { it.label },
                columns = 4,
                enabled = !state.seamClear,
                modifier = Modifier.fillMaxWidth(),
                preview = { style -> SeamStylePreview(style) },
            )
        }

        FoliaSettingRow(title = "墙后显示歌词", subtitle = "把当前歌词投在墙面后面") {
            FoliaToggle(checked = state.backdropLyrics, onCheckedChange = onBackdropLyricsChange)
        }

        FoliaSettingRow(title = "墙后模糊", subtitle = "墙后封面做高斯模糊，降低干扰") {
            FoliaToggle(checked = state.backdropBlur, onCheckedChange = onBackdropBlurChange)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).background(colors.fill2, androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).padding(FoliaSpacing.md)) {
                Text(
                    text = "这些参数只作用于 Bravais 墙面，切到网格界面不会读取它们。",
                    color = colors.textTertiary,
                    fontSize = FoliaType.hint,
                )
            }
        }
    }
}

/** 实色预设的缩略色样：底色 + 纹理，尺寸由 [FoliaPictureChoice] 给定。 */
@Composable
private fun SeamStylePreview(style: LibraryWallSeamStyle) {
    val colors = FoliaTheme.colors
    val paper = colors.primary.copy(alpha = 0.9f)
    val base = when (style) {
        LibraryWallSeamStyle.PAPER -> paper
        LibraryWallSeamStyle.WHITE -> Color.White
        LibraryWallSeamStyle.BLACK -> Color.Black
        LibraryWallSeamStyle.FROST -> colors.primary.copy(alpha = 0.42f)
        LibraryWallSeamStyle.DOTS,
        LibraryWallSeamStyle.HATCH,
        LibraryWallSeamStyle.CONTOUR,
        LibraryWallSeamStyle.CHECK,
        -> paper
    }
    val ink = if (style == LibraryWallSeamStyle.BLACK || style == LibraryWallSeamStyle.WHITE) {
        // 纯黑 / 纯白底上用对侧色画纹理，保证看得见。
        if (style == LibraryWallSeamStyle.BLACK) Color.White.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.5f)
    } else {
        colors.background.copy(alpha = 0.55f)
    }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(base)
        when (style) {
            LibraryWallSeamStyle.DOTS -> {
                val step = size.minDimension / 4f
                var x = step / 2f
                while (x < size.width) {
                    var y = step / 2f
                    while (y < size.height) {
                        drawCircle(ink, radius = step * 0.1f, center = Offset(x, y))
                        y += step
                    }
                    x += step
                }
            }

            LibraryWallSeamStyle.HATCH -> {
                val step = size.minDimension / 4f
                var offset = -size.height
                while (offset < size.width) {
                    drawLine(ink, Offset(offset, size.height), Offset(offset + size.height, 0f), strokeWidth = 1.5f)
                    offset += step
                }
            }

            LibraryWallSeamStyle.CONTOUR -> {
                val maxRadius = size.minDimension / 2f
                var radius = maxRadius
                while (radius > 2f) {
                    drawCircle(ink, radius = radius, center = center, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f))
                    radius -= maxRadius / 3f
                }
            }

            LibraryWallSeamStyle.CHECK -> {
                val step = size.minDimension / 4f
                var x = step
                while (x < size.width) {
                    drawLine(ink, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5f)
                    x += step
                }
                var y = step
                while (y < size.height) {
                    drawLine(ink, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5f)
                    y += step
                }
            }

            LibraryWallSeamStyle.PAPER,
            LibraryWallSeamStyle.WHITE,
            LibraryWallSeamStyle.BLACK,
            LibraryWallSeamStyle.FROST,
            -> Unit
        }
    }
}
