package com.example.lightmykolaiv

import androidx.compose.ui.graphics.Color

/** Название состояния, как на off.energy.mk.ua. */
val PowerStatus.title: String
    get() = when (this) {
        PowerStatus.OFF -> "Прогнозоване відключення"
        PowerStatus.SURE_OFF -> "Додаткове відключення"
        PowerStatus.MAYBE -> "Заживлення/знеструмлення"
        PowerStatus.POSSIBLE_OUTAGE -> "Відключення можливе"
        PowerStatus.ON -> "Є світло"
    }

/** Что означает жёлтая зона «Заживлення/знеструмлення» в конкретном месте графика. */
enum class PowerTransition(val title: String) {
    RESTORE("Заживлення"), CUTOFF("Знеструмлення");

    companion object {
        /** Жёлтая зона бывает прямо перед отключением или сразу после него. null, если по соседям не понять. */
        fun between(previous: PowerStatus?, next: PowerStatus?): PowerTransition? = when {
            next?.isOutage == true -> CUTOFF
            previous?.isOutage == true -> RESTORE
            else -> null
        }
    }
}

/**
 * Название для карточки: она показывает то, что сейчас, а не прогноз.
 * Длинные названия разбиты на две строки.
 */
val StatusPeriod.currentTitle: String
    get() = when (status) {
        PowerStatus.OFF -> CURRENT_OUTAGE_TITLE
        PowerStatus.SURE_OFF -> "Додаткове\nвідключення"
        PowerStatus.MAYBE -> transition?.title ?: "Заживлення/\nзнеструмлення"
        PowerStatus.POSSIBLE_OUTAGE -> "Відключення\nможливе"
        PowerStatus.ON -> status.title
    }

/** Название для виджета, заглавными. Места там мало, поэтому самые частые длинные названия сокращены до одного слова. */
val StatusPeriod.widgetTitle: String
    get() = when (status) {
        // Додаткове отличается от обычного только более тёмным фоном
        PowerStatus.OFF, PowerStatus.SURE_OFF -> "ВІДКЛЮЧЕНО"
        PowerStatus.POSSIBLE_OUTAGE -> "МОЖЛИВО"
        else -> currentTitle.uppercase()
    }

/** Название в одну строку для подписей «Далі» и «За графіком» на карточке. */
val StatusPeriod.shortTitle: String
    get() = when (status) {
        PowerStatus.OFF -> "Відключення"
        PowerStatus.MAYBE -> transition?.title ?: status.title
        else -> status.title
    }

const val CURRENT_OUTAGE_TITLE = "Поточне\nвідключення"

/** Цвет на шкале, в легенде и в списках. */
val PowerStatus.segmentColor: Color
    get() = when (this) {
        PowerStatus.OFF -> SegmentRed
        PowerStatus.SURE_OFF -> SegmentSureOff
        PowerStatus.MAYBE -> SegmentYellow
        PowerStatus.POSSIBLE_OUTAGE -> SegmentPossibleOutage
        PowerStatus.ON -> SegmentGreen
    }

/** Фон главной карточки и виджета: темнее шкалы, чтобы белый текст хорошо читался. */
val PowerStatus?.cardColor: Color
    get() = when (this) {
        PowerStatus.OFF -> Color(0xFFD32036)
        PowerStatus.SURE_OFF -> Color(0xFFA3162B)
        PowerStatus.MAYBE -> Color(0xFFB8650A)
        PowerStatus.POSSIBLE_OUTAGE -> Color(0xFFB38C00)
        PowerStatus.ON -> Color(0xFF0B8A50)
        null -> Color(0xFF5B6472)
    }
