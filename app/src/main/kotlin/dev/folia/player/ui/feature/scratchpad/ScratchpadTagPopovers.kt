package dev.folia.player.ui.feature.scratchpad

import com.composables.icons.lucide.Lucide
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import dev.folia.domain.model.ScratchpadTags
import kotlinx.coroutines.delay

@Composable
fun ScratchpadTagPopovers(env: ScratchpadEnv) {
    val popover = env.host.tagPopover ?: return
    val colors = env.colors
    val layout = LocalScratchpadLayout.current
    val compact = layout.compact || layout.short
    // 浮层贴在顶部信息条下面：面板态让开面板信息条，展开态让开整页信息条与右上角三角
    val top = if (!env.host.isExpanded) {
        layout.panelBandTop + layout.panelBandHeight + 8f
    } else {
        maxOf(layout.sheetBandBottom, layout.triangleHeight) + 8f
    }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { env.host.tagPopover = null })
            },
    ) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(
                    top = top.dp,
                    end = if (compact) 12.dp else 18.dp,
                    start = if (compact) 12.dp else 0.dp,
                )
                .widthIn(max = if (compact) 460.dp else 340.dp)
                .fillMaxWidth()
                .background(colors.ink)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(14.dp),
        ) {
            when (popover) {
                is ScratchpadTagPopover.Editor -> TagEditor(env, popover.tagKey)
                is ScratchpadTagPopover.Batch -> BatchTagger(env, popover.tracks)
            }
        }
    }
}

@Composable
private fun PopoverTitle(title: String, count: Int? = null) {
    val colors = ScratchpadTheme.colors
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText(
            text = title,
            style = TextStyle(color = colors.paper, fontSize = 14.sp, fontWeight = FontWeight.Black),
        )
        if (count != null) {
            BasicText(
                text = "$count 首",
                style = TextStyle(color = colors.markDark, fontSize = 12.sp, fontWeight = FontWeight.Bold),
            )
        }
    }
}

@Composable
private fun PopoverLabel(text: String) {
    val colors = ScratchpadTheme.colors
    BasicText(
        text = text,
        style = TextStyle(color = colors.paper.copy(alpha = 0.6f), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold),
        modifier = Modifier.padding(top = 2.dp),
    )
}

@Composable
private fun PopoverButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    mark: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = ScratchpadTheme.colors
    val (source, hoveredState) = rememberHoverState()
    val hovered = hoveredState.value
    val bg = when {
        danger -> colors.danger
        mark -> colors.markDark
        hovered && enabled -> colors.paper
        else -> colors.white.copy(alpha = 0.09f)
    }
    val fg = when {
        danger -> Color.White
        mark -> colors.ink
        hovered && enabled -> colors.ink
        else -> colors.paper
    }
    Row(
        modifier
            .height(32.dp)
            .background(bg)
            .scratchClickable(enabled = enabled, interaction = source, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
        BasicText(text = text, style = TextStyle(color = fg, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold), maxLines = 1)
    }
}

@Composable
private fun PopoverField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSubmit: (() -> Unit)? = null,
    onEscape: (() -> Unit)? = null,
    onFocus: ((Boolean) -> Unit)? = null,
) {
    val colors = ScratchpadTheme.colors
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = colors.paper, fontSize = 12.sp),
        cursorBrush = SolidColor(colors.markDark),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSubmit?.invoke() }),
        modifier = modifier
            .height(32.dp)
            .background(colors.white.copy(alpha = 0.06f))
            .border(1.dp, if (focused) colors.markDark else colors.white.copy(alpha = 0.22f))
            .padding(horizontal = 10.dp)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.Enter -> {
                            onSubmit?.invoke()
                            true
                        }
                        Key.Escape -> {
                            onEscape?.invoke()
                            true
                        }
                        else -> false
                    }
                } else false
            },
        decorationBox = { inner ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    BasicText(
                        text = placeholder,
                        style = TextStyle(color = colors.paper.copy(alpha = 0.4f), fontSize = 12.sp),
                    )
                }
                inner()
            }
        },
    )
    LaunchedEffect(focused) { onFocus?.invoke(focused) }
}

