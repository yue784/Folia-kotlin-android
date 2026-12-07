package dev.folia.domain.repository

import dev.folia.domain.model.Track
import kotlinx.coroutines.flow.StateFlow

/**
 * 队列增删改契约（G1）。队列属于播放语义、不属于界面，所以「插队 / 移尾 / 删除 / 重排」
 * 都收在这里，UI 只发动作、只读 [queue] 镜像，不直接改列表。
 *
 * 实现方（Media3Player）保证：所有动作都串行执行在与播放器相同的应用线程上，
 * 与 [PlayerController] 的播控操作共享同一上下文，不会出现「镜像已改、播放器没改」的错位。
 */
interface QueueController {
    /** 只读队列镜像，UI 观察它渲染列表。 */
    val queue: StateFlow<List<Track>>

    /** 插到当前曲目之后（下一首），保持当前曲目不变。 */
    fun insertNext(track: Track)

    /**
     * 追加到队尾（「加入队列」，对应 sonnet `addAllToQueue`）。
     * 队列为空时装载第一首但不自动播（保持"加了不抢播"的语义）。
     */
    fun enqueue(tracks: List<Track>)

    /** 把 [fromIndex] 移到队尾。 */
    fun moveToEnd(fromIndex: Int)

    /** 把 [fromIndex] 移到当前曲目的下一首。 */
    fun moveToNext(fromIndex: Int)

    /** 删除 [position]；删除的正是当前曲目时播下一首（原版行为）。 */
    fun removeAt(position: Int)

    /** 清空队列并卸载当前曲目。 */
    fun clear()

    /** 浮岛拖拽重排：把 [from] 的元素移到 [to]。 */
    fun reorder(from: Int, to: Int)

    /** 打乱队列（G3）：当前曲目保持原位，历史不变。 */
    fun shuffle()
}
