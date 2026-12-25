package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Trash2
import dev.folia.domain.model.Track
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardType
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCircleIconButton
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaPillButton
import dev.folia.player.ui.kit.FoliaPillKind
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatTime

/**
 * 集合页 Cut-in 信息面板（major `GridView.tsx:1865-2227`）：
 *
 * 位置/结构按 major：左侧 `left-6 top-24 w-80 rounded-3xl p-6` 玻璃卡（位置与底部避让由
 * [CollectionScreen] 按视口算好传进来）；面板自身 **填满** 传入的高度——封面在上、文字区可滚、
 * 按钮区贴底（major 正是 `flex flex-col` + 中间 `flex-1 overflow-y-auto` + 底部 `border-t` 按钮区）。
 *
 * 内容自上而下：封面 → 标题（可改名）→（创建者：本端 HomeCard/Track 没有上传者/创建者字段，
 * 不画假创建者）→ 计数 →（专辑：专辑艺人链接）→ 描述 → 分隔线 → 按钮区。
 *
 * 按钮区按**回调能力**逐个显隐（缺回调就不画，不摆假按钮）：
 * 播放全部 + 随机 / 加入队列 / 收进速记簿（整个范围）/ 收藏到歌单 / 重新拉取 /
 * 加入曲目 / 调整顺序 / 导出歌单（Folia 歌单详情墙：GridPlaylistScreen 传入）/
 * 管理曲目（编辑模式）/ 编辑信息 / 删除。封面上的收藏星标（订阅）本端没有订阅链路，不画。
 *
 * 横屏短视口：面板内容高度不够时（< 360dp）整张面板一起滚（major 外层 `overflow-y-auto` 的等价），
 * 封面和按钮不再固定，保证 800×360 里每个按钮都够得着。
 */
