package dev.folia.player.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowUpRight
import com.composables.icons.lucide.Captions
import com.composables.icons.lucide.ChartBar
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.BookmarkPlus
import com.composables.icons.lucide.Blend
import com.composables.icons.lucide.CircleHelp
import com.composables.icons.lucide.Command
import com.composables.icons.lucide.Crosshair
import com.composables.icons.lucide.House
import com.composables.icons.lucide.Route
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
import com.composables.icons.lucide.AlignLeft
import com.composables.icons.lucide.Aperture
import com.composables.icons.lucide.AudioWaveform
import com.composables.icons.lucide.Columns3
import com.composables.icons.lucide.Cone
import com.composables.icons.lucide.Contrast
import com.composables.icons.lucide.Frame
import com.composables.icons.lucide.GalleryHorizontal
import com.composables.icons.lucide.Ghost
import com.composables.icons.lucide.Highlighter
import com.composables.icons.lucide.ImagePlus
import com.composables.icons.lucide.Orbit
import com.composables.icons.lucide.PenLine
import com.composables.icons.lucide.Scan
import com.composables.icons.lucide.Scissors
import com.composables.icons.lucide.SeparatorVertical
import com.composables.icons.lucide.Smile
import com.composables.icons.lucide.Spline
import com.composables.icons.lucide.Square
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
import com.composables.icons.lucide.Users
import com.composables.icons.lucide.Move
import com.composables.icons.lucide.Volume1
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.VolumeX
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Zap
import com.composables.icons.lucide.AlignCenter
import com.composables.icons.lucide.Boxes
import com.composables.icons.lucide.Clock3
import com.composables.icons.lucide.CloudFog
import com.composables.icons.lucide.Feather
import com.composables.icons.lucide.Focus
import com.composables.icons.lucide.Gamepad2
import com.composables.icons.lucide.Italic
import com.composables.icons.lucide.LayoutTemplate
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.RotateCw
import com.composables.icons.lucide.Rows3
import com.composables.icons.lucide.ScrollText
import com.composables.icons.lucide.Shapes
import com.composables.icons.lucide.WandSparkles
import com.composables.icons.lucide.Wind
import com.composables.icons.lucide.Compass
import com.composables.icons.lucide.ListFilter
import com.composables.icons.lucide.FoldHorizontal
import com.composables.icons.lucide.FolderTree
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.BrickWall
import com.composables.icons.lucide.Radio
import com.composables.icons.lucide.Hash
import com.composables.icons.lucide.CalendarPlus
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.MonitorPlay
import com.composables.icons.lucide.List
import com.composables.icons.lucide.ListX
import com.composables.icons.lucide.MicVocal
import com.composables.icons.lucide.DiscAlbum
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.CircleArrowUp
import com.composables.icons.lucide.CircleCheckBig
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Undo2
import com.composables.icons.lucide.Redo2
import com.composables.icons.lucide.ArrowUpNarrowWide
import com.composables.icons.lucide.ArrowDownWideNarrow
import com.composables.icons.lucide.Disc
import com.composables.icons.lucide.FileAudio
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.ListEnd
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Save
import com.composables.icons.lucide.Crown
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Sparkle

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
    /** 面板歌曲操作行的「回到首页」。 */
    val Home: ImageVector get() = Lucide.House
    /** 面板歌曲操作行的「定位正在播放」（sonnet `Crosshair`）。 */
    val Crosshair: ImageVector get() = Lucide.Crosshair
    /** 胶囊快捷行 / 滑轨的「命令面板」。 */
    val Command: ImageVector get() = Lucide.Command
    /** 声音格「混合 / 智能过渡 / 背景透明」等开关。 */
    val Blend: ImageVector get() = Lucide.Blend
    /** 链路格。 */
    val Route: ImageVector get() = Lucide.Route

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
    /** 「墙面形态」（Lattice 面板：海报墙 / 电台墙，`GalleryHorizontal`）。 */
    val GalleryHorizontal: ImageVector get() = Lucide.GalleryHorizontal
    /** 「切歌时自动聚焦」（Lattice 面板，`Focus`）。 */
    val Focus: ImageVector get() = Lucide.Focus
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

    /** 实心红心（major `LikeButton`：点亮时 `fill=currentColor`，线框仍是同一颗 lucide 心形）。 */
    val FavoriteFilled: ImageVector get() = favoriteFilledIcon
    val VolumeUp: ImageVector get() = Lucide.Volume2
    /** 低音量（sonnet `Volume1`，音量低于一半时的喇叭）。 */
    val VolumeLow: ImageVector get() = Lucide.Volume1
    val VolumeOff: ImageVector get() = Lucide.VolumeX

    // ---- 歌词样式字形 / 背景布局（控制页步进行右侧的 18dp 小字形，与 sonnet modeGlyphs 对应）----
    /** 莫奈（曼陀林？不：莫奈 = 径向星芒）。 */
    val StyleMonet: ImageVector get() = Lucide.Sparkles
    val StyleClassic: ImageVector get() = Lucide.Wind
    val StyleStill: ImageVector get() = Lucide.AlignCenter
    val StyleTilt: ImageVector get() = Lucide.Italic
    val StylePartita: ImageVector get() = Lucide.Rows3
    val StyleCadenza: ImageVector get() = Lucide.Focus
    val StyleCladdagh: ImageVector get() = Lucide.RotateCw
    val StyleCappella: ImageVector get() = Lucide.MessageCircle
    val StyleFume: ImageVector get() = Lucide.ScrollText
    val StylePendolo: ImageVector get() = Lucide.Clock3
    val StyleNebbia: ImageVector get() = Lucide.CloudFog
    val StyleHanabi: ImageVector get() = Lucide.WandSparkles
    val StyleLumiere: ImageVector get() = Lucide.Lightbulb
    val StyleSonnet: ImageVector get() = Lucide.LayoutTemplate
    val StyleTempera: ImageVector get() = Lucide.Shapes
    val StyleDiorama: ImageVector get() = Lucide.Boxes
    val StyleTune: ImageVector get() = Lucide.Gamepad2
    /** 米偌（上游 `miro/entry.tsx` 的 glyph：两道流动细线 + 一支笔）。 */
    val StyleMiro: ImageVector get() = miroStyleIcon
    /** 背景布局：整幅铺满（叠层）/ 半屏图（斜切分栏）。 */
    val BackgroundFull: ImageVector get() = Lucide.Layers3
    val BackgroundHalf: ImageVector get() = Lucide.Feather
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
    /** 歌词时间轴（major `ChartBar`）。 */
    val ChartBar: ImageVector get() = Lucide.ChartBar
    /** 帮助页的贡献者入口（major `Users`）。 */
    val Users: ImageVector get() = Lucide.Users
    /** 贡献者页反馈条的拖动提示（major `Move`）。 */
    val Move: ImageVector get() = Lucide.Move
    val Cloud: ImageVector get() = Lucide.Cloud
    val EditNote: ImageVector get() = Lucide.NotebookPen

    // —— Bravais 缝 / 首页分组 / 集合动作（major 对应 lucide 图标）——
    val ListFilter: ImageVector get() = Lucide.ListFilter
    val FoldHorizontal: ImageVector get() = Lucide.FoldHorizontal
    val Compass: ImageVector get() = Lucide.Compass
    val FolderTree: ImageVector get() = Lucide.FolderTree
    val EyeOff: ImageVector get() = Lucide.EyeOff
    val Eye: ImageVector get() = Lucide.Eye
    val BrickWall: ImageVector get() = Lucide.BrickWall
    val Radio: ImageVector get() = Lucide.Radio
    val Hash: ImageVector get() = Lucide.Hash
    val CalendarPlus: ImageVector get() = Lucide.CalendarPlus
    val History: ImageVector get() = Lucide.History
    val Plug: ImageVector get() = Lucide.Plug
    val MonitorPlay: ImageVector get() = Lucide.MonitorPlay
    val List: ImageVector get() = Lucide.List
    val ListX: ImageVector get() = Lucide.ListX
    val MicVocal: ImageVector get() = Lucide.MicVocal
    val DiscAlbum: ImageVector get() = Lucide.DiscAlbum
    val ArrowUp: ImageVector get() = Lucide.ArrowUp
    val ArrowDown: ImageVector get() = Lucide.ArrowDown
    /** 调整歌单顺序（major `FoliaGrid3DView` 的 `ArrowUpDown`）。 */
    val ArrowUpDown: ImageVector get() = Lucide.ArrowUpDown
    val CircleX: ImageVector get() = Lucide.CircleX
    val CircleCheck: ImageVector get() = Lucide.CircleCheck
    /** 版本更新面板：发现新版本（sonnet `ArrowUpCircle`）。 */
    val CircleArrowUp: ImageVector get() = Lucide.CircleArrowUp
    /** 版本更新面板：失败 / 警告（sonnet `AlertCircle`）。 */
    val CircleAlert: ImageVector get() = Lucide.CircleAlert
    /** 版本更新面板：下载完成 / 安装（sonnet `CheckCircle2`）。 */
    val CircleCheckBig: ImageVector get() = Lucide.CircleCheckBig
    /** 版本更新面板：下载更新（sonnet `Download`）。 */
    val Download: ImageVector get() = Lucide.Download
    val ListMusicIcon: ImageVector get() = Lucide.ListMusic

    /** 删除模式的撤销 / 重做（major `Undo2` / `Redo2`）。 */
    val Undo: ImageVector get() = Lucide.Undo2
    val Redo: ImageVector get() = Lucide.Redo2
    /** 本地文件夹排序的方向（major `ArrowUpNarrowWide` / `ArrowDownWideNarrow`）。 */
    val ArrowUpNarrowWide: ImageVector get() = Lucide.ArrowUpNarrowWide
    val ArrowDownWideNarrow: ImageVector get() = Lucide.ArrowDownWideNarrow

    // —— 面板 / 队列（对齐 major lucide 图标）——
    /** 面板封面页签 / 无封面占位（major `Disc`）。 */
    val Disc: ImageVector get() = Lucide.Disc
    val FileAudio: ImageVector get() = Lucide.FileAudio
    /** 面板歌词页签（major `FileText`）。 */
    val FileText: ImageVector get() = Lucide.FileText
    /** 歌词时间轴偏移步进器的减号。 */
    val Minus: ImageVector get() = Lucide.Minus
    /** 账户页签（major `AudioLines`）。 */
    val AudioLines: ImageVector get() = Lucide.AudioLines
    /** 队列行「移到队尾」（major `ListEnd`）。 */
    val ListEnd: ImageVector get() = Lucide.ListEnd
    val Trash2: ImageVector get() = Lucide.Trash2
    val Save: ImageVector get() = Lucide.Save
    val Crown: ImageVector get() = Lucide.Crown
    val RotateCcw: ImageVector get() = Lucide.RotateCcw
    val Pencil: ImageVector get() = Lucide.Pencil
    val Sparkle: ImageVector get() = Lucide.Sparkle
    /**
     * 循环关闭（major `RepeatOff`）。当前 lucide 版本未收录该图标，
     * 这里用同一套 lucide 路径数据（Repeat + 斜杠）按相同的 24 网格/圆头描边构造，
     * 保证与其它线性图标同形同重。
     */
    val RepeatOff: ImageVector get() = repeatOffIcon
    /** 雪花（米偌雪夜快捷开关；lucide `Snowflake` 同路径）。 */
    val Snowflake: ImageVector get() = snowflakeIcon


    // —— 背景与歌词样式快捷控件（上游 lucide 同名图标）——
    val Square: ImageVector get() = Lucide.Square
    val Cone: ImageVector get() = Lucide.Cone
    val Aperture: ImageVector get() = Lucide.Aperture
    val AlignLeft: ImageVector get() = Lucide.AlignLeft
    val AudioWaveform: ImageVector get() = Lucide.AudioWaveform
    val Frame: ImageVector get() = Lucide.Frame
    val Highlighter: ImageVector get() = Lucide.Highlighter
    val Ghost: ImageVector get() = Lucide.Ghost
    val Spline: ImageVector get() = Lucide.Spline
    val Scan: ImageVector get() = Lucide.Scan
    val SeparatorVertical: ImageVector get() = Lucide.SeparatorVertical
    val Columns3: ImageVector get() = Lucide.Columns3
    val Orbit: ImageVector get() = Lucide.Orbit
    val Contrast: ImageVector get() = Lucide.Contrast
    val Scissors: ImageVector get() = Lucide.Scissors
    val PenLine: ImageVector get() = Lucide.PenLine
    val ImagePlus: ImageVector get() = Lucide.ImagePlus
    val Smile: ImageVector get() = Lucide.Smile
    val Disc3: ImageVector get() = Lucide.Disc3
    val Sparkles: ImageVector get() = Lucide.Sparkles
    val Wind: ImageVector get() = Lucide.Wind
    val RotateCw: ImageVector get() = Lucide.RotateCw
    val WandSparkles: ImageVector get() = Lucide.WandSparkles

    private val favoriteFilledIcon: ImageVector by lazy {
        ImageVector.Builder(
            name = "HeartFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData = PathParser().parsePathString(
                "M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7Z",
            ).toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            fill = SolidColor(Color.Black),
        ).build()
    }

    private val miroStyleIcon: ImageVector by lazy {
        ImageVector.Builder(
            name = "Miro",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData = PathParser().parsePathString(
                "M3 15Q8 11 12 14T21 10M3 18Q8 14 12 17T21 13",
            ).toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            fill = SolidColor(Color.Transparent),
        ).addPath(
            pathData = PathParser().parsePathString(
                "M6 10l1-3 5-5 2 2-5 5z",
            ).toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            fill = SolidColor(Color.Transparent),
        ).build()
    }

    private val snowflakeIcon: ImageVector by lazy {
        ImageVector.Builder(
            name = "Snowflake",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData = PathParser().parsePathString(
                "M2 12h20M12 2v20M20 16l-4-4 4-4M4 8l4 4-4 4M16 4l-4 4-4-4M8 20l4-4 4 4",
            ).toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            fill = SolidColor(Color.Transparent),
        ).build()
    }

    private val repeatOffIcon: ImageVector by lazy {
        ImageVector.Builder(
            name = "RepeatOff",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData = PathParser().parsePathString(
                "M17 2l4 4-4 4 M3 11v-1a4 4 0 0 1 4-4h14 M7 22l-4-4 4-4 M21 13v1a4 4 0 0 1-4 4H3 M3 3l18 18",
            ).toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            fill = SolidColor(Color.Transparent),
        ).build()
    }
}
