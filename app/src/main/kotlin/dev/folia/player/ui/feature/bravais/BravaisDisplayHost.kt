package dev.folia.player.ui.feature.bravais

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.folia.domain.model.BravaisFiniteWall
import dev.folia.domain.model.BravaisLook
import dev.folia.domain.model.BravaisSeamAxis
import dev.folia.domain.model.BravaisSlot
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.BravaisTileKind
import dev.folia.domain.model.BravaisWall
import dev.folia.domain.model.BravaisWallMode
import dev.folia.domain.model.BravaisWorldPoint
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.WallTransition

/**
 * 墙这次渲染的一层（对应 major `BravaisLayer` 里 stage 要读的部分）：
 * 层的身份 / 条目 / 墙规则（模式、规划条数、过滤词）/ 透光档与每块保留位 / 有限规划 / 移除第一段遮掉的条目。
 */
internal data class BravaisStageLayer(
    val layerKey: String,
    val surface: BravaisSurface,
    val mode: BravaisWallMode,
    val planCount: Int?,
    val filterKey: String,
    val items: List<BravaisCardUi>,
    val itemKeys: List<String>,
    val look: LibraryWallLook,
    val reservedPerBlock: Int,
    val finite: BravaisFiniteWall.State?,
    val hiddenKeys: Set<String> = emptySet(),
)

/** 墙上此刻显示的一份快照：层 + 这次转场的翻牌步 + 翻牌序号 + 整墙入场（major `BravaisDisplay`）。 */
internal data class BravaisStageDisplay(
    val layer: BravaisStageLayer,
    val flips: Map<String, WallTransition.DisplayFlipStep> = emptyMap(),
    val flipToken: Int = 0,
    val entrance: WallTransition.Entrance? = null,
)

/**
 * 显示层的持有者（Compose state）：渲染只读 [display]；换层 / 数据更新由 Stage 的转场 effect
 * 按上游 `useBravaisDisplay` 的协议算出新的层与翻牌步后一次 [commit]，磁贴看到的新内容与动画安排因此同帧。
 */
internal class BravaisDisplayHost(initial: BravaisStageDisplay) {
    var display by mutableStateOf(initial)
        private set

    private var token = initial.flipToken

    /** 整墙波次放到什么时候（这之前同一层的数据更新沿用波次那一步，只换目标）。 */
    var waveUntilMs = 0L

    /** 移除第一段（翻成墙面）放完之前按住新数据；放完后用 [holdOrigin] 当第二段的起点。 */
    var holdUntilMs = 0L
    var holdOrigin: WallTransition.FlipOrigin? = null

    /** 移除第一段放完后交给下一次更新的起点（对应 major `releasedOriginRef`）。 */
    var releasedOrigin: WallTransition.FlipOrigin? = null

    /** 聚焦卡上按移除时记下被删项所在的 slot key（下一次 removal 的起点）。 */
    var removalOriginKey: String? = null

    /** 点磁贴打开新层时记下的起点 slot key（下一次换层的翻牌起点，major `pendingOrigin`）。 */
    var pendingPushOrigin: String? = null

    fun nextToken(): Int {
        token += 1
        return token
    }

    val currentToken: Int get() = token

    /**
     * 换上新的显示（major `useBravaisDisplay.commit`）。[explicitEntrance] 为假时沿用还没放完的旧入场
     * （同层数据更新、入场途中到达的数据照样落回）；为真时按 [entrance] 设置（换层显式给 null 就不沿用）。
     */
    fun commit(
        layer: BravaisStageLayer,
        flips: Map<String, WallTransition.DisplayFlipStep>,
        flipToken: Int,
        entrance: WallTransition.Entrance?,
        explicitEntrance: Boolean = false,
    ) {
        val now = SystemClock.uptimeMillis()
        val carried = display.entrance?.takeIf { now < it.untilMs }
        display = BravaisStageDisplay(
            layer = layer,
            flips = flips,
            flipToken = flipToken,
            entrance = if (explicitEntrance) entrance else carried,
        )
    }
}

/**
 * 有限拼贴的规划缓存（对齐 major `useBravaisDisplay.resolveFinite` + `bravaisFiniteWall`）：
 * 同一层沿用旧规划（缝换方向 `keepAcrossAxis`，或锚点/保留位不变且条目数不超容量）；
 * 层变了、视口或缩放变了、锚点/保留位变了、条目数超出容量时重新规划。
 */
internal class BravaisFinitePlanner {
    private data class Key(
        val layerId: String,
        val count: Int,
        val reservedPerBlock: Int,
        val anchorX: Float?,
        val anchorY: Float?,
        val axis: BravaisSeamAxis,
        val view: BravaisFiniteWall.View,
    )

    private var key: Key? = null
    private var state: BravaisFiniteWall.State? = null

    /** 每次规划结果变化（含进入 / 离开有限态）自增；用来给转场 effect 当触发键，避免深比较规划大表。 */
    var revision: Int = 0
        private set

