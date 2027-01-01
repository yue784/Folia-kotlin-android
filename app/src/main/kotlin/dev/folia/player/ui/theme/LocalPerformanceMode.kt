package dev.folia.player.ui.theme

import androidx.compose.runtime.compositionLocalOf

/**
 * 「精简装饰」档（契约 18 号 §5.1 `.is-performance` / 23 号「过渡性能模式」）。
 *
 * 由 `MainActivity` 依据 `performance_mode` 注入：去噪点、去暗角、去大投影，
 * 保低端 GPU 帧率。与 [LocalReducedMotion]（关动效）是两件事——这个只减装饰，不减速。
 */
val LocalPerformanceMode = compositionLocalOf { false }
