package dev.folia.player.ui.player.monet

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.RealtimeFrame

/**
 * 横屏右侧的封面卡片。
 *
 * 横屏的莫奈是「左词右封」的海报版式：左侧一列歌词，右侧一张圆角封面悬在背景之上，
 * 与背景图区分开（背景是莫奈化的整幅图，卡片是这张唱片本身）。
 *
 * 卡片只负责呈现：尺寸与位置由调用方给定，封面位图复用背景那一张，不重复解码。
 */
@Composable
fun MonetCoverCard(
    cover: ImageBitmap?,
    placeholder: Color,
    visuals: MonetVisuals = MonetVisuals.DEFAULT,
    /** 智能动感：在图层阶段读，每帧只更新这个卡片的变换。 */
    frames: State<RealtimeFrame>? = null,
    modifier: Modifier = Modifier,
) {
    val liftPx = with(LocalDensity.current) { 3.dp.toPx() }
    // 圆角要「一眼是卡」：264dp 宽的封面用 20dp 圆角，接近实体唱片的圆角观感；
    // 10dp 在两米外看就是直角。
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .graphicsLayer {
                val beat = if (visuals.beatReactive) {
                    (frames?.value?.beatEnvelope ?: 0f) * visuals.beatIntensity
                } else {
                    0f
                }
                val s = 1f + 0.022f * beat
                scaleX = s
                scaleY = s
                translationY = -liftPx * beat
            }
            .shadow(
                elevation = 24.dp,
                shape = shape,
                ambientColor = Color.Black,
                spotColor = Color.Black,
            )
            .clip(shape)
            .background(placeholder)
            .border(1.dp, Color.White.copy(alpha = 0.18f), shape),
    ) {
        if (cover != null) {
            Image(
                bitmap = cover,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}
