package com.example.lightmykolaiv

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.TypedValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Крупнее этого текст приложения не становится: дальше на экран не помещаются даже отдельные слова. */
const val MAX_FONT_SCALE = 1.5f

/** Вызывать из attachBaseContext: ограничение действует и на шторки с диалогами, у них свои окна. */
fun Activity.limitFontScale(base: Context) {
    if (base.resources.configuration.fontScale > MAX_FONT_SCALE) {
        applyOverrideConfiguration(Configuration().apply { fontScale = MAX_FONT_SCALE })
    }
}

/** Системный текст заметно крупнее обычного, и раскладку пора перестраивать. */
val isLargeText: Boolean
    @Composable get() = LocalDensity.current.fontScale > 1.15f

/** Размер, который растёт вместе с системным текстом, но не больше чем в [maxScale] раз. */
@Composable
fun TextUnit.scaledUpTo(maxScale: Float): TextUnit = with(LocalDensity.current) {
    // Через dp, потому что с Android 14 крупный текст увеличивается слабее мелкого
    val max = (value * maxScale).dp
    if (toDp() > max) max.toSp() else this@scaledUpTo
}

/** Размер текста, не зависящий от системного масштаба: место на виджете не растёт вместе с текстом. */
fun TextUnit.withoutFontScale(context: Context): TextUnit {
    val metrics = context.resources.displayMetrics
    val px = value * metrics.density
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        // С Android 14 масштаб нелинейный: крупный текст увеличивается слабее мелкого
        TypedValue.deriveDimension(TypedValue.COMPLEX_UNIT_SP, px, metrics).sp
    } else {
        @Suppress("DEPRECATION")
        (px / metrics.scaledDensity).sp
    }
}

@Composable
fun AppMaterialTheme(content: @Composable () -> Unit) {
    val default = Typography()
    MaterialTheme(
        colorScheme = lightColorScheme(surface = Color(0xFFF8F9FA)),
        // У крупного текста межстрочный интервал считаем от размера шрифта, иначе строки расползаются
        typography = if (isLargeText) default.copy(bodyLarge = default.bodyLarge.copy(lineHeight = 1.35.em)) else default,
        content = content
    )
}

/** Элементы по краям строки. Если вместе они не помещаются, второй переходит на следующую строку. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpreadRow(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content
    )
}

/** Не даёт перенести на новую строку часть времени или длительности, например «30» отдельно от «хв». */
fun String.unbroken(): String = replace(' ', '\u00A0')
