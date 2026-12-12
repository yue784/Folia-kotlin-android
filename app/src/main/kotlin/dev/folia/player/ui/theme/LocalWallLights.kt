package dev.folia.player.ui.theme

import androidx.compose.runtime.compositionLocalOf

/**
 * 墙面灯光（sonnet `useLatticeSettingsStore.latticeLightsOn`，偏好键 `lattice_lights_on`，默认开）。
 *
 * 关灯时每张海报盖一层 82% 的黑（日光主题下是白），**正在播放的那张豁免** ——
 * `wall.css` 的 `.lattice-root.is-lights-out .lattice-poster:not(.is-current) .lattice-poster-lights-out`；
 * bravais 在 `bravaisAppearance.css` 里额外豁免聚焦 / 悬停 / 联动 / 批量选中的那张。
 *
 * 由应用外壳从设置里读出来放进 CompositionLocal：墙面工具面板（右下角「开灯 / 关灯」）写设置，
 * 墙（BravaisStage）读它决定要不要盖熄灯层，两边不直接认识对方。
 */
val LocalWallLights = compositionLocalOf { true }
