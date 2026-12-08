package dev.folia.domain.repository

import java.io.File

/**
 * 在线音频缓存的**读侧**契约：引擎拿它把本地密文解成可播流。
 *
 * 为什么要把缓存做成密文，而不是像以前那样直接落一个 mp3：
 *  - 缓存目录虽然属于应用私有，但 root 设备、adb backup、第三方清理工具的
 *    「导出」功能都能把它原样拷走；一个明文 mp3 拷出去就能在任何播放器里播。
 *  - 平台曲库的授权只覆盖「在本应用内播放」，把文件做成可直接播放的通用格式
 *    等于给了一条绕开授权的捷径。
 * 所以缓存文件是 AES-256-CTR 密文，密钥由 Android Keystore 里的不可导出
 * 主密钥（KEK）包着一把随机数据密钥（DEK）；反编译 APK 拿不到 DEK，
 * 拷走文件也解不开。
 *
 * 这一层只暴露「怎么解」和「文件在哪」，真正的下载/写入在 data 层。
 */
interface OnlineAudioCache {

    /**
     * 某个缓存文件对应的 AES-256 密钥与 IV。
     *
     * IV 按文件名（内容是平台 + 曲目 id 的哈希）逐文件派生，同一把 DEK 下
     * 不同文件不会复用 IV —— CTR 模式最忌讳的就是 (key, iv) 重复。
     *
     * @param fileName 缓存文件名（不含目录），见 [cachedFile]。
     * @return null = 密钥不可用（设备密钥被清除 / Keystore 异常），调用方应视为缓存未命中。
     */
    fun cipherFor(fileName: String): AudioKey?

    /**
     * 已完整落盘的缓存文件；不存在、还是半成品（`.part`）时返回 null。
     *
     * 返回值一定在调用方可以读的私有目录里，且**内容是密文**。
     */
    fun cachedFile(fileName: String): File?

    /** 当前缓存占用（首数 / 字节数）。设置页用来展示，不参与播放路径。 */
    suspend fun stats(): AudioCacheStats

    /**
     * 删除全部缓存（含旧密钥代际与半成品）。
     *
     * 返回清理后的占用。删除不阻塞正在播放的那一首：Linux 下已打开的 fd
     * 在文件被 unlink 后仍可读完，只是下次播放要重新下载。
     */
    suspend fun clear(): AudioCacheStats
}

/**
 * 缓存占用快照。
 *
 * [songs] 按「一个缓存文件 = 一首歌」计；[bytes] 只算 `.fca` 密文，
 * 不含下载中的 `.part`（那是随时会被丢掉的半成品）。
 */
data class AudioCacheStats(
    val songs: Int,
    val bytes: Long,
)

/**
 * 一把文件密钥（AES-256-CTR）。
 *
 * `toString` 刻意不打印内容：这个对象会出现在日志与崩溃栈里，
 * 把密钥写进 crash 日志等于把加密作废。
 */
class AudioKey(
    val key: ByteArray,
    val iv: ByteArray,
) {
    init {
        require(key.size == 32) { "AES-256 需要 32 字节密钥，实际 ${key.size}" }
        require(iv.size == 16) { "CTR 需要 16 字节 IV，实际 ${iv.size}" }
    }

    override fun toString(): String = "AudioKey(key=***, iv=***)"
}
