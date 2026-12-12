package dev.folia.player.ui.feature.ponder

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.ponder.PonderChapter
import dev.folia.domain.ponder.PonderHintVisibility
import dev.folia.domain.ponder.PonderLibrary
import dev.folia.domain.ponder.PonderStep
import dev.folia.domain.ponder.PonderTarget
import dev.folia.domain.repository.PonderRepository
import dev.folia.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 一次教程播放的游标：目标 + 章 + 步。不可变，翻页即换新对象。 */
data class PonderSession(
    val target: PonderTarget,
    val chapterIndex: Int,
    val stepIndex: Int,
) {
    val chapter: PonderChapter get() = target.chapters[chapterIndex]
    val step: PonderStep get() = chapter.steps[stepIndex]

    val isLastStep: Boolean get() = chapterIndex == target.chapters.lastIndex && stepIndex == chapter.steps.lastIndex
    val chapterLabel: String get() = "${chapterIndex + 1}/${target.chapters.size}"
    val stepLabel: String get() = "${stepIndex + 1}/${chapter.steps.size}"
}

/**
 * 思索的状态机。
 *
 * 只做三件事：**放进哪个教程 / 翻到哪一步 / 哪些看过**。界面怎么画（遮罩、洞、字幕卡）
 * 全在 [PonderOverlay]；这里不 import 任何 Compose 类型，便于单测与以后换成别的壳。
 */
@HiltViewModel
class PonderViewModel @Inject constructor(
    private val repository: PonderRepository,
    settings: SettingsRepository,
) : ViewModel() {

    val seen: StateFlow<Set<String>> = repository.seen.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptySet(),
    )

    /** 提示策略与触控灯泡开关，来自设置表（键名与 SettingsSchema 一致）。 */
    val hintVisibility: StateFlow<PonderHintVisibility> = settings.values
        .map { PonderHintVisibility.of(it["ponder_hint_visibility"]) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PonderHintVisibility.UNSEEN)

    val touchButtonEnabled: StateFlow<Boolean> = settings.values
        .map { it["ponder_touch_button"] != "false" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    private val _session = MutableStateFlow<PonderSession?>(null)
    val session: StateFlow<PonderSession?> = _session.asStateFlow()

    /** 提示模式：所有可教区域亮起，点一下进对应教程。 */
    private val _hintsOpen = MutableStateFlow(false)
    val hintsOpen: StateFlow<Boolean> = _hintsOpen.asStateFlow()

    /** 当前页面能打开哪个教程（没有就是 null，灯泡不出现）。 */
    fun targetForPage(pageId: String): PonderTarget? =
        PonderLibrary.targetForPage(pageId)?.let(PonderLibrary::find)

    fun start(targetId: String) {
        val target = PonderLibrary.find(targetId) ?: return
        _hintsOpen.value = false
        _session.value = PonderSession(target = target, chapterIndex = 0, stepIndex = 0)
    }

    fun startForPage(pageId: String) {
        targetForPage(pageId)?.let { start(it.id) }
    }

    fun next() {
        val current = _session.value ?: return
        val target = current.target
        val chapter = current.chapter
        if (current.stepIndex < chapter.steps.lastIndex) {
            _session.value = current.copy(stepIndex = current.stepIndex + 1)
        } else if (current.chapterIndex < target.chapters.lastIndex) {
            _session.value = current.copy(chapterIndex = current.chapterIndex + 1, stepIndex = 0)
        } else {
            finish()
        }
    }

    fun prev() {
        val current = _session.value ?: return
        if (current.stepIndex > 0) {
            _session.value = current.copy(stepIndex = current.stepIndex - 1)
        } else if (current.chapterIndex > 0) {
            val previousChapter = current.target.chapters[current.chapterIndex - 1]
            _session.value = current.copy(
                chapterIndex = current.chapterIndex - 1,
                stepIndex = previousChapter.steps.lastIndex,
            )
        }
    }

    /** 看完：记录已看，关掉。中途退出（[close]）不记录。 */
    fun finish() {
        val current = _session.value ?: return
        val id = current.target.id
        _session.value = null
        viewModelScope.launch { repository.markSeen(id) }
    }

    fun close() {
        _session.value = null
    }

    fun toggleHints() {
        _hintsOpen.value = !_hintsOpen.value
    }

    fun closeHints() {
        _hintsOpen.value = false
    }

    fun resetSeen() {
        viewModelScope.launch { repository.reset() }
    }
}
