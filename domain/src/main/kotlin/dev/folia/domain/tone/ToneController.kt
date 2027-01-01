package dev.folia.domain.tone

import dev.folia.domain.model.Prescription
import dev.folia.domain.model.SchemeLibrary
import dev.folia.domain.model.ToneEdit
import kotlinx.coroutines.flow.StateFlow

/**
 * 调音唯一入口。UI 只依赖这个契约，不依赖 [ToneSession] 具体实现；
 * 将来换存储（DataStore → proto 文件）或换引擎插件，界面一行不改。
 */
interface ToneController {
    /** 当前激活方案的配方（简单层与高级层都只读它）。 */
    val state: StateFlow<Prescription>

    /** 方案库全貌：方案列表 + 激活项，UI 的方案条只读它。 */
    val schemes: StateFlow<SchemeLibrary>

    fun dispatch(edit: ToneEdit)
    fun reset()

    /** 切换激活方案：把该方案的配方下发给引擎，不改动任何方案内容。 */
    fun selectScheme(id: String)

    /** 以当前方案为起点新建一套并激活。 */
    fun createScheme(name: String)

    /** 删除一套方案；只剩一套时实现应忽略。 */
    fun deleteScheme(id: String)

    fun renameScheme(id: String, name: String)

    /**
     * 导入一份 [dev.folia.domain.tone.ToneLibraryCodec] 编码的方案文本：
     * 解析成功则作为新方案加入方案库并激活（返回 true）；解析失败不改动任何状态（返回 false）。
     */
    fun importScheme(encoded: String): Boolean

    /**
     * 进程启动时调用：实现应在此把已保存的配方下发给引擎。
     * 默认空实现——测试假件/未来插件可以不关心初始化时机。
     */
    fun warmUp() {}
}
