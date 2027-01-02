package dev.folia.player.ui.update

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.player.platform.AppReleaseAsset
import dev.folia.player.platform.AppReleaseInfo
import dev.folia.player.platform.AppUpdate
import dev.folia.player.platform.AppUpdateCheckResult
import dev.folia.player.platform.SystemActions
import dev.folia.player.platform.UpdateCenter
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaSpinner
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaTheme
import java.util.Locale

/**
 * 安卓「版本更新」这一块（对照 sonnet `AndroidUpdatePanel.tsx`）：状态、下载进度、
 * 下载 / 安装都在一处，但自己不带框 —— 设置页里它长在「版本」那张卡里，
 * 启动弹窗里它长在弹窗正文里，两处共用 [UpdateCenter] 的同一份状态。
 *
 * 布局照 sonnet：
 *   ┌ 状态（发现新版本 v0.2.2 · 19.5 MB）┐
 *   │          【 大按钮 】                │  ← 检查 / 下载 / 进度 / 安装 都长在它身上
 *   │  失败原因、授权提示等小字            │
 *   │  打开发布页 · 更新内容               │
 *   └───────────────────────────────────┘
 * 一个按钮跟着状态变脸（同一位置永远是「下一步该干什么」），而不是让人在三四个小按钮里挑。
 */
@Composable
fun AndroidUpdatePanel(
    viewModel: UpdateViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = FoliaTheme.colors
    val context = LocalContext.current

    val result = state.result
    val release: AppReleaseInfo? = when (result) {
        is AppUpdateCheckResult.UpdateAvailable -> result.release
        is AppUpdateCheckResult.UpToDate -> result.release
        else -> null
    }
    val isAvailable = result is AppUpdateCheckResult.UpdateAvailable
    val apk = (result as? AppUpdateCheckResult.UpdateAvailable)?.release?.apk
    val downloading = state.phase as? UpdateCenter.DownloadPhase.Downloading
    val isDownloading = downloading != null
    val isIgnored = isAvailable && viewModel.isVersionIgnored(release?.version)
    val percent = (downloading?.percent ?: 0).coerceAtLeast(0)
    val hasPercent = downloading != null && downloading.percent >= 0

    // 大按钮在这一刻该干什么。只有这几种，互斥。
    val action = when {
        state.isChecking -> UpdateAction.Checking
        isDownloading -> UpdateAction.Downloading
        state.phase is UpdateCenter.DownloadPhase.Downloaded -> UpdateAction.Install
        isAvailable -> if (state.phase is UpdateCenter.DownloadPhase.Failed) {
            UpdateAction.RetryDownload
        } else {
            UpdateAction.Download
        }
        else -> UpdateAction.Check
    }
    val isHighlight = action == UpdateAction.Install ||
        (isAvailable && state.phase !is UpdateCenter.DownloadPhase.Failed)
    val isFailed = state.phase is UpdateCenter.DownloadPhase.Failed || result is AppUpdateCheckResult.Failed

    val statusText = when {
        state.isChecking -> "检查中"
        isDownloading -> "下载中"
        state.phase is UpdateCenter.DownloadPhase.Downloaded -> "下载完成"
        state.phase is UpdateCenter.DownloadPhase.Failed && isAvailable -> "更新包还没下完"
        result is AppUpdateCheckResult.UpdateAvailable -> "发现新版本 v${result.release.version}"
        result is AppUpdateCheckResult.UpToDate -> "已是最新版本 v${result.currentVersion}"
        result is AppUpdateCheckResult.Failed -> updateFailureLabel(result.message)
        else -> "版本更新"
    }

    val subtitle: String? = when {
        state.isChecking -> "正在联系更新服务器…"
        isAvailable && release != null -> {
            val size = release.apk?.sizeBytes?.takeIf { it > 0L }?.let(::formatUpdateSize).orEmpty()
            if (size.isNotEmpty()) "最新版本 v${release.version} · $size" else "最新版本 v${release.version}"
        }
        state.phase is UpdateCenter.DownloadPhase.Downloaded && release != null -> {
            "v${release.version} 已下载到应用私有目录"
        }
        result is AppUpdateCheckResult.UpToDate -> null
        release != null -> "当前版本 v${result?.currentVersion ?: release.version}"
        else -> null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        // ---- 状态行：图标 + 状态 + 一行说明 ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val iconTint = if (isFailed || isHighlight) colors.warn else colors.primary.copy(alpha = 0.5f)
            Box(
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(14.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (state.isChecking || isDownloading) {
                    FoliaSpinner(size = 14.dp, strokeWidth = 1.5.dp, color = iconTint)
                } else {
                    Icon(
                        imageVector = when {
                            state.phase is UpdateCenter.DownloadPhase.Downloaded -> FoliaIcons.CircleCheckBig
                            isFailed -> FoliaIcons.CircleAlert
                            else -> FoliaIcons.CircleArrowUp
                        },
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = statusText,
                    color = if (isHighlight) colors.warn else colors.primary.copy(alpha = 0.7f),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        color = colors.textSecondary.fade(0.55f),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                }
            }
        }

        // ---- 唯一的按钮：检查 → 下载 → 进度 → 安装，全部长在同一个位置 ----
        UpdatePrimaryButton(
            action = action,
            enabled = action != UpdateAction.Checking && action != UpdateAction.Downloading,
            percent = percent,
            hasPercent = hasPercent,
            downloading = downloading,
            apk = apk,
            result = result,
            onClick = {
                when (action) {
                    UpdateAction.Install -> viewModel.install()
                    UpdateAction.Download, UpdateAction.RetryDownload -> viewModel.startDownload()
                    UpdateAction.Check -> viewModel.refreshCheck()
                    UpdateAction.Checking, UpdateAction.Downloading -> Unit
                }
            },
        )

        // ---- 失败原因 / 提示小字 ----
        val phaseError = (state.phase as? UpdateCenter.DownloadPhase.Failed)?.message
        if (phaseError != null) {
            PanelNote(
                text = updateFailureLabel(phaseError),
                showIcon = true,
                color = colors.warn.copy(alpha = 0.9f),
            )
        }
        if (result is AppUpdateCheckResult.Failed) {
            PanelNote(
                text = "检查更新需要能访问更新服务器，网络对不上时可以先用上面那个发布页入口。",
                showIcon = true,
                color = colors.textSecondary.fade(0.6f),
            )
        }
        if (state.installNotice == UpdateCenter.InstallNotice.PermissionRequired) {
            PanelNote(
                text = "已打开「允许来自此来源的应用」设置页，授权后回到这里再点一次「立即安装」。",
                showIcon = true,
                color = colors.warn.copy(alpha = 0.9f),
            )
        }
        if (isIgnored) {
            PanelNote(
                text = "已忽略这个版本，启动时不再提示；想装的话随时可以在这里点。",
                showIcon = false,
                color = colors.textSecondary.fade(0.55f),
            )
        }
        if (isAvailable) {
            PanelNote(
                text = "更新包会先下载到应用私有目录，下完在这里点「立即安装」，由系统安装器接手 —— Android 不允许应用自己静默装更新。",
                showIcon = false,
                color = colors.textSecondary.fade(0.55f),
            )
        }

        // ---- 打开发布页 ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            Row(
                modifier = Modifier
                    .alpha(0.65f)
                    .clip(RoundedCornerShape(8.dp))
                    .foliaClickable {
                        SystemActions.openUrl(context, release?.pageUrl ?: AppUpdate.RELEASES_PAGE)
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = FoliaIcons.OpenInNew,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(11.dp),
                )
                Text(
                    text = "打开发布页",
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
            }
        }

        // ---- 更新内容（默认折叠）----
        val notes = release?.let { info -> info.notes.takeIf { it.isNotBlank() }?.let { info to it } }
        if (notes != null) {
            UpdateNotes(notes = notes.second, version = notes.first.version)
        }
    }
}