@Composable
fun CollectionInfoPanel(
    card: HomeCard,
    tracks: List<Track>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onPlayAll: () -> Unit,
    modifier: Modifier = Modifier,
    /** 随机播放整个集合；null = 不画随机钮（major 没有随机回调时播放全部占满整行）。 */
    onShuffleAll: (() -> Unit)? = null,
    /** 整个集合加入队列；null = 不画。 */
    onEnqueue: (() -> Unit)? = null,
    /** 专辑页的艺人链接（压歌手页）；null = 只显示名字，不可点。 */
    onOpenArtist: (() -> Unit)? = null,
    /** 整个范围收进速记簿；null = 不画（本端没有「整批收进速记簿」的数据接口）。 */
    onCollectAll: (() -> Unit)? = null,
    /** 整个范围收藏到歌单；null = 不画。 */
    onSaveAllToPlaylist: (() -> Unit)? = null,
    /** 重新拉取（在线集合 / Folia 歌单重读）；null = 不画。 */
    onReload: (() -> Unit)? = null,
    /** 正在重新拉取：按钮禁用并显示「重新拉取中…」。 */
    reloading: Boolean = false,
    /** 歌单加曲（Folia 歌单详情墙的 AddTracksDialog「添加曲目」）；null = 不画。 */
    onAddTracks: (() -> Unit)? = null,
    /** 调整曲目顺序（Folia 歌单详情墙的 PlaylistTrackEditorDialog）；null = 不画。 */
    onEditOrder: (() -> Unit)? = null,
    /** 导出歌单（.folia / M3U）；null = 不画。 */
    onExportCollection: (() -> Unit)? = null,
    /** 改名：null = 标题不可编辑；非空时标题旁出铅笔，点开行内输入框。 */
    onRename: ((String) -> Unit)? = null,
    /** 切换编辑模式（卡面/侧栏出现移除钮）；null = 不画「管理曲目」。 */
    onToggleEditMode: (() -> Unit)? = null,
    /** 编辑实体信息（歌单/文件夹）；null = 不画。 */
    onEditCollection: (() -> Unit)? = null,
    /** 编辑模式是否开启（「管理曲目」按钮的选中态）。 */
    editingCollection: Boolean = false,
    /** 删除集合（确认框由 [CollectionScreen] 弹）；null = 不画。 */
    onDelete: (() -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(24.dp)
    val coverAlbumId = card.coverAlbumId.takeIf { it >= 0 }
        ?: tracks.firstOrNull()?.albumId?.takeIf { it >= 0 }
        ?: -1
    val primaryArtist = tracks.firstOrNull()?.artist?.takeIf { it.isNotBlank() }
    val totalMs = tracks.sumOf { it.durationMs }
    val description = card.description.takeIf { it.isNotBlank() && it != card.name }

    // 改名：行内输入（major 是编辑模式下标题变 input；本端没有整屏编辑模式，直接把标题做成可改）。
    var renaming by remember(card.id) { mutableStateOf(false) }
    var editableName by remember(card.id) { mutableStateOf(card.name) }
    val submitRename: () -> Unit = {
        val trimmed = editableName.trim()
        if (trimmed.isNotEmpty()) {
            if (trimmed != card.name) onRename?.invoke(trimmed)
            renaming = false
        }
    }

    // ---- 三段内容（封面 / 文字 / 按钮）：正常高度时固定封面与按钮、只滚文字；短视口整体滚 ----
    val cover: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .shadow(8.dp, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
                .background(colors.coverPlaceholder),
        ) {
            if (coverAlbumId >= 0) {
                FoliaCover(
                    key = "collection-info:$coverAlbumId",
                    load = { loadCover(coverAlbumId, 512) },
                    modifier = Modifier.fillMaxSize(),
                    contentDescription = card.name,
                )
            } else {
                Icon(
                    imageVector = FoliaIcons.Album,
                    contentDescription = null,
                    tint = colors.primary.copy(alpha = 0.20f),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(64.dp),
                )
            }
        }
    }
    val textSection: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            if (renaming && onRename != null) {
                FoliaTextField(
                    value = editableName,
                    onValueChange = { editableName = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "集合名称",
                    height = 40.dp,
                    onDone = submitRename,
                    contentDescription = "集合名称",
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FoliaPillButton(
                        text = "保存",
                        onClick = submitRename,
                        modifier = Modifier.weight(1f),
                        kind = FoliaPillKind.Primary,
                        enabled = editableName.trim().isNotEmpty(),
                    )
                    FoliaPillButton(
                        text = "取消",
                        onClick = {
                            editableName = card.name
                            renaming = false
                        },
                        modifier = Modifier.weight(1f),
                        kind = FoliaPillKind.Glass,
                    )
                }
            } else {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = card.name,
                        color = colors.primary,
                        fontSize = 20.sp,
                        lineHeight = 27.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (onRename != null) {
                        FoliaCircleIconButton(
                            icon = Lucide.Pencil,
                            contentDescription = "重命名",
                            onClick = {
                                editableName = card.name
                                renaming = true
                            },
                            size = 28.dp,
                            iconSize = 14.dp,
                            tint = colors.primary.copy(alpha = 0.5f),
                        )
                    }
                }
            }

            // 计数（text-[10px] opacity-40 mt-1.5）：N 首 · 总时长。
            Text(
                text = buildString {
                    append(tracks.size)
                    append(" 首")
                    if (totalMs > 0) {
                        append(" · ")
                        append(formatTime(totalMs))
                    }
                },
                color = colors.primary.copy(alpha = 0.40f),
                fontSize = 10.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(top = 6.dp),
            )

            // 专辑信息（mt-3 text-xs opacity-60）：专辑艺人可点 → 歌手页（GridView.tsx:1962-1989）。
            if (card.type == HomeCardType.ALBUM && !primaryArtist.isNullOrBlank()) {
                Row(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "专辑艺人",
                        color = colors.primary.copy(alpha = 0.40f),
                        fontSize = 12.sp,
                    )
                    Text(
                        text = primaryArtist,
                        color = colors.primary.copy(alpha = 0.75f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (onOpenArtist != null) {
                            Modifier.foliaTap(onClick = onOpenArtist)
                        } else {
                            Modifier
                        },
                    )
                }
            }

            // 描述（text-xs opacity-65 leading-relaxed，保留换行）。
            if (description != null) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = description,
                    color = colors.primary.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                )
            }
        }
    }
    val buttonsSection: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 播放全部（Primary）+ 随机（右半颗）；没有随机回调时播放全部占满整行。
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FoliaPillButton(
                    text = "播放全部",
                    icon = FoliaIcons.PlayArrow,
                    onClick = onPlayAll,
                    modifier = Modifier.weight(1f),
                    kind = FoliaPillKind.Primary,
                    enabled = tracks.isNotEmpty(),
                    contentDescription = "播放全部",
                )
                if (onShuffleAll != null) {
                    Spacer(Modifier.size(8.dp))
                    FoliaCircleIconButton(
                        icon = FoliaIcons.Shuffle,
                        contentDescription = "随机播放",
                        onClick = onShuffleAll,
                        size = 40.dp,
                        iconSize = 18.dp,
                        tint = colors.primary,
                        container = colors.primary.copy(alpha = 0.10f),
                    )
                }
            }
            if (onEnqueue != null) {
                FoliaPillButton(
                    text = "加入队列",
                    icon = FoliaIcons.PlaylistAdd,
                    onClick = onEnqueue,
                    modifier = Modifier.fillMaxWidth(),
                    kind = FoliaPillKind.Glass,
                    enabled = tracks.isNotEmpty(),
                )
            }
            if (onCollectAll != null) {
                FoliaPillButton(
                    text = "收进速记簿",
                    icon = FoliaIcons.EditNote,
                    onClick = onCollectAll,
                    modifier = Modifier.fillMaxWidth(),
                    kind = FoliaPillKind.Glass,
                    enabled = tracks.isNotEmpty(),
                )
            }
            if (onSaveAllToPlaylist != null) {
                FoliaPillButton(
                    text = "收藏到歌单",
                    icon = FoliaIcons.Star,
                    onClick = onSaveAllToPlaylist,
                    modifier = Modifier.fillMaxWidth(),
                    kind = FoliaPillKind.Glass,
                    enabled = tracks.isNotEmpty(),
                )
            }
            if (onReload != null) {
                FoliaPillButton(
                    text = if (reloading) "重新拉取中…" else "重新拉取",
                    icon = FoliaIcons.Refresh,
                    onClick = onReload,
                    modifier = Modifier.fillMaxWidth(),
                    kind = FoliaPillKind.Glass,
                    enabled = !reloading,
                )
            }
            if (onAddTracks != null) {
                // Folia 歌单详情墙：把曲库/在线歌曲加进这张歌单（AddTracksDialog）。
                FoliaPillButton(
                    text = "添加曲目",
                    icon = FoliaIcons.PlaylistAdd,
                    onClick = onAddTracks,
                    modifier = Modifier.fillMaxWidth(),
                    kind = FoliaPillKind.Glass,
                )
            }
            if (onEditOrder != null) {
                // Folia 歌单详情墙：调整顺序 / 移除（PlaylistTrackEditorDialog，与列表皮肤共用）。
                FoliaPillButton(
                    text = "调整顺序",
                    icon = FoliaIcons.Tune,
                    onClick = onEditOrder,
                    modifier = Modifier.fillMaxWidth(),
                    kind = FoliaPillKind.Glass,
                )
            }
            if (onExportCollection != null) {
                FoliaPillButton(
                    text = "导出歌单",
                    icon = Lucide.Download,
                    onClick = onExportCollection,
                    modifier = Modifier.fillMaxWidth(),
                    kind = FoliaPillKind.Glass,
                )
            }
            if (onToggleEditMode != null) {
                // 进入 / 退出「管理曲目」：开启后卡面与侧栏出现移除钮（major `isEditMode`）。
                FoliaPillButton(
                    text = if (editingCollection) "完成管理" else "管理曲目",
                    icon = Lucide.Pencil,
                    onClick = onToggleEditMode,
                    modifier = Modifier.fillMaxWidth(),
                    kind = if (editingCollection) FoliaPillKind.Danger else FoliaPillKind.Glass,
                    selected = editingCollection,
                )
            }
            if (onEditCollection != null) {
                FoliaPillButton(
                    text = if (card.type == HomeCardType.PLAYLIST) "编辑歌单" else "编辑信息",
                    icon = Lucide.Pencil,
                    onClick = onEditCollection,
                    modifier = Modifier.fillMaxWidth(),
                    kind = FoliaPillKind.Glass,
                )
            }
            if (onDelete != null) {
                FoliaPillButton(
                    text = when (card.type) {
                        HomeCardType.FOLDER -> "删除文件夹"
                        HomeCardType.PLAYLIST -> "删除歌单"
                        HomeCardType.ALL_SONGS -> "删除"
                        else -> "删除集合"
                    },
                    icon = Lucide.Trash2,
                    onClick = onDelete,
                    modifier = Modifier.fillMaxWidth(),
                    kind = FoliaPillKind.Danger,
                )
            }
        }
    }
    val divider: @Composable () -> Unit = {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.primary.copy(alpha = 0.12f)),
        )
    }

    // 正常布局（封面/按钮固定、只滚文字）需要的最小高度：
    // 封面(=内容区宽度) + 竖向间距 48 + 按钮区(播放全部 44 + 每颗额外动作 44+8) + 文字区至少 80。
    // 低于它整张面板一起滚（major 外层 overflow-y-auto 的等价），按钮不会被固定布局挤出可视区。
    val extraButtonCount = listOfNotNull(
        onEnqueue,
        onCollectAll,
        onSaveAllToPlaylist,
        onReload,
        onAddTracks,
        onEditOrder,
        onExportCollection,
        onToggleEditMode,
        onEditCollection,
        onDelete,
    ).size
    val normalLayoutMinHeight = 48.dp + (44.dp + 52.dp * extraButtonCount) + 80.dp

    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight()
            .consumePanelPointer()
            .shadow(
                elevation = 24.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.20f),
                spotColor = Color.Black.copy(alpha = 0.20f),
            )
            .clip(shape)
            .background(colors.background.copy(alpha = 0.85f))
            .border(1.dp, colors.primary.copy(alpha = 0.12f), shape)
            .padding(24.dp),
    ) {
        // 内容区高度不够时整张滚（major 外层 overflow-y-auto）；否则封面/按钮固定、只滚文字。
        // 封面高度 = 内容区宽度（aspect-square），阈值按它 + 固定区算，不写死 dp。
        if (maxHeight < maxWidth + normalLayoutMinHeight) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                cover()
                Spacer(Modifier.height(16.dp))
                textSection()
                Spacer(Modifier.height(16.dp))
                divider()
                Spacer(Modifier.height(16.dp))
                buttonsSection()
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                cover()
                Spacer(Modifier.height(16.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    textSection()
                }
                Spacer(Modifier.height(16.dp))
                divider()
                Spacer(Modifier.height(16.dp))
                buttonsSection()
            }
        }
    }
}
