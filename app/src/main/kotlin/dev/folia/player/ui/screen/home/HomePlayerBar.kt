package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.player.FloatingPlayerControls
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 底部播放条（业务组件，不属于任何一套 suite）。
 *
 * 抽成独立 composable 的唯一理由：grid 与 bravais 都要放它，但摆放方式不同
 * （grid 跟在内容列末尾，bravais 是悬浮在墙上的胶囊）。组件本身只认播放器状态，
 * 不认 suite——这正是「允许的共享」与「禁止的耦合」的分界线。
 *
 * 右侧的账户圆钮（[onOpenAccount]）是**网格主题的登录入口**（设计稿右下角那枚头像）：
 * 未登录画人形图标，登录后换成平台头像。墙面主题自己的竖栏里已有账户键，因此不传这个参数。
 */
@Composable
fun HomePlayerBar(
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
    /** 打开登录 / 账户窗口；null = 本主题不画账户钮（墙面主题由竖栏承担）。 */
    onOpenAccount: (() -> Unit)? = null,
    /** 已登录账号头像地址；空 = 画人形图标。 */
    accountAvatarUrl: String? = null,
    accountSignedIn: Boolean = false,
) {
    val playerViewModel: PlayerViewModel = hiltViewModel()
    val snapshot by playerViewModel.snapshot.collectAsStateWithLifecycle()
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FloatingPlayerControls(
            track = snapshot.currentTrack,
            snapshot = snapshot,
            onToggle = playerViewModel::togglePlayback,
            onSeek = playerViewModel::seekTo,
            onOpenPlayer = onOpenPlayer,
            modifier = Modifier.weight(1f),
        )
        if (onOpenAccount != null) {
            Spacer(Modifier.width(10.dp))
            AccountOrb(
                avatarUrl = accountAvatarUrl,
                signedIn = accountSignedIn,
                onClick = onOpenAccount,
                modifier = Modifier.offset(y = 4.dp),
            )
        }
    }
}

/** 圆形账户钮：登录后显示头像，未登录显示人形图标；与播放条同一套玻璃材质。 */
@Composable
private fun AccountOrb(
    avatarUrl: String?,
    signedIn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val avatar by produceState<Bitmap?>(initialValue = null, key1 = avatarUrl) {
        value = avatarUrl?.takeIf { it.isNotBlank() }?.let { RemoteCoverLoader.load(it, 128) }
    }
    val glass = if (colors.isDark) {
        FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_DARK)
    } else {
        FoliaPanelColors.capsuleLight.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_LIGHT)
    }
    Box(
        modifier = modifier
            .size(ORB_SIZE)
            .shadow(8.dp, CircleShape, clip = false)
            .clip(CircleShape)
            .background(glass)
            .border(
                1.dp,
                if (signedIn) colors.accent.copy(alpha = 0.55f) else {
                    if (colors.isDark) FoliaPanelColors.edgeDark else FoliaPanelColors.edgeLight
                },
                CircleShape,
            )
            .foliaClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = avatar
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "账户",
                modifier = Modifier.size(ORB_SIZE).clip(CircleShape),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                imageVector = FoliaIcons.Person,
                contentDescription = "账户",
                tint = colors.primary.copy(alpha = 0.72f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private val ORB_SIZE = 40.dp
