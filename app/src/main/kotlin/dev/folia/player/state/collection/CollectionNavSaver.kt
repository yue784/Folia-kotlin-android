package dev.folia.player.state.collection

import androidx.compose.runtime.saveable.Saver
import dev.folia.domain.model.LibraryCollectionCodec
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.navigation.CollectionNavigationSnapshot
import dev.folia.domain.navigation.CollectionOrigin

/**
 * 集合导航栈的跨进程保活编码（旋转屏幕 / 进程被回收后恢复）。
 *
 * 为什么要手写：`CollectionNavigationSnapshot` 是 domain 的纯数据类，没实现 Parcelable
 * （domain 不依赖 Android）。这里把它压成「`ArrayList<String>`，每项一层」，Bundle 原生支持，
 * 不引入序列化框架也不污染 domain。
 *
 * 编码规则在 domain 的 [LibraryCollectionCodec]（与「定位正在播放」的来源落盘共用同一份格式）。
 */
object CollectionNavSaver {

    val Saver: Saver<CollectionNavigationSnapshot?, Map<String, Any>> = Saver(
        save = { snapshot ->
            if (snapshot == null) {
                mapOf("origin" to CollectionOrigin.HOME.name, "stack" to ArrayList<String>())
            } else {
                mapOf(
                    "origin" to snapshot.origin.name,
                    "stack" to ArrayList(snapshot.stack.map(LibraryCollectionCodec::encode)),
                )
            }
        },
        restore = { saved ->
            val originName = saved["origin"] as? String ?: return@Saver null
            @Suppress("UNCHECKED_CAST")
            val raw = saved["stack"] as? List<String> ?: return@Saver null
            val origin = runCatching { CollectionOrigin.valueOf(originName) }.getOrDefault(CollectionOrigin.HOME)
            val stack = raw.mapNotNull(LibraryCollectionCodec::decode)
            if (stack.isEmpty()) null else CollectionNavigationSnapshot(origin, stack)
        },
    )
}
