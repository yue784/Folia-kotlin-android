package dev.folia.player.ui.icons

import androidx.compose.ui.graphics.vector.ImageVector
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowUpRight
import com.composables.icons.lucide.Captions
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.BookmarkPlus
import com.composables.icons.lucide.CircleHelp
import com.composables.icons.lucide.Cloud
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.CornerDownLeft
import com.composables.icons.lucide.Disc3
import com.composables.icons.lucide.Ellipsis
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.Eraser
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.Heart
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Library
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.ListMusic
import com.composables.icons.lucide.ListPlus
import com.composables.icons.lucide.LocateFixed
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Map
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.Expand
import com.composables.icons.lucide.Menu
import com.composables.icons.lucide.Minimize
import com.composables.icons.lucide.Minimize2
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.NotebookPen
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.PanelsTopLeft
import com.composables.icons.lucide.Blinds
import com.composables.icons.lucide.Layers3
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Repeat
import com.composables.icons.lucide.Repeat1
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Settings2
import com.composables.icons.lucide.Shuffle
import com.composables.icons.lucide.SkipBack
import com.composables.icons.lucide.SkipForward
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.User
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.VolumeX
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Zap

/**
 * 图标单一入口（风格对齐 sonnet）。
 *
 * 原版是 lucide（线性、24 网格、stroke 2、圆头），而 Android 侧一直用 material 的**实心**
 * 图形——形状语言完全不同（实心块 vs 细线），这是两端「风格不像」的主因之一。
 * 这里换成同一套 lucide 路径数据，命名沿用原来的 material 名字，
 * 调用点只需把 `Icons.Filled.X` 换成 `FoliaIcons.X`，语义一目了然、diff 最小。
 *
 * 用法：`Icon(FoliaIcons.Play, contentDescription = ...)`。
 */
object FoliaIcons {
    val PlayArrow: ImageVector get() = Lucide.Play
    val Pause: ImageVector get() = Lucide.Pause
    val SkipNext: ImageVector get() = Lucide.SkipForward
    val SkipPrevious: ImageVector get() = Lucide.SkipBack
    val Shuffle: ImageVector get() = Lucide.Shuffle
    val Repeat: ImageVector get() = Lucide.Repeat
    val RepeatOne: ImageVector get() = Lucide.Repeat1

    val Close: ImageVector get() = Lucide.X
    val ArrowBack: ImageVector get() = Lucide.ArrowLeft
    val ChevronLeft: ImageVector get() = Lucide.ChevronLeft
    val ChevronRight: ImageVector get() = Lucide.ChevronRight
    val KeyboardArrowDown: ImageVector get() = Lucide.ChevronDown
    val KeyboardArrowUp: ImageVector get() = Lucide.ChevronUp
    val ArrowDownward: ImageVector get() = Lucide.ArrowDown
    val KeyboardReturn: ImageVector get() = Lucide.CornerDownLeft

    val Search: ImageVector get() = Lucide.Search
    val Settings: ImageVector get() = Lucide.Settings
    val Help: ImageVector get() = Lucide.CircleHelp
    /** 墙面工具按钮（sonnet `Settings2`：两条滑杆）。 */
    val Settings2: ImageVector get() = Lucide.Settings2
    val Tune: ImageVector get() = Lucide.SlidersHorizontal
    val Menu: ImageVector get() = Lucide.Menu
    val GridView: ImageVector get() = Lucide.LayoutGrid
    val Map: ImageVector get() = Lucide.Map
    val Folder: ImageVector get() = Lucide.Folder
    val LibraryMusic: ImageVector get() = Lucide.Library
    val Album: ImageVector get() = Lucide.Disc3
    val QueueMusic: ImageVector get() = Lucide.ListMusic
    /** 「队列拼贴 / 墙面」——sonnet 墙面工具面板的去处格（`PanelsTopLeft`）。 */
    val PanelsTopLeft: ImageVector get() = Lucide.PanelsTopLeft
    /** 「墙面外观 → 透光」（`Blinds`）。 */
    val Blinds: ImageVector get() = Lucide.Blinds
    /** 「海报聚焦叠色」（`Layers3`）。 */
    val Layers3: ImageVector get() = Lucide.Layers3
    val PlaylistAdd: ImageVector get() = Lucide.ListPlus
    val BookmarkAdd: ImageVector get() = Lucide.BookmarkPlus
    val Star: ImageVector get() = Lucide.Star
    val Add: ImageVector get() = Lucide.Plus
    val ClearAll: ImageVector get() = Lucide.Eraser

    val Person: ImageVector get() = Lucide.User
    val ExitToApp: ImageVector get() = Lucide.LogOut
    val OpenInNew: ImageVector get() = Lucide.ExternalLink
    val OpenInFull: ImageVector get() = Lucide.Maximize2
    /** 书脊顶部的「开合缝」四向箭头（sonnet 书脊顶部那颗 ✛）。 */
    val Expand: ImageVector get() = Lucide.Expand
    /** 展开态收回书脊。 */
    val Collapse: ImageVector get() = Lucide.Minimize
    /** 打开播放页（书脊底部的 ↗）。 */
    val OpenPlayer: ImageVector get() = Lucide.ArrowUpRight
    val CloseFullscreen: ImageVector get() = Lucide.Minimize2
    val ContentCopy: ImageVector get() = Lucide.Copy

    val Favorite: ImageVector get() = Lucide.Heart
    val FavoriteBorder: ImageVector get() = Lucide.Heart
    val VolumeUp: ImageVector get() = Lucide.Volume2
    val VolumeOff: ImageVector get() = Lucide.VolumeX
    val Timer: ImageVector get() = Lucide.Timer
    val MyLocation: ImageVector get() = Lucide.LocateFixed

    val MoreHoriz: ImageVector get() = Lucide.Ellipsis
    val MoreVert: ImageVector get() = Lucide.EllipsisVertical
    val Check: ImageVector get() = Lucide.Check

    val Bolt: ImageVector get() = Lucide.Zap
    val AutoAwesome: ImageVector get() = Lucide.Sparkles
    val WbSunny: ImageVector get() = Lucide.Sun
    val Nightlight: ImageVector get() = Lucide.Moon
    val BrightnessHigh: ImageVector get() = Lucide.Sun
    val Lightbulb: ImageVector get() = Lucide.Lightbulb
    val Palette: ImageVector get() = Lucide.Palette
    val Refresh: ImageVector get() = Lucide.RefreshCw
    val Subtitles: ImageVector get() = Lucide.Captions
    val Cloud: ImageVector get() = Lucide.Cloud
    val EditNote: ImageVector get() = Lucide.NotebookPen
}
