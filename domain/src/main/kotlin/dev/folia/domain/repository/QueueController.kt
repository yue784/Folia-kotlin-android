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
     * 直接切到队列里的第 [index] 首并开始播放。
     *
     * 和「连按 next 直到落点」的区别：这是一次精确定位，中间不会经过其它曲目，
     * 也不会触发它们各自的解析/解码。外部遥控（跳到用户点的那一行）必须走这个入口，
     * 靠 [PlayerController.next] 连发既不准也会在解析失败的曲目上卡住。
     *
     * [index] 越界时忽略（不抛异常）：遥控端拿到的队列可能已经过期一秒。
     */
    fun playAt(index: Int)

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