@Composable
private fun TagEditor(env: ScratchpadEnv, tagKey: String) {
    val colors = env.colors
    val tag = env.tags.order.firstOrNull { it.key == tagKey }
    if (tag == null) {
        LaunchedEffect(tagKey) { env.host.tagPopover = null }
        return
    }
    val index = env.tags.order.indexOfFirst { it.key == tagKey }
    val trackCount = env.tags.tracksByTag[tagKey].orEmpty().size
    var renameText by remember(tagKey) { mutableStateOf(tag.name) }
    var askMerge by remember(tagKey) { mutableStateOf<String?>(null) }
    var confirmingDelete by remember(tagKey) { mutableStateOf(false) }
    LaunchedEffect(confirmingDelete) {
        if (confirmingDelete) {
            delay(CLEAR_CONFIRM_MS)
            confirmingDelete = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PopoverTitle(ScratchpadStrings.tagEditorTitle(tag.name), trackCount)
        PopoverLabel(ScratchpadStrings.renameTag)
        val normalized = ScratchpadTags.normalizeName(renameText)
        val conflictName = normalized?.let { name ->
            val newKey = ScratchpadTags.keyOf(name)
            if (newKey != tag.key && env.tags.order.any { it.key == newKey }) name else null
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PopoverField(
                value = renameText,
                onValueChange = { renameText = it },
                placeholder = tag.name,
                modifier = Modifier.weight(1f),
                onSubmit = {
                    if (normalized != null) {
                        if (conflictName != null) askMerge = conflictName else {
                            env.player.renameTag(tag.key, normalized)
                            env.host.tagPopover = null
                        }
                    }
                },
                onEscape = { env.host.tagPopover = null },
            )
            PopoverButton(
                text = ScratchpadStrings.renameTag,
                onClick = {
                    if (normalized != null) {
                        if (conflictName != null) askMerge = conflictName else {
                            env.player.renameTag(tag.key, normalized)
                            env.host.tagPopover = null
                        }
                    }
                },
                enabled = normalized != null && normalized != tag.name,
            )
        }
        if (askMerge != null) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    text = ScratchpadStrings.mergeAsk(askMerge!!),
                    style = TextStyle(color = colors.paper.copy(alpha = 0.6f), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PopoverButton(
                        text = ScratchpadStrings.merge,
                        onClick = {
                            env.player.renameTag(tag.key, renameText)
                            env.host.tagPopover = null
                        },
                        mark = true,
                    )
                    PopoverButton(text = ScratchpadStrings.cancel, onClick = { askMerge = null })
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PopoverButton(
                text = "",
                onClick = { env.player.moveTag(tag.key, -1) },
                icon = Lucide.ArrowLeft,
                enabled = index > 0,
                modifier = Modifier.width(34.dp),
            )
            PopoverButton(
                text = "",
                onClick = { env.player.moveTag(tag.key, 1) },
                icon = Lucide.ArrowRight,
                enabled = index in 0 until env.tags.order.size - 1,
                modifier = Modifier.width(34.dp),
            )
            Spacer(Modifier.weight(1f))
            if (confirmingDelete) {
                PopoverButton(
                    text = ScratchpadStrings.confirmDeleteTag,
                    onClick = {
                        env.player.deleteTag(tag.key)
                        env.host.tagPopover = null
                    },
                    danger = true,
                )
            } else {
                PopoverButton(
                    text = ScratchpadStrings.deleteTag,
                    onClick = { confirmingDelete = true },
                    icon = Lucide.Trash2,
                )
            }
        }
    }
    LaunchedEffect(env.tags.order) {
        if (env.tags.order.none { it.key == tagKey }) env.host.tagPopover = null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BatchTagger(env: ScratchpadEnv, tracks: List<dev.folia.domain.model.Track>) {
    val colors = env.colors
    var query by remember { mutableStateOf("") }
    val normalized = ScratchpadTags.normalizeName(query)
    val needle = query.trim().trimStart('#', '＃').trim().lowercase()
    val choices = remember(env.tags.order, needle) {
        if (needle.isEmpty()) emptyList() else env.tags.order.filter { it.name.lowercase().contains(needle) }.take(24)
    }
    val present = remember(env.tags, tracks) {
        val sets = tracks.map { track -> env.tags.tagsOf(track.id).map { it.key }.toSet() }
        if (sets.isEmpty()) emptyList() else {
            // 这批歌上出现的标签（任意一首有就列出）
            env.tags.order.filter { tag -> sets.any { tag.key in it } }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PopoverTitle(ScratchpadStrings.batchTagTitle(tracks.size))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PopoverField(
                value = query,
                onValueChange = { query = it },
                placeholder = ScratchpadStrings.batchTagPlaceholder(),
                modifier = Modifier.weight(1f),
                onSubmit = {
                    if (normalized != null) {
                        env.tagSongs(tracks, normalized)
                        env.host.tagPopover = null
                    }
                },
                onEscape = { env.host.tagPopover = null },
            )
            PopoverButton(
                text = ScratchpadStrings.batchTagApply,
                onClick = {
                    if (normalized != null) {
                        env.tagSongs(tracks, normalized)
                        env.host.tagPopover = null
                    }
                },
                mark = true,
                enabled = normalized != null,
            )
        }
        if (choices.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            ) {
                choices.forEach { tag ->
                    PopoverChip(tag.name) {
                        env.tagSongs(tracks, tag.name)
                        env.host.tagPopover = null
                    }
                }
            }
        }
        if (present.isNotEmpty()) {
            PopoverLabel(ScratchpadStrings.batchTagPresent)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().height(132.dp).verticalScroll(rememberScrollState()),
            ) {
                present.forEach { tag ->
                    PopoverChip(tag.name, removable = true) {
                        val ids = tracks.map { it.id }
                        env.untagSongs(ids, tag.name)
                    }
                }
            }
        }
    }
}

@Composable
private fun PopoverChip(text: String, removable: Boolean = false, onClick: () -> Unit) {
    val colors = ScratchpadTheme.colors
    val (source, hoveredState) = rememberHoverState()
    val hovered = hoveredState.value
    val dangerHover = removable && hovered
    Row(
        Modifier
            .height(26.dp)
            .background(if (dangerHover) colors.danger else if (hovered) colors.paper else Color.Transparent)
            .border(1.dp, if (dangerHover) colors.danger else colors.white.copy(alpha = 0.22f))
            .scratchClickable(interaction = source, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicText(
            text = "#$text",
            style = TextStyle(
                color = if (dangerHover) Color.White else if (hovered) colors.ink else colors.paper,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        if (removable) {
            Icon(
                Lucide.X,
                contentDescription = null,
                tint = if (dangerHover) Color.White else if (hovered) colors.ink else colors.paper,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}
