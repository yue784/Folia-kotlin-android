package dev.folia.player.ui.settings.help

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.folia.player.integration.CoverRepository
import dev.folia.player.platform.SystemActions
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaConfirmDialog
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaListRow
import dev.folia.player.ui.kit.FoliaSheet
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaContributor
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 贡献者页（对照上游 `ContributorsPage.tsx` + `ContributorWall.tsx` + `contributorPuzzle.ts`）。
 *
 * 头像墙小游戏：按名单下标洗牌出题，点中目标头像就点亮；点错会提示没找到并显示点到的人；
 * 双击墙上头像弹确认后打开该贡献者的主页（与上游 ConfirmDialog 一致）；下方提示条 / 目标名字
 * 和名单里的名字都直接走外链（上游 `Profile` 的 `openOutsideLink`）；底部品牌胶囊可以打开名单、
 * 搜名单，点目标头像定位最近的副本。
 *
 * 版式全部套用上游与项目既有设计系统：`ui/kit` 的 `FoliaIconButton` / `FoliaButton` / `FoliaSheet` /
 * `FoliaTextField` / `FoliaListRow` / `FoliaConfirmDialog`，字体一律 `FoliaType`，场景专属色值与
 * 几何集中在 `FoliaContributor`（来源 `contributors.css`），页面内不写裸色值 / 裸字号。
 *
 * 安卓端的取舍：
 * - 上游是 Lattice 无限墙（双向平移 + 缩放）。本端用可纵向滚动的方形头像网格重复若干份（每人
 *   多次出现、点亮状态共享），定位会把最近的副本滚到视野中央并高亮闪两下；
 * - 底部目标头像单击即可定位（触摸端更方便），墙上头像单击选人、双击看主页，和上游一致；
 * - 场景自带深色底（与上游 `contributors.css` 一致），不随应用主题变；安全区（刘海、挖孔、
 *   手势条）由 `WindowInsets.safeDrawing` 让开，短横屏按上游 `@media (max-width: 520px), (max-height: 560px)`
 *   压缩控制条与目标头像、列数随宽度变多。
 */
@Composable
internal fun ContributorsScreen(
    onDismiss: () -> Unit,
    people: List<ProjectContributor> = PROJECT_CONTRIBUTORS,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        ContributorsScene(onDismiss = onDismiss, people = people)
    }
}