    fun resolve(
        layerId: String,
        active: Boolean,
        count: Int,
        reservedPerBlock: Int,
        anchorX: Float?,
        anchorY: Float?,
        center: BravaisWorldPoint,
        view: BravaisFiniteWall.View,
    ): BravaisFiniteWall.State? {
        if (!active || view.width <= 0f || view.height <= 0f || view.scale <= 0f) {
            if (key != null || state != null) {
                key = null
                state = null
                revision += 1
            }
            return null
        }
        val axis = if (anchorY != null) BravaisSeamAxis.Y else BravaisSeamAxis.X
        val ax = if (axis == BravaisSeamAxis.X) anchorX else null
        val ay = if (axis == BravaisSeamAxis.Y) anchorY else null
        val nextKey = Key(layerId, count, reservedPerBlock, ax, ay, axis, view)
        if (nextKey == key) return state
        val previous = state
        val viewChanged = key?.view != view
        val sameLayer = key?.layerId == layerId
        val keepAcrossAxis = previous != null &&
            previous.axis != axis &&
            previous.reservedPerBlock == reservedPerBlock &&
            count <= previous.capacity
        val reuse = sameLayer &&
            !viewChanged &&
            previous != null &&
            (keepAcrossAxis || BravaisFiniteWall.canReuseFinitePlan(previous, ax, ay, count, reservedPerBlock))
        val next = if (reuse) {
            previous
        } else {
            BravaisFiniteWall.planBravaisFinite(
                count = count,
                anchorX = ax,
                anchorY = ay,
                center = center,
                view = view,
                reservedPerBlock = reservedPerBlock,
            )
        }
        key = nextKey
        state = next
        revision += 1
        return next
    }
}

/** 这个 slot 是不是部分透明档的结构窗（保留位）。 */
internal fun BravaisStageLayer.isReservedSlot(slot: BravaisSlot): Boolean =
    reservedPerBlock > 0 && BravaisWall.reservedMask(slot.column, slot.row, reservedPerBlock)[slot.slotIndex]

/**
 * 一个 slot 此刻显示的条目 key（对齐 major `resolveSlotItem`）：有限按 rank 取、无限按循环取，
 * 超出条目数 / 保留位 / 被移除遮掉的都返回 null。
 */
internal fun BravaisStageLayer.resolveItemKey(slot: BravaisSlot, style: dev.folia.domain.model.BravaisLayoutStyle): String? {
    if (itemKeys.isEmpty()) return null
    val index = when (mode) {
        BravaisWallMode.FINITE -> finite?.rankOfSlot?.get(slot.key)
        BravaisWallMode.INFINITE -> BravaisWall.wrapIndex(slot, itemKeys.size, reservedPerBlock, style)
    } ?: return null
    val key = itemKeys.getOrNull(index) ?: return null
    return if (key in hiddenKeys) null else key
}

/** 一个 slot 的「面」的身份（对齐 major `resolveSlotFaceKey`）：翻牌按它比较前后。 */
internal fun BravaisStageLayer.resolveFaceKey(slot: BravaisSlot, style: dev.folia.domain.model.BravaisLayoutStyle): String? {
    val itemKey = resolveItemKey(slot, style)
    val kind: BravaisTileKind = if (itemKey != null) {
        BravaisTileKind.CONTENT
    } else {
        BravaisLook.resolveEmptySlotKind(look, isReservedSlot(slot), mode)
    }
    val seeThrough = BravaisLook.isSeeThroughFace(look, kind, expanded = false)
    return BravaisLook.faceKey(itemKey, kind, seeThrough)
}

/** 从 slot key 取回 slot（`shapeSlotFromKey` 的块形状版）。 */
internal fun slotFromKey(
    key: String,
    style: dev.folia.domain.model.BravaisLayoutStyle,
): BravaisSlot? {
    val parts = key.split(',')
    if (parts.size != 3) return null
    val column = parts[0].toIntOrNull() ?: return null
    val row = parts[1].toIntOrNull() ?: return null
    val index = parts[2].toIntOrNull() ?: return null
    return BravaisWall.blockSlots(column, row, style).getOrNull(index)
}

/**
 * 离世界点 [near] 最近、显示着 [itemKey] 的 slot key（`findDisplayItemSlot`）：
 * 有限按 rank 直接取；无限取最近副本（同一项在每个周期里有多份）。
 */
internal fun findDisplayItemSlotKey(
    layer: BravaisStageLayer,
    itemKey: String,
    near: BravaisWorldPoint,
    style: dev.folia.domain.model.BravaisLayoutStyle,
): String? {
    val index = layer.itemKeys.indexOf(itemKey)
    if (index < 0) return null
    if (layer.mode == BravaisWallMode.FINITE) {
        return layer.finite?.order?.getOrNull(index)?.key
    }
    return BravaisWall.nearestSlotFor(
        itemIndex = index,
        itemCount = layer.itemKeys.size,
        reservedPerBlock = layer.reservedPerBlock,
        nearX = near.x,
        nearY = near.y,
        style = style,
    )?.key
}
