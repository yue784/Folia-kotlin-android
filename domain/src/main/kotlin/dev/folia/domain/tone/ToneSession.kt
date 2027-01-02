package dev.folia.domain.tone

import dev.folia.domain.model.Prescription
import dev.folia.domain.model.SchemeLibrary
import dev.folia.domain.model.ToneEdit
import dev.folia.domain.model.ToneScheme
import dev.folia.domain.repository.PlayerController
import dev.folia.domain.repository.PresetRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 调音会话：整个 App 只有这一份"方案库 + 当前配方"状态，简单层与高级层都观察它。
 *
 * 职责边界：
 *  - 状态：内存里的 [StateFlow] 是编辑期的唯一真源，UI 立即看到反馈；
 *  - 引擎：每次有效编辑 / 切方案立刻 `player.apply`，不重启引擎、不打断音频；
 *  - 持久化：参数拖动合并高频写，静默 [persistDelayMs] 后只落盘最后一次；
 *    结构性改动（新建/删除/重命名/切换）立即落盘，避免切完就杀进程丢方案；
 *  - 多方案：编辑只改当前方案，其余方案原样保留；切换只换激活项并下发对应配方。
 *
 * 刻意放在 domain：只依赖 domain 的契约接口与协程，可用纯 JVM 单测覆盖。
 */
class ToneSession(
    private val player: PlayerController,
    private val presets: PresetRepository,
    private val scope: CoroutineScope,
    private val persistDelayMs: Long = 400,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
) : ToneController {

    private val _schemes = MutableStateFlow(SchemeLibrary())

    // 同步镜像当前激活方案的配方：dispatch / 切换后立即可读，不依赖协程调度时序。
    private val _state = MutableStateFlow(_schemes.value.active.prescription)
    override val state: StateFlow<Prescription> = _state.asStateFlow()

    override val schemes: StateFlow<SchemeLibrary> = _schemes.asStateFlow()

    /** 用户是否已经动过参数；用于避免"启动加载"覆盖用户刚做的编辑。 */
    @Volatile
    private var touched = false

    private var persistJob: Job? = null

    /**
     * 由 Application 在进程启动时调用，确保已保存的配方在开播前就下发给引擎，
     * 而不是等用户第一次打开调音页。
     */
    override fun warmUp() {
        // 构造时已启动加载；这里只作为显式入口，避免调用方依赖"注入即初始化"的隐式约定。
    }

    init {
        scope.launch {
            // 存储损坏不应阻断播放：读失败就保持默认方案（直通），不把异常抛到主线程。
            val stored = runCatching { presets.schemes.first() }.getOrNull() ?: return@launch
            if (touched) return@launch
            val library = stored.normalized()
            _schemes.value = library
            val safe = library.active.prescription.sanitized()
            _state.value = safe
            runCatching { player.apply(safe) }
        }
    }

    /** UI 唯一入口：表达意图，其余交给 reducer。 */
    override fun dispatch(edit: ToneEdit) {
        val library = _schemes.value
        val current = library.active.prescription
        val next = ToneReducer.reduce(current, edit)
        if (next == current) return

        touched = true
        apply(library.withActivePrescription(next), next, immediate = false)
    }

    override fun reset() = dispatch(ToneEdit.Reset)

    override fun selectScheme(id: String) {
        val library = _schemes.value
        val next = library.selecting(id)
        if (next == library) return
        touched = true
        apply(next, next.active.prescription, immediate = true)
    }

    override fun createScheme(name: String) {
        val library = _schemes.value
        val trimmed = SchemeLibrary.sanitizeName(name)
            .ifEmpty { SchemeLibrary.defaultSchemeName(library.schemes.size + 1) }
        // 以当前方案为起点复制：用户改完一套、想留个分支继续试，这是最常用的路径。
        val scheme = ToneScheme(
            id = idFactory(),
            name = trimmed,
            prescription = library.active.prescription,
        )
        val next = library.adding(scheme).normalized()
        if (next == library) return
        touched = true
        apply(next, next.active.prescription, immediate = true)
    }

    override fun deleteScheme(id: String) {
        val library = _schemes.value
        val next = library.removing(id)
        if (next == library) return
        touched = true
        apply(next, next.active.prescription, immediate = true)
    }

    override fun renameScheme(id: String, name: String) {
        val library = _schemes.value
        val next = library.renaming(id, name)
        if (next == library) return
        touched = true
        apply(next, next.active.prescription, immediate = true)
    }

    /** 导入方案：解码取激活项，换新 id 入库并激活；解码失败原样返回 false。 */
    override fun importScheme(encoded: String): Boolean {
        val decoded = runCatching { ToneLibraryCodec.decode(encoded) }.getOrNull() ?: return false
        val source = decoded.schemes.firstOrNull { it.id == decoded.activeId } ?: decoded.schemes.first()
        val library = _schemes.value
        val name = SchemeLibrary.sanitizeName(source.name)
            .ifEmpty { SchemeLibrary.defaultSchemeName(library.schemes.size + 1) }
        val scheme = ToneScheme(id = idFactory(), name = name, prescription = source.prescription)
        val next = library.adding(scheme).normalized()
        if (next.schemes == library.schemes) return false
        touched = true
        apply(next, next.active.prescription, immediate = true)
        return true
    }

    /** 统一提交：更新方案库与配方镜像、下发引擎、按需落盘。 */
    private fun apply(library: SchemeLibrary, prescription: Prescription, immediate: Boolean) {
        val safe = prescription.sanitized()
        val safeLibrary = if (safe == prescription) library else library.withActivePrescription(safe)
        _schemes.value = safeLibrary
        _state.value = safe
        // 引擎拒绝/未就绪不应让 UI 线程崩：调音是"可以失败"的操作，界面必须留着。
        runCatching { player.apply(safe) }
        if (immediate) persistNow(safeLibrary) else schedulePersist(safeLibrary)
    }

    /** 参数拖动：合并高频写，静默期后只落一次。 */
    private fun schedulePersist(library: SchemeLibrary) {
        persistJob?.cancel()
        persistJob = scope.launch {
            delay(persistDelayMs)
            presets.saveSchemes(library)
        }
    }

    /** 结构性改动：先取消待写的防抖任务，再立即写，避免旧值稍后覆盖新库。 */
    private fun persistNow(library: SchemeLibrary) {
        persistJob?.cancel()
        persistJob = scope.launch { presets.saveSchemes(library) }
    }
}
