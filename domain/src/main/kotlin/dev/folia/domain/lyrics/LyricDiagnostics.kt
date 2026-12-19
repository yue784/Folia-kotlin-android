package dev.folia.domain.lyrics

/**
 * 歌词链路的轻量诊断出口。
 *
 * 领域层 / 数据层不能反向依赖 app 的运行日志，所以这里只暴露一个可挂载的回调：
 * app 启动时把它接到 `RunLog`，真机出现「播放页没有歌词」时，下一次导出的运行日志
 * 就能直接看到请求走到哪一步、失败在哪一步，而不是只有一句「暂无歌词」。
 *
 * 回调为 null 时不产生任何开销；抛异常时也绝不把取歌词的主流程带崩。
 */
object LyricDiagnostics {
    @Volatile
    var reporter: ((String) -> Unit)? = null

    fun report(message: String) {
        val sink = reporter ?: return
        runCatching { sink(message) }
    }
}