/**
 * 头像墙场景本体（与 Dialog 解耦，便于预览 / 截图测试与复用）。
 * [loadAvatar] 由测试注入空加载器，正式运行时走 [CoverRepository.loadUrl]。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ContributorsScene(
    onDismiss: () -> Unit,
    people: List<ProjectContributor> = PROJECT_CONTRIBUTORS,
    modifier: Modifier = Modifier,
    loadAvatar: suspend (url: String, sizePx: Int) -> Bitmap? = { url, sizePx -> CoverRepository.loadUrl(url, sizePx) },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var order by remember { mutableStateOf(makeContributorOrder(people.size)) }
    var found by remember { mutableStateOf(0) }
    var picked by remember { mutableStateOf<Int?>(null) }
    var showRoster by remember { mutableStateOf(false) }
    var profile by remember { mutableStateOf<Int?>(null) }

    val target = order.getOrNull(found)
    val lit = remember(order, found) { order.take(found).toSet() }
    val miss = picked != null && picked !in lit

    val wallData = remember(people.size) { buildWall(people.size) }
    val gridState = rememberLazyGridState()
    var hintedCopy by remember { mutableStateOf<Int?>(null) }

    fun pick(index: Int) {
        picked = index
        if (index == target) found += 1
    }

    fun replay() {
        order = makeContributorOrder(people.size)
        found = 0
        picked = null
        hintedCopy = null
    }

    fun openExternal(person: ProjectContributor) {
        person.url?.takeIf { it.isNotBlank() }?.let { SystemActions.openUrl(context, it) }
    }

    // 提示高亮闪两下后自动熄掉，避免一直留着金色边框干扰下一次找。
    val currentHint = hintedCopy
    if (currentHint != null) {
        LaunchedEffect(currentHint) {
            delay(FoliaContributor.hintFlashMs)
            if (hintedCopy == currentHint) hintedCopy = null
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(FoliaContributor.scene),
    ) {
        val compact = maxWidth <= FoliaContributor.compactMaxWidth || maxHeight <= FoliaContributor.compactMaxHeight
        val columns = (maxWidth / FoliaContributor.wallCellMinWidth).toInt()
            .coerceIn(FoliaContributor.wallColumnsMin, FoliaContributor.wallColumnsMax)
        val topReserve = if (compact) FoliaContributor.wallTopReserveCompact else FoliaContributor.wallTopReserve
        val bottomReserve = if (compact) FoliaContributor.wallBottomReserveCompact else FoliaContributor.wallBottomReserve
        val density = LocalDensity.current
        // 定位：把离当前视野最近的副本滚到视野中央偏下（HUD 下方），并高亮两秒。
        val locate: (Int) -> Unit = { index ->
            val first = gridState.firstVisibleItemIndex
            val copies = wallData.positions.getOrNull(index)
            if (copies != null && copies.isNotEmpty()) {
                val nearest = copies.minByOrNull { abs(it - first) }
                if (nearest != null) {
                    hintedCopy = nearest
                    val slackPx = with(density) { (topReserve + FoliaSpacing.xxl).roundToPx() }
                    scope.launch {
                        gridState.animateScrollToItem(nearest, scrollOffset = -slackPx)
                    }
                }
            }
        }

        // 场景自带深色底：左上偏青的径向光晕 + 深蓝黑底（contributors.css）。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(FoliaContributor.sceneGlow, FoliaContributor.scene),
                            center = Offset(size.width * 0.3f, size.height * 0.05f),
                            radius = maxOf(size.width, size.height) * 0.8f,
                        ),
                    )
                },
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            // ---- 头像墙 ----
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = FoliaContributor.wallPaddingH,
                    end = FoliaContributor.wallPaddingH,
                    top = topReserve,
                    bottom = bottomReserve,
                ),
                horizontalArrangement = Arrangement.spacedBy(FoliaContributor.wallGap),
                verticalArrangement = Arrangement.spacedBy(FoliaContributor.wallGap),
            ) {
                itemsIndexed(
                    items = wallData.wall,
                    key = { copyIndex, _ -> copyIndex },
                ) { copyIndex, index ->
                    val person = people[index]
                    ContributorTile(
                        person = person,
                        index = index,
                        lit = index in lit,
                        hinted = hintedCopy == copyIndex,
                        avatarPx = if (columns >= 8) FoliaContributor.wallAvatarPxLarge else FoliaContributor.wallAvatarPx,
                        loadAvatar = loadAvatar,
                        onPick = { pick(index) },
                        onProfile = { if (person.url != null) profile = index },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // ---- 顶部 HUD：品牌/名单入口 + 进度 + 关闭 ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(FoliaContributor.hudPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(FoliaContributor.brandShape)
                        .background(FoliaContributor.brandFill)
                        .border(FoliaControl.hairline, FoliaContributor.brandBorder, FoliaContributor.brandShape)
                        .foliaClickable { showRoster = true }
                        .padding(
                            horizontal = if (compact) FoliaContributor.brandPaddingHCompact else FoliaContributor.brandPaddingH,
                            vertical = if (compact) FoliaContributor.brandPaddingVCompact else FoliaContributor.brandPaddingV,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FoliaContributor.brandGap),
                ) {
                    Icon(
                        imageVector = FoliaIcons.AutoAwesome,
                        contentDescription = null,
                        tint = FoliaContributor.mint,
                        modifier = Modifier.size(FoliaContributor.brandIcon),
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                        ) {
                            Text(
                                text = "FOLIA",
                                color = FoliaContributor.ink,
                                fontSize = FoliaType.large,
                                lineHeight = FoliaType.largeLineHeight,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = FoliaContributor.brandTracking,
                                maxLines = 1,
                            )
                            Text(
                                text = "贡献者",
                                color = FoliaContributor.ink,
                                fontSize = FoliaType.rowEmphasis,
                                lineHeight = FoliaType.rowLineHeight,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                        Row(
                            modifier = Modifier.padding(top = FoliaContributor.progressTop),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(FoliaContributor.progressGap),
                        ) {
                            Icon(
                                imageVector = FoliaIcons.Star,
                                contentDescription = null,
                                tint = FoliaContributor.mintSoft,
                                modifier = Modifier.size(FoliaContributor.progressIcon),
                            )
                            Text(
                                text = "已点亮 $found / ${people.size}",
                                color = FoliaContributor.mintSoft,
                                fontSize = FoliaType.hint,
                                lineHeight = FoliaType.hintLineHeight,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                FoliaIconButton(
                    icon = FoliaIcons.Close,
                    contentDescription = "关闭",
                    onClick = onDismiss,
                    size = FoliaContributor.closeSize,
                    iconSize = FoliaContributor.closeIcon,
                    tint = FoliaContributor.ink,
                    container = FoliaContributor.closeFill,
                    border = BorderStroke(
                        FoliaControl.hairline,
                        FoliaContributor.closeBorder,
                    ),
                    circular = true,
                )
            }

            // ---- 底部控制条：目标 / 反馈 ----
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(
                        start = FoliaContributor.consoleSidePadding,
                        end = FoliaContributor.consoleSidePadding,
                        bottom = if (compact) FoliaContributor.consoleBottomCompact else FoliaContributor.consoleBottom,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(FoliaContributor.consoleGap),
            ) {
                if (target != null) {
                    val person = people[target]
                    Row(
                        modifier = Modifier
                            .widthIn(
                                min = FoliaContributor.consoleMinWidth,
                                max = FoliaContributor.consoleMaxWidth,
                            )
                            .clip(FoliaContributor.promptShape)
                            .background(FoliaContributor.promptFill)
                            .border(
                                FoliaControl.hairline,
                                FoliaContributor.promptBorder,
                                FoliaContributor.promptShape,
                            )
                            .padding(
                                start = FoliaContributor.promptPaddingStart,
                                end = FoliaContributor.promptPaddingEnd,
                                top = if (compact) FoliaContributor.promptPaddingVCompact else FoliaContributor.promptPaddingV,
                                bottom = if (compact) FoliaContributor.promptPaddingVCompact else FoliaContributor.promptPaddingV,
                            )
                            .heightIn(
                                min = if (compact) FoliaContributor.promptMinHeightCompact else FoliaContributor.promptMinHeight,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(
                            if (compact) FoliaContributor.promptGapCompact else FoliaContributor.promptGap,
                        ),
                    ) {
                        // 要找到的人：点一下（或双击）定位。
                        val chip = if (compact) FoliaContributor.targetSizeCompact else FoliaContributor.targetSize
                        Box(
                            modifier = Modifier
                                .size(chip)
                                .rotate(FoliaContributor.targetRotation)
                                .background(FoliaContributor.targetFill, RectangleShape)
                                .border(
                                    FoliaContributor.targetBorder,
                                    FoliaContributor.mint,
                                    RectangleShape,
                                )
                                .combinedClickable(
                                    onClick = { locate(target) },
                                    onDoubleClick = { locate(target) },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            ContributorPortrait(
                                index = target,
                                person = person,
                                avatarPx = FoliaContributor.wallAvatarPx,
                                loadAvatar = loadAvatar,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Text(
                                text = "找到这位贡献者",
                                color = FoliaContributor.mint,
                                fontSize = FoliaType.hint,
                                lineHeight = FoliaType.hintLineHeight,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(FoliaContributor.findGap))
                            ProfileLink(
                                person = person,
                                fontSize = FoliaType.large,
                                lineHeight = FoliaType.largeLineHeight,
                                onClick = { openExternal(person) },
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .widthIn(max = FoliaContributor.consoleMaxWidth)
                            .clip(FoliaContributor.promptShape)
                            .background(FoliaContributor.promptFill)
                            .border(
                                FoliaControl.hairline,
                                FoliaContributor.promptBorder,
                                FoliaContributor.promptShape,
                            )
                            .padding(
                                horizontal = FoliaContributor.feedbackPaddingH,
                                vertical = FoliaContributor.promptPaddingVCompact,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                    ) {
                        Icon(
                            imageVector = FoliaIcons.AutoAwesome,
                            contentDescription = null,
                            tint = FoliaContributor.ink,
                            modifier = Modifier.size(FoliaContributor.doneIcon),
                        )
                        Text(
                            text = "全部点亮，感谢每一位贡献者！",
                            color = FoliaContributor.ink,
                            fontSize = FoliaType.rowEmphasis,
                            lineHeight = FoliaType.rowLineHeight,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        FoliaButton(
                            onClick = { replay() },
                            text = "再玩一次",
                            icon = FoliaIcons.Refresh,
                            variant = FoliaButtonVariant.Quiet,
                            contentColor = FoliaContributor.mint,
                            iconSize = FoliaContributor.replayIcon,
                            textSize = FoliaType.rowEmphasis,
                        )
                    }
                }

                // 反馈条：没点过时是玩法提示；点过之后显示「再找找 / 勾 + 点到的人」。
                Row(
                    modifier = Modifier
                        .clip(FoliaContributor.feedbackShape)
                        .background(FoliaContributor.promptFill)
                        .border(
                            FoliaControl.hairline,
                            FoliaContributor.promptBorder,
                            FoliaContributor.feedbackShape,
                        )
                        .padding(
                            horizontal = FoliaContributor.feedbackPaddingH,
                            vertical = FoliaContributor.feedbackPaddingV,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FoliaContributor.feedbackGap),
                ) {
                    val currentPicked = picked
                    if (currentPicked == null) {
                        Icon(
                            imageVector = FoliaIcons.Move,
                            contentDescription = null,
                            tint = FoliaContributor.ink,
                            modifier = Modifier.size(FoliaContributor.moveIcon),
                        )
                        Text(
                            text = "拖动找头像，双击墙上头像查看主页",
                            color = FoliaContributor.ink,
                            fontSize = FoliaType.row,
                            lineHeight = FoliaType.rowLineHeight,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        if (miss) {
                            Text(
                                text = "再找找",
                                color = FoliaContributor.amber200,
                                fontSize = FoliaType.row,
                                lineHeight = FoliaType.rowLineHeight,
                                fontWeight = FontWeight.SemiBold,
                            )
                        } else {
                            Icon(
                                imageVector = FoliaIcons.Check,
                                contentDescription = "点中了",
                                tint = FoliaContributor.mint,
                                modifier = Modifier.size(FoliaContributor.checkIcon),
                            )
                        }
                        ProfileLink(
                            person = people[currentPicked],
                            fontSize = FoliaType.row,
                            lineHeight = FoliaType.rowLineHeight,
                            onClick = { openExternal(people[currentPicked]) },
                        )
                    }
                }
            }
        }
    }

    // ---- 名单弹窗（对应上游 ThemedDialog + Roster）----
    if (showRoster) {
        ContributorRosterSheet(
            people = people,
            lit = lit,
            loadAvatar = loadAvatar,
            onOpenProfile = { openExternal(it) },
            onDismiss = { showRoster = false },
        )
    }

    // ---- 墙上头像双击打开主页确认（对应上游 `onProfile` → ConfirmDialog）----
    val profileIndex = profile
    val profilePerson = profileIndex?.let { people.getOrNull(it) }
    val profileUrl = profilePerson?.url
    if (profilePerson != null && !profileUrl.isNullOrBlank()) {
        FoliaConfirmDialog(
            open = true,
            title = "打开 ${profilePerson.name} 的主页",
            description = profileUrl,
            confirmText = "确定",
            onConfirm = {
                SystemActions.openUrl(context, profileUrl)
                profile = null
            },
            onDismissRequest = { profile = null },
        )
    }
}

/** 头像墙的副本布局：每份都把名单洗一遍，同一人出现多次且共享点亮状态。 */
private class ContributorWallData(
    val wall: List<Int>,
    /** `positions[index]`：这个人在墙上每个副本里的格子下标（升序）。 */
    val positions: Array<IntArray>,
)

