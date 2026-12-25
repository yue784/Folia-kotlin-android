package dev.folia.player.ui.screen.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaPictureChoice
import dev.folia.player.ui.kit.FoliaSettingBlock
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.theme.FoliaHexGrid

/**
 * 网格卡片外观的共享控件组（对应 major `GridViewSettingsSection.tsx`）：
 * 全出血 / 方形（仅全出血显示）/ 最小缩放 / 最小透明度 / 恢复默认衰减。
 *
 * 两处使用同一份实现，避免命令面板与设置页各写一套、参数/边界/默认值漂移：
 * - 设置 → 主页与歌单 → 网格卡片（`GridCardsGroup`，额外带实时预览与卡片样式）；
 * - 命令面板「网格外观」surface（`GridLookSurface`，不带预览）。
 *
 * 行为与 major 一致：方形只在全出血下生效；滑杆范围 0.2–1.1 / 0–1、步进 0.01；默认 0.45 / 0.4。
 * 所有控件走 kit（FoliaToggle / FoliaSlider / FoliaPictureChoice / FoliaButton），不手写。
 *
 * @param cardStyle 仅设置页传（`card` / `image`）；命令面板不传就不显示这一行。
 * @param showReset 命令面板在底部显示「恢复默认衰减」；设置页把它放在分组标题行右端，传 false。
 */
@Composable
fun GridCardSettingsContent(
    minScale: Float,
    minOpacity: Float,
    fullBleed: Boolean,
    squareCards: Boolean,
    onMinScale: (Float) -> Unit,
    onMinOpacity: (Float) -> Unit,
    onFullBleed: (Boolean) -> Unit,
    onSquareCards: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    cardStyle: String? = null,
    onCardStyle: ((String) -> Unit)? = null,
    onReset: (() -> Unit)? = null,
    showReset: Boolean = false,
    first: Boolean = true,
) {
    val isDefaultFalloff = kotlin.math.abs(minScale - FoliaHexGrid.minScaleDefault) < 0.0005f &&
        kotlin.math.abs(minOpacity - FoliaHexGrid.minOpacityDefault) < 0.0005f
    var firstRow = first

    if (cardStyle != null && onCardStyle != null) {
        FoliaSettingBlock(
            title = "首页卡片样式",
            subtitle = "图片：整面封面；卡片：相纸卡（封面 + 文字区）",
            first = firstRow,
            modifier = modifier,
        ) {
            FoliaPictureChoice(
                options = listOf("card", "image"),
                selected = if (cardStyle == "image") "image" else "card",
                onSelect = onCardStyle,
                label = { if (it == "image") "图片" else "卡片" },
                columns = 2,
                modifier = Modifier.fillMaxWidth(),
                preview = { HomeCardStylePicture(it) },
            )
        }
        firstRow = false
    }

    FoliaSettingRow(
        title = "全出血封面",
        subtitle = "封面铺满整张卡，标题与信息压在底部渐变上",
        first = firstRow,
    ) {
        FoliaToggle(
            checked = fullBleed,
            onCheckedChange = onFullBleed,
        )
    }
    firstRow = false

    AnimatedVisibility(visible = fullBleed, enter = fadeIn(), exit = fadeOut()) {
        FoliaSettingRow(
            title = "方形卡片",
            subtitle = "全出血时把卡片改成正方形（同一面积，封面裁切随之变化）",
            sub = true,
        ) {
            FoliaToggle(
                checked = squareCards,
                onCheckedChange = onSquareCards,
            )
        }
    }

    FoliaSettingBlock(
        title = "卡片最小缩放",
        subtitle = "离视口中心最远的可见卡片缩到多大；默认 ${(FoliaHexGrid.minScaleDefault * 100).toInt()}%",
    ) {
        FoliaSlider(
            value = minScale.coerceIn(FoliaHexGrid.minScaleMin, FoliaHexGrid.minScaleMax),
            onValueChange = {
                onMinScale(
                    (kotlin.math.round(it * 100f) / 100f).coerceIn(
                        FoliaHexGrid.minScaleMin,
                        FoliaHexGrid.minScaleMax,
                    ),
                )
            },
            valueRange = FoliaHexGrid.minScaleMin..FoliaHexGrid.minScaleMax,
            steps = 89,
            stacked = true,
            format = ::percentText,
        )
    }
    FoliaSettingBlock(
        title = "卡片最小透明度",
        subtitle = "离视口中心最远的可见卡片淡到多透明；默认 ${(FoliaHexGrid.minOpacityDefault * 100).toInt()}%",
    ) {
        FoliaSlider(
            value = minOpacity.coerceIn(FoliaHexGrid.minOpacityMin, FoliaHexGrid.minOpacityMax),
            onValueChange = {
                onMinOpacity(
                    (kotlin.math.round(it * 100f) / 100f).coerceIn(
                        FoliaHexGrid.minOpacityMin,
                        FoliaHexGrid.minOpacityMax,
                    ),
                )
            },
            valueRange = FoliaHexGrid.minOpacityMin..FoliaHexGrid.minOpacityMax,
            steps = 99,
            stacked = true,
            format = ::percentText,
        )
    }

    if (showReset && onReset != null) {
        FoliaButton(
            text = "恢复默认衰减",
            icon = FoliaIcons.Undo,
            variant = FoliaButtonVariant.Quiet,
            enabled = !isDefaultFalloff,
            onClick = onReset,
            modifier = modifier,
        )
    }
}
