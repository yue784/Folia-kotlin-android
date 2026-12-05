package dev.folia.player.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import dev.folia.domain.model.OnlineAuthUser
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaAuth
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 首页账号入口（sonnet `SwitcherPill.tsx:121-137`）。
 *
 * sonnet 在首页画的是「平台那一列 / 账号胶囊」：没人登录时只有平台记号，
 * 登录后是头像 + 平台角标；点它打开登录窗口。这里保留同一套形态与尺寸
 * （26dp 圆角、40dp 记号、`bg-[--st-menu]` 底），只是把「展开的名字」改成常显——
 * 触屏没有 hover，名字收起来就没人知道那块能点。
 *
 * 登录失效（`ranOut`）不在这一轮：目前没有「凭证过期」的检测，
 * 不能凭空画一个黄点（那会是假状态）。
 */
@Composable
fun HomeAccountPill(
    user: OnlineAuthUser?,
    onOpenLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = modifier
            .shadow(
                elevation = FoliaAuth.switcherShadow,
                shape = RoundedCornerShape(FoliaAuth.switcherRadius),
                clip = false,
            )
            .clip(RoundedCornerShape(FoliaAuth.switcherRadius))
            .background(colors.menu)
            .border(FoliaAuth.hairline, colors.line, RoundedCornerShape(FoliaAuth.switcherRadius))
            .foliaClickable(onClick = onOpenLogin)
            .padding(FoliaAuth.switcherPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (user != null) {
            AccountPicture(user = user, size = FoliaAuth.switcherMark)
        } else {
            PlatformMark(size = FoliaAuth.switcherMark)
        }
        Text(
            text = user?.nickname?.takeIf { it.isNotBlank() } ?: "登录",
            color = colors.primary,
            fontSize = FoliaType.hint,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(
                    start = FoliaAuth.switcherLabelStart,
                    end = FoliaAuth.switcherLabelEnd,
                )
                // 名字再长也不能把搜索框挤没（SwitcherPill.tsx:134 `max-w-[180px]` 的手机档）。
                .widthIn(max = FoliaAuth.switcherLabelMaxWidth),
        )
    }
}