private const val WALL_COPIES = 3

private fun buildWall(count: Int): ContributorWallData {
    if (count <= 0) return ContributorWallData(emptyList(), emptyArray())
    val copies = List(WALL_COPIES) { makeContributorOrder(count) }
    val positions = Array(count) { IntArray(WALL_COPIES) }
    copies.forEachIndexed { copy, order ->
        order.forEachIndexed { place, index ->
            positions[index][copy] = copy * count + place
        }
    }
    return ContributorWallData(copies.flatten(), positions)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContributorTile(
    person: ProjectContributor,
    index: Int,
    lit: Boolean,
    hinted: Boolean,
    avatarPx: Int,
    loadAvatar: suspend (String, Int) -> Bitmap?,
    onPick: () -> Unit,
    onProfile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = when {
        hinted -> FoliaContributor.amber
        lit -> FoliaContributor.mintBright
        else -> FoliaContributor.tileLine
    }
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .combinedClickable(onClick = onPick, onDoubleClick = onProfile)
            .border(
                width = if (hinted || lit) FoliaContributor.tileBorderActive else FoliaContributor.tileBorder,
                color = borderColor,
                shape = RectangleShape,
            ),
    ) {
        ContributorPortrait(
            index = index,
            person = person,
            avatarPx = avatarPx,
            loadAvatar = loadAvatar,
            modifier = Modifier.fillMaxSize(),
        )
        if (lit) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(FoliaContributor.tileBadgeInset)
                    .clip(FoliaRadius.pill)
                    .background(FoliaContributor.mintBright)
                    .padding(FoliaContributor.tileBadgePadding),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = FoliaIcons.Star,
                    contentDescription = "已点亮",
                    tint = FoliaContributor.mintDeep,
                    modifier = Modifier.size(FoliaContributor.tileStar),
                )
            }
        }
    }
}

