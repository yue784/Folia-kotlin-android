package dev.folia.player.ui.feature.playlist

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * 「新建 / 导入」两个动作的句柄，由 [PlaylistActionsHost] 提供。
 *
 * [importPlaylist] 会先问「本地文件还是在线音源」，而不是直接弹文件选择器——
 * 歌单墙上的一个入口要覆盖两种来源，选择留在弹窗里做。
 */
class PlaylistActions(
    val create: () -> Unit,
    val importPlaylist: () -> Unit,
)

/**
 * 歌单动作宿主：把「新建对话框 + 导入（本地 / 在线）+ 结果提示」这套状态收在一处。
 *
 * grid 的操作条与 bravais 墙面上的动作磁贴都从这里取 [PlaylistActions]，状态机只写一遍；
 * 皮肤只决定动作摆在哪，不各自复制一份 `creating` / launcher / Toast。
 */
@Composable
fun PlaylistActionsHost(
    onCreated: (String) -> Unit,
    viewModel: PlaylistViewModel = hiltViewModel(),
    content: @Composable (PlaylistActions) -> Unit,
) {
    val context = LocalContext.current
    val message by viewModel.message.collectAsStateWithLifecycle()
    val onlineImport by viewModel.onlineImport.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    var choosingImport by rememberSaveable { mutableStateOf(false) }
    var importingOnline by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(message) {
        message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        if (message != null) viewModel.clearMessage()
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) viewModel.importFrom(uri, fallbackName = null)
    }

    content(
        PlaylistActions(
            create = { creating = true },
            importPlaylist = { choosingImport = true },
        ),
    )

    if (creating) {
        PlaylistCreateDialog(
            onConfirm = { name ->
                creating = false
                viewModel.create(name) { id -> onCreated(id) }
            },
            onDismiss = { creating = false },
        )
    }

    if (choosingImport) {
        PlaylistImportChoiceDialog(
            onLocal = {
                choosingImport = false
                // `*/*`：`.folia` 没有注册的 MIME，限定类型会在部分机型上把文件变成不可选。
                importLauncher.launch(arrayOf("*/*"))
            },
            onOnline = {
                choosingImport = false
                importingOnline = true
                viewModel.prepareOnlineImport()
            },
            onDismiss = { choosingImport = false },
        )
    }

    if (importingOnline) {
        OnlineImportDialog(
            state = onlineImport,
            onSelectProvider = viewModel::loadOnlinePlaylists,
            onImport = { playlist ->
                viewModel.importOnlinePlaylist(playlist) { id ->
                    importingOnline = false
                    onCreated(id)
                }
            },
            onDismiss = { importingOnline = false },
        )
    }
}
