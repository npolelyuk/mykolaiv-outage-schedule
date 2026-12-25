package com.example.lightmykolaiv

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp

private const val WAVE_LENGTH = 0.45f

/**
 * Тонкая полоска вверху экрана вместо стандартного кружка.
 * Пока тянут, она растёт от центра к краям; во время загрузки от центра к краям бегут волны.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefreshBar(state: PullToRefreshState, isRefreshing: Boolean, modifier: Modifier = Modifier) {
    // Бесконечная анимация существует только во время загрузки
    val wave: State<Float>? = if (isRefreshing) {
        rememberInfiniteTransition(label = "refreshBar").animateFloat(
            initialValue = 0f,
            targetValue = 1f + WAVE_LENGTH,
            animationSpec = infiniteRepeatable(tween(durationMillis = 900, easing = LinearEasing)),
            label = "refreshWave"
        )
    } else null

    Canvas(modifier.fillMaxWidth().height(3.dp)) {
        if (wave != null) {
            drawFromCenter(from = 0f, to = 1f, alpha = 0.25f)
            drawFromCenter(from = wave.value - WAVE_LENGTH, to = wave.value, alpha = 1f)
        } else {
            drawFromCenter(from = 0f, to = state.distanceFraction, alpha = 1f)
        }
    }
}

/** [from] и [to] отсчитываются от центра: 0 — центр, 1 — край экрана. Рисует обе половины. */
private fun DrawScope.drawFromCenter(from: Float, to: Float, alpha: Float) {
    val half = size.width / 2
    val start = from.coerceIn(0f, 1f) * half
    val end = to.coerceIn(0f, 1f) * half
    if (end <= start) return
    val radius = CornerRadius(size.height / 2)
    if (start == 0f) {
        drawRoundRect(AppAccent, Offset(half - end, 0f), Size(end * 2, size.height), radius, alpha = alpha)
    } else {
        drawRoundRect(AppAccent, Offset(half - end, 0f), Size(end - start, size.height), radius, alpha = alpha)
        drawRoundRect(AppAccent, Offset(half + start, 0f), Size(end - start, size.height), radius, alpha = alpha)
    }
}