/**
 * 头像（对应上游 `Portrait`）：按名单下标分配渐变色底，中间是姓名首字 + 两位编号；
 * 网络头像加载成功后覆盖在上面，失败（或离线）时自然露出底色与首字，不画裂图。
 */
@Composable
private fun ContributorPortrait(
    index: Int,
    person: ProjectContributor,
    avatarPx: Int,
    loadAvatar: suspend (String, Int) -> Bitmap? = { url, sizePx -> CoverRepository.loadUrl(url, sizePx) },
    modifier: Modifier = Modifier,
) {
    val hue = (index * FoliaContributor.hueStep) % 360f
    val brush = remember(index) {
        Brush.linearGradient(
            listOf(
                androidx.compose.ui.graphics.Color.hsl(hue, FoliaContributor.satA, FoliaContributor.lightA),
                androidx.compose.ui.graphics.Color.hsl(
                    (hue + FoliaContributor.hueOffset) % 360f,
                    FoliaContributor.satB,
                    FoliaContributor.lightB,
                ),
            ),
        )
    }
    val initial = remember(person.name) {
        val trimmed = person.name.trim()
        if (trimmed.isEmpty()) "?" else {
            runCatching { String(Character.toChars(trimmed.codePointAt(0))).uppercase() }.getOrDefault("?")
        }
    }
    val avatarUrl = person.avatar
    val avatar by produceState<Bitmap?>(initialValue = null, key1 = avatarUrl, key2 = avatarPx) {
        value = avatarUrl?.takeIf { it.isNotBlank() }?.let { url ->
            runCatching { loadAvatar(url, avatarPx) }.getOrNull()
        }
    }
    Box(
        modifier = modifier.background(brush),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = initial,
                color = FoliaContributor.ink,
                fontSize = FoliaType.portraitInitial,
                lineHeight = FoliaType.portraitInitialLineHeight,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                text = (index + 1).toString().padStart(2, '0'),
                color = FoliaContributor.ink.copy(alpha = 0.8f),
                fontSize = FoliaType.portraitNumber,
                lineHeight = FoliaType.portraitNumberLineHeight,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
            )
        }
        val bitmap = avatar
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** 名字 + 外链箭头（对应上游 `Profile`）：有主页时点名字直接外链，没主页只显示名字。 */
@Composable
private fun ProfileLink(
    person: ProjectContributor,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    onClick: () -> Unit,
) {
    val hasUrl = !person.url.isNullOrBlank()
    Row(
        modifier = if (hasUrl) {
            Modifier
                .clip(RoundedCornerShape(FoliaRadius.md))
                .foliaClickable(onClick = onClick)
        } else {
            Modifier
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
    ) {
        Text(
            text = person.name,
            color = FoliaContributor.ink,
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (hasUrl) {
            Icon(
                imageVector = FoliaIcons.OpenPlayer,
                contentDescription = "打开 ${person.name} 的主页",
                tint = FoliaContributor.mint,
                modifier = Modifier.size(FoliaContributor.profileIcon),
            )
        }
    }
}

/** 贡献者名单弹窗：搜索昵称 / GitHub 账号，点一行直接打开主页，已点亮的人带星。 */
@Composable
private fun ContributorRosterSheet(
    people: List<ProjectContributor>,
    lit: Set<Int>,
    loadAvatar: suspend (String, Int) -> Bitmap?,
    onOpenProfile: (ProjectContributor) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    var search by remember { mutableStateOf("") }
    val searchFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { searchFocus.requestFocus() }
    }
    val query = search.trim().lowercase()
    val matches = remember(query, people) {
        people.mapIndexedNotNull { index, person ->
            if (query.isEmpty() || "${person.name} @${person.login.orEmpty()}".lowercase().contains(query)) {
                index to person
            } else {
                null
            }
        }
    }
    FoliaSheet(
        open = true,
        onDismissRequest = onDismiss,
        title = "贡献者名单",
        size = FoliaSheetSize.M,
        fill = true,
        autoFocus = false,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            FoliaTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "搜索昵称或 GitHub 账号",
                height = FoliaControl.searchFieldHeight,
                leadingIcon = FoliaIcons.Search,
                contentDescription = "搜索昵称或 GitHub 账号",
                focusRequester = searchFocus,
            )
            Spacer(Modifier.height(FoliaSpacing.md))
            if (matches.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "未找到相关结果",
                        color = colors.primary,
                        fontSize = FoliaType.rowEmphasis,
                        lineHeight = FoliaType.rowLineHeight,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    items(
                        items = matches,
                        key = { it.first },
                    ) { (index, person) ->
                        FoliaListRow(
                            title = person.name,
                            subtitle = person.login
                                ?.takeIf { it.isNotBlank() && it != person.name }
                                ?.let { "@$it" },
                            leading = {
                                Box(
                                    modifier = Modifier
                                        .size(FoliaContributor.rosterAvatarSize)
                                        .clip(RoundedCornerShape(FoliaRadius.md)),
                                ) {
                                    ContributorPortrait(
                                        index = index,
                                        person = person,
                                        avatarPx = FoliaContributor.rosterAvatarPx,
                                        loadAvatar = loadAvatar,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            },
                            trailing = if (index in lit) {
                                {
                                    Icon(
                                        imageVector = FoliaIcons.Star,
                                        contentDescription = "已点亮",
                                        tint = FoliaContributor.mintBright,
                                        modifier = Modifier.size(FoliaContributor.tileStarRoster),
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = if (!person.url.isNullOrBlank()) {
                                { onOpenProfile(person) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }
}
