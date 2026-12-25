package com.example.lightmykolaiv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.PowerOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Непрерывный отрезок одного состояния. Может переходить через полночь. */
data class StatusPeriod(
    val start: LocalDateTime,
    val end: LocalDateTime,
    val status: PowerStatus,
    val transition: PowerTransition? = null // Только для жёлтой зоны
)

/** Что показать на главной карточке. [current] равен null, если графика на сегодня нет. */
data class StatusOverview(
    val current: StatusPeriod?,
    val next: StatusPeriod?,
    val nextOutage: StatusPeriod?,
    val knownUntil: LocalDateTime?
)

fun buildStatusOverview(schedule: FullSchedule, queueKey: String, now: LocalDateTime): StatusOverview {
    val today = now.toLocalDate()
    val periods = mutableListOf<StatusPeriod>()
    for (date in listOf(today, today.plusDays(1))) {
        // Без графика на сегодня завтрашний день к текущему состоянию не относится
        val hours = schedule.getGroup(date, queueKey)?.hours ?: break
        for (slot in hours) {
            val start = date.atStartOfDay().plusMinutes(slot.hour * 30L)
            val last = periods.lastOrNull()
            if (last != null && last.status == slot.status) {
                periods[periods.lastIndex] = last.copy(end = start.plusMinutes(30))
            } else {
                periods += StatusPeriod(start, start.plusMinutes(30), slot.status)
            }
        }
    }
    periods.forEachIndexed { i, period ->
        if (period.status == PowerStatus.MAYBE) {
            val transition = PowerTransition.between(periods.getOrNull(i - 1)?.status, periods.getOrNull(i + 1)?.status)
            periods[i] = period.copy(transition = transition)
        }
    }
    val index = periods.indexOfFirst { !now.isBefore(it.start) && now.isBefore(it.end) }
    if (index < 0) return StatusOverview(null, null, null, null)
    // OFF и SURE_OFF подряд для человека одно отключение
    val upcoming = periods.drop(index + 1)
    val outageStart = upcoming.withIndex().firstOrNull { (i, period) ->
        period.status.isOutage && !(if (i == 0) periods[index] else upcoming[i - 1]).status.isOutage
    }
    val nextOutage = outageStart?.let { (i, first) ->
        first.copy(end = upcoming.drop(i).takeWhile { it.status.isOutage }.last().end)
    }
    return StatusOverview(periods[index], upcoming.firstOrNull(), nextOutage, periods.last().end)
}

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")

private fun formatTime(time: LocalDateTime, today: LocalDate): String = when {
    time == today.plusDays(1).atStartOfDay() -> "24:00"
    time.toLocalDate() == today.plusDays(1) -> "завтра ${time.format(timeFormat)}"
    else -> time.format(timeFormat)
}

/** «завтра» пишем один раз, если на завтра приходится весь отрезок. */
private fun formatRange(period: StatusPeriod, today: LocalDate): String {
    val end = if (period.start.toLocalDate() == today) formatTime(period.end, today) else period.end.format(timeFormat)
    return "${formatTime(period.start, today)} – $end"
}

private fun formatDuration(duration: Duration): String {
    val h = duration.toMinutes() / 60
    val m = duration.toMinutes() % 60
    return listOfNotNull("$h год".takeIf { h > 0 }, "$m хв".takeIf { m > 0 || h == 0L }).joinToString(" ")
}

/**
 * [isOutageNow] — обленерго сообщает, что очередь отключена прямо сейчас.
 * [loadFailed] — последняя загрузка не удалась, показаны сохранённые данные.
 */
