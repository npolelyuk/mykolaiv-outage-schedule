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

/**
 * Название для карточки и виджета: они показывают то, что сейчас, а не прогноз.
 * Длинные названия разбиты на две строки.
 */
val PowerStatus.currentTitle: String
    get() = when (this) {
        PowerStatus.OFF -> CURRENT_OUTAGE_TITLE
        PowerStatus.SURE_OFF -> "Додаткове\nвідключення"
        PowerStatus.MAYBE -> "Заживлення/\nзнеструмлення"
        PowerStatus.POSSIBLE_OUTAGE -> "Відключення\nможливе"
        PowerStatus.ON -> title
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
        PowerStatus.POSSIBLE_OUTAGE -> Color(0xFF8A6F00)
        PowerStatus.ON -> Color(0xFF0B8A50)
        null -> Color(0xFF5B6472)
    }