/** 面板大按钮的几种形态（对应 sonnet `action` 的六个取值）。 */
private enum class UpdateAction { Checking, Downloading, Install, Download, RetryDownload, Check }

/**
 * 一个框里那颗唯一的按钮：检查 → 下载 → 进度 → 安装。
 * 安装态为琥珀底黑字；其余为淡底 + 1dp 描边；下载中在按钮里铺一条进度填充。
 */
@Composable
private fun UpdatePrimaryButton(
    action: UpdateAction,
    enabled: Boolean,
    percent: Int,
    hasPercent: Boolean,
    downloading: UpdateCenter.DownloadPhase.Downloading?,
    apk: AppReleaseAsset?,
    result: AppUpdateCheckResult?,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(12.dp)
    val isInstall = action == UpdateAction.Install
    val container = if (isInstall) colors.warn else colors.fill
    val contentColor = if (isInstall) Color.Black else colors.primary

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.8f)
            .clip(shape)
            .background(container)
            .then(if (isInstall) Modifier else Modifier.border(1.dp, colors.line2, shape))
            .foliaClickable(enabled = enabled, onClick = onClick),
    ) {
        if (action == UpdateAction.Downloading) {
            DownloadProgressFill(
                modifier = Modifier.matchParentSize(),
                percent = percent,
                hasPercent = hasPercent,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val iconSize = 14.dp
            when (action) {
                UpdateAction.Checking -> {
                    FoliaSpinner(size = iconSize, strokeWidth = 1.5.dp, color = contentColor)
                    Spacer(Modifier.size(6.dp))
                }
                UpdateAction.Download -> {
                    Icon(
                        imageVector = FoliaIcons.Download,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(iconSize),
                    )
                    Spacer(Modifier.size(6.dp))
                }
                UpdateAction.RetryDownload -> {
                    Icon(
                        imageVector = FoliaIcons.Refresh,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(iconSize),
                    )
                    Spacer(Modifier.size(6.dp))
                }
                UpdateAction.Install -> {
                    Icon(
                        imageVector = FoliaIcons.CircleCheckBig,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(iconSize),
                    )
                    Spacer(Modifier.size(6.dp))
                }
                UpdateAction.Check -> {
                    Icon(
                        imageVector = FoliaIcons.Refresh,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(iconSize),
                    )
                    Spacer(Modifier.size(6.dp))
                }
                UpdateAction.Downloading -> Unit
            }
            Text(
                text = buttonLabel(action, percent, hasPercent, downloading, apk, result),
                color = contentColor,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

private fun buttonLabel(
    action: UpdateAction,
    percent: Int,
    hasPercent: Boolean,
    downloading: UpdateCenter.DownloadPhase.Downloading?,
    apk: AppReleaseAsset?,
    result: AppUpdateCheckResult?,
): String = when (action) {
    UpdateAction.Checking -> "检查中"
    UpdateAction.Downloading -> when {
        downloading == null -> "下载中"
        hasPercent -> {
            val total = if (downloading.totalBytes > 0L) {
                " / ${formatUpdateSize(downloading.totalBytes)}"
            } else {
                ""
            }
            "下载中 $percent% · ${formatUpdateSize(downloading.receivedBytes)}$total"
        }
        else -> "下载中 ${formatUpdateSize(downloading.receivedBytes)}"
    }
    UpdateAction.Download ->
        if (apk != null && apk.sizeBytes > 0L) "下载更新 · ${formatUpdateSize(apk.sizeBytes)}" else "下载更新"
    UpdateAction.RetryDownload -> "重新下载"
    UpdateAction.Install -> "立即安装"
    UpdateAction.Check -> if (result != null) "重新检查" else "检查更新"
}

/**
 * 下载中铺在按钮底下的进度填充。
 * 总量已知时按百分比过渡加宽；总量未知（percent = -1）时整条淡入淡出地呼吸。
 */
@Composable
private fun DownloadProgressFill(
    modifier: Modifier = Modifier,
    percent: Int,
    hasPercent: Boolean,
) {
    val colors = FoliaTheme.colors
    if (hasPercent) {
        val fraction by animateFloatAsState(
            targetValue = percent.coerceIn(0, 100) / 100f,
            animationSpec = tween(durationMillis = 150),
            label = "updateDownloadProgress",
        )
        Box(modifier = modifier) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .background(colors.primary.copy(alpha = 0.2f)),
            )
        }
    } else {
        val transition = rememberInfiniteTransition(label = "updateDownloadPulse")
        val pulse by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.15f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 800),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "updateDownloadPulseAlpha",
        )
        Box(modifier = modifier.background(colors.primary.copy(alpha = pulse)))
    }
}

