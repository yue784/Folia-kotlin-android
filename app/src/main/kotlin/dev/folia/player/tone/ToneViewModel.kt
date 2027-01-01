package dev.folia.player.tone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.SchemeLibrary
import dev.folia.domain.model.ToneEdit
import dev.folia.domain.tone.ToneController
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * 调音页的薄壳：不存任何状态，只把 [ToneController] 暴露给 Compose。
 * 简单层与高级层共用同一个实例，因此天然共享同一份 [Prescription]。
 */
@HiltViewModel
class ToneViewModel @Inject constructor(
    private val tone: ToneController,
) : ViewModel() {

    val state: StateFlow<Prescription> = tone.state
    val schemes: StateFlow<SchemeLibrary> = tone.schemes

    /**
     * 调音总开关的独立布尔流。
     *
     * 播放页只关心"音频处理是否开着"（快捷格的亮起态），绝不能订阅整份 [Prescription]：
     * 拖动滑杆时配方每帧都是新对象，订阅整份会让整个播放页每帧全量重组（页面抽搐的根因）。
     * 映射成布尔后 [StateFlow] 天然去重，拖动期间不发射，播放页零重组。
     */
    val effectsEnabled: StateFlow<Boolean> = tone.state
        .map { it.enabled }
        .stateIn(viewModelScope, SharingStarted.Eagerly, tone.state.value.enabled)

    fun dispatch(edit: ToneEdit) = tone.dispatch(edit)

    fun reset() = tone.reset()

    fun selectScheme(id: String) = tone.selectScheme(id)

    fun createScheme(name: String) = tone.createScheme(name)

    fun deleteScheme(id: String) = tone.deleteScheme(id)

    fun renameScheme(id: String, name: String) = tone.renameScheme(id, name)

    fun importScheme(encoded: String): Boolean = tone.importScheme(encoded)
}