@Composable
fun StatusCard(
    overview: StatusOverview,
    queue: String,
    now: LocalDateTime,
    lastUpdated: String?,
    isOutageNow: Boolean,
    loadFailed: Boolean,
    isLoading: Boolean,
    onRetry: () -> Unit
) {
    val current = overview.current
    val today = now.toLocalDate()
    val color by animateColorAsState(
        targetValue = if (isOutageNow) PowerStatus.OFF.cardColor else current?.status.cardColor,
        animationSpec = tween(durationMillis = 600),
        label = "statusCardColor"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(12.dp, RoundedCornerShape(32.dp))
            .clip(RoundedCornerShape(32.dp))
            .background(Brush.verticalGradient(listOf(color, lerp(color, Color.Black, 0.22f))))
            .padding(22.dp)
    ) {
        SpreadRow {
            Text(
                "Черга $queue",
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(Color.White.copy(alpha = 0.18f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            if (!loadFailed && lastUpdated != null) {
                Text(
                    "Оновлено $lastUpdated",
                    modifier = Modifier.align(Alignment.CenterVertically),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        // Высота на две строки, чтобы таймер не прыгал при смене состояния
        Box(modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp), contentAlignment = Alignment.CenterStart) {
            val title = when {
                isOutageNow -> CURRENT_OUTAGE_TITLE
                current == null -> "Немає графіка\nна сьогодні"
                else -> current.currentTitle
            }
            val isShort = '\n' !in title
            Text(
                title,
                // Длинные слова и так почти на всю ширину карточки, увеличивать их некуда
                fontSize = when {
                    !isShort -> 31.sp.scaledUpTo(1.15f)
                    title.length > 9 -> (if (LocalConfiguration.current.screenWidthDp < 380) 33.sp else 38.sp).scaledUpTo(1f)
                    else -> 46.sp.scaledUpTo(1.25f)
                },
                lineHeight = if (isShort) 1.09.em else 1.16.em,
                fontWeight = FontWeight.Black,
                color = Color.White
            )
        }
        if (isOutageNow && current != null && current.status != PowerStatus.OFF) {
            Text("За графіком: ${current.shortTitle}", fontSize = 13.sp, color = Color.White)
        }

        if (current != null) {
            val left = Duration.between(now, current.end).coerceAtLeast(Duration.ZERO)
            Spacer(Modifier.height(10.dp))
            Text(
                "%d:%02d:%02d".format(left.toHours(), left.toMinutes() % 60, left.seconds % 60),
                fontSize = 54.sp.scaledUpTo(1.15f),
                lineHeight = 1.07.em,
                maxLines = 1,
                fontWeight = FontWeight.Black,
                // Цифры одной ширины, чтобы таймер не дрожал каждую секунду
                style = TextStyle(fontFeatureSettings = "tnum"),
                color = Color.White
            )
            Text(
                overview.next?.let { "Далі: ${it.shortTitle}" } ?: "До кінця опублікованого графіка",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )

            Spacer(Modifier.height(16.dp))
            val total = Duration.between(current.start, current.end).seconds.toFloat()
            val passed = (1f - left.seconds / total).coerceIn(0f, 1f)
            Box(
                Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.28f))
            ) {
                Box(Modifier.fillMaxWidth(passed).fillMaxHeight().background(Color.White))
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(current.start, today), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Color.White)
                Text(formatTime(current.end, today), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Color.White)
            }

            Spacer(Modifier.height(16.dp))
            NextOutagePanel(overview, today)
        }

        if (loadFailed) {
            Spacer(Modifier.height(if (current == null) 16.dp else 10.dp))
            LoadFailedPanel(lastUpdated, isLoading, onRetry)
        }
    }
}

@Composable
private fun NextOutagePanel(overview: StatusOverview, today: LocalDate) {
    CardPanel(Color.White.copy(alpha = 0.16f)) {
        Icon(Icons.Default.PowerOff, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            val outage = overview.nextOutage
            Text("Наступне відключення", fontSize = 12.sp, color = Color.White)
            Text(
                if (outage != null) {
                    "${formatRange(outage, today).unbroken()} · " +
                        formatDuration(Duration.between(outage.start, outage.end)).unbroken()
                } else {
                    val untilTomorrow = overview.knownUntil?.isAfter(today.plusDays(1).atStartOfDay()) == true
                    if (untilTomorrow) "У графіку до кінця завтра немає" else "У графіку на сьогодні немає"
                },
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }
    }
}

@Composable
private fun LoadFailedPanel(lastUpdated: String?, isLoading: Boolean, onRetry: () -> Unit) {
    val retryButton = @Composable {
        TextButton(onClick = onRetry, enabled = !isLoading) {
            Text(
                if (isLoading) "Оновлюю…" else "Повторити",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }
    }
    // Крупный текст рядом с кнопкой не помещается, поэтому она уходит под него
    val buttonBelow = isLargeText
    CardPanel(Color.Black.copy(alpha = 0.28f)) {
        Icon(Icons.Default.CloudOff, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Не вдалося оновити", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(
                if (lastUpdated != null) "Збережені дані за $lastUpdated" else "Перевірте інтернет",
                fontSize = 12.sp,
                color = Color.White
            )
            if (buttonBelow) Box(Modifier.offset(x = (-12).dp)) { retryButton() }
        }
        if (!buttonBelow) retryButton()
    }
}

@Composable
private fun CardPanel(color: Color, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(color)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}
