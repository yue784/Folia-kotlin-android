package dev.folia.player.ui.feature.bravais

/** 磁贴的内容种类（major `BravaisItemKind`）：决定叠页边 / 歌手双色调 / 徽标写法。 */
enum class BravaisCardKind {
    TRACK, PLAYLIST, ALBUM, FOLDER, ARTIST, ONLINE, OTHER,
}

/** 磁贴被点中时该做什么（动作卡已收进工具格 / 菜单，这里只保留普通打开）。 */
enum class BravaisCardAction { OPEN }

/**
 * bravais 卡片的 UI 模型（feature 不依赖 state 层类型，契约 03 号 §4）。
 *
 * 字段对齐 major `BravaisItem` 的展示部分：聚焦卡要的歌手 / 专辑 / 时长、
 * 磁贴要的种类 / 序号徽标 / 隐藏 / 删除 / 选中 / 不可用。
 */
data class BravaisCardUi(
    val id: String,
    val name: String,
    val subtitle: String,
    val tag: String,
    val coverAlbumId: Long,
    /** 在线集合的远端封面（本地为空，走 [coverAlbumId]）。 */
    val coverUrl: String? = null,
    val trackCount: Int,
    /** 曲目卡（集合页里的歌）：单击就地展开，再点播放；集合卡（歌单/专辑）单击进层。 */
    val isTrack: Boolean = false,
    /** 默认是内容卡；动作卡不参与「正在播放」对齐，也不对应任何集合。 */
    val action: BravaisCardAction = BravaisCardAction.OPEN,
    /** 种类：曲目默认 TRACK；集合 / 歌手由投影处标注。 */
    val kind: BravaisCardKind = if (isTrack) BravaisCardKind.TRACK else BravaisCardKind.OTHER,
    /** 聚焦卡的歌手行（major `artists`）。 */
    val artists: List<String> = emptyList(),
    /** 聚焦卡的专辑行（major `album`）。 */
    val album: String? = null,
    /** 聚焦卡的时长（如 `03:42`，major `durationLabel`）。 */
    val durationText: String? = null,
    /** 徽标是序号（集合页曲目 `01` / `02`）而不是种类文字（major `badgeIsIndex`）。 */
    val badgeIsIndex: Boolean = false,
    /** 首页歌单类卡片可隐藏（管理隐藏视图）：磁贴右上角的眼睛按钮。 */
    val hideable: Boolean = false,
    val hidden: Boolean = false,
    /**
     * 管理隐藏 / 批量未选中时置灰 + 半透明（major 的 `.is-dimmed`，约 45%）。
     * 磁贴视觉在 `BravaisStage` 的 `BravaisTileFace` 里读它；普通显示不需要传。
     */
    val dimmed: Boolean = false,
    /** 集合删除模式：右上角常驻 X。 */
    val removable: Boolean = false,
    /** 批量模式里被选中（带勾、不灰）。 */
    val selected: Boolean = false,
    /** 不可播放（灰显）。 */
    val unavailable: Boolean = false,
    /** 特殊集合（我喜欢 / 全部歌曲 / 私人 FM…）：左上角徽标换成强调色底 + 图标。 */
    val special: Boolean = false,
    /** 是否已在播放队列里（聚焦卡显示「✓ 已在队列」）。 */
    val queued: Boolean = false,
    /** 聚焦卡上「歌手 / 专辑」能不能点开（major `canOpenArtist/Album`）。 */
    val canOpenArtist: Boolean = false,
    val canOpenAlbum: Boolean = false,
    /** 磁贴右上角的两颗快捷动作（收藏到速记簿 / 收藏到歌单；major `canCollect / canSaveToPlaylist`）。 */
    val canCollect: Boolean = false,
    val canSaveToPlaylist: Boolean = false,
)