/** 面板里的一行小字（失败原因 / 提示）。对应 sonnet 里那几段 `mt-2 text-[11px]` 的 `<p>`。 */
@Composable
private fun PanelNote(
    text: String,
    showIcon: Boolean,
    color: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showIcon) {
            Icon(
                imageVector = FoliaIcons.CircleAlert,
                contentDescription = null,
                tint = color,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(11.dp),
            )
        }
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 可折叠的「更新内容」：默认收起，展开后内容区最高 160dp、内部滚动。 */
@Composable
private fun UpdateNotes(notes: String, version: String) {
    val colors = FoliaTheme.colors
    var expanded by remember(version) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "更新内容",
            color = colors.textSecondary.fade(0.6f),
            fontSize = 11.sp,
            lineHeight = 15.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .foliaClickable { expanded = !expanded }
                .padding(horizontal = 4.dp, vertical = 2.dp),
        )
        if (expanded) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .heightIn(max = 160.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.fill)
                    .border(1.dp, colors.line2, RoundedCornerShape(12.dp)),
            ) {
                Text(
                    text = notes,
                    color = colors.textSecondary.fade(0.7f),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(8.dp),
                )
            }
        }
    }
}

/** 失败码 → 文案（与 sonnet `failureKeyOf` 的 key 一一对应）。 */
private fun updateFailureLabel(message: String): String = when (message) {
    "manifest-missing" -> "拿不到版本清单（地址变了或还没上传）"
    "rate-limited" -> "更新服务暂时不可用（请求过于频繁或网络不通），请稍后再试，或直接去发布页下载。"
    "timeout" -> "连接更新服务器超时"
    "empty-manifest" -> "版本清单是空的或格式不对"
    "no-apk" -> "版本清单里没有可安装的 APK"
    "download-timeout" -> "下载超时，请检查网络后重试"
    "download-http-error" -> "下载链接失效（403 / 404），请联系更新包提供者"
    "download-no-space" -> "存储空间不足，请清理后重试"
    "download-file-error" -> "无法写入安装包文件，请重试"
    "download-failed" -> "下载更新包失败，请重试"
    else -> "检查失败"
}

/** 把字节数写成人话，安装包尺寸没必要精确到个位（sonnet `formatSize`）。 */
private fun formatUpdateSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    return String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
}

/** CSS `opacity` 叠在本身带 alpha 的语义色上：按比例乘 alpha。 */
private fun Color.fade(fraction: Float): Color = copy(alpha = alpha * fraction)
