package dev.folia.player.ui.feature.bravais

/**
 * 墙面捏合缩放的安卓端适配参数（major 是固定缩放的桌面墙，没有捏合；安卓屏幕信息密度低，
 * 固定大小能展示的卡片太少，故保留本端自有的双指缩放）。
 *
 * 拖动 / 惯性 / 滚轮的全部物理参数与公式在 domain 的 `WallPanMotion`（对齐 major `wallPanMotion.ts`），
 * 这里只放捏合这一件上游没有的适配。
 */
internal object BravaisPinchMotion {
    /** 缩放相对基准档的下限倍率。 */
    const val MIN_ZOOM_FACTOR = 0.45f

    /** 缩放相对基准档的上限倍率。 */
    const val MAX_ZOOM_FACTOR = 2.6f

    /** 两指距离小于它不捏合（px）。 */
    const val MIN_PINCH_DISTANCE_PX = 24f

    /** 手势停下后多久把倍率交回宿主持久化（ms）。 */
    const val ZOOM_SETTLE_MS = 180L
}
