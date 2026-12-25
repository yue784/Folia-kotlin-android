package dev.folia.player.ui

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 队列只读信号（PR #67 B8）：本端没有 major `activePlaybackContext === 'stage'` 的等价状态，
 * 但私人 FM（`PlayerViewModel.fm != null`）有明确语义：FM 推荐流由平台决定，不能手动重排 / 移除 / 插入。
 *
 * 由 `AppNav` 按 `PlayerViewModel.fm` 统一分发，HomePlayerBar、队列浮岛与速记簿队列页共用同一份口径。
 */
val LocalQueueReadOnly = staticCompositionLocalOf { false }
