package com.example.lightmykolaiv

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class ScheduleAvailabilityTest {
    private val today = LocalDate.of(2026, 11, 5)
    private val updatedAt = LocalDateTime.of(2026, 11, 5, 9, 15, 30)

    // Полночь 6 ноября по Киеву
    private val tomorrowFrom = "2026-11-05T22:00:00.000000Z"

    private fun response(from: String?) = ScheduleResponse(
        from = from,
        series = listOf(ScheduleSeries(outage_queue_id = 14, time_series_id = 3, type = "OFF"))
    )

    @Test
    fun missingTodayIsNotReplacedByAnotherDay() {
        val schedule = ScraperRepository.buildSchedule(listOf(response(tomorrowFrom)), updatedAt)

        assertNull(schedule.getGroup(today, "1.1"))
        assertNotNull(schedule.getGroup(today.plusDays(1), "1.1"))
        assertNull(MainViewModel.calculateTimeUntilChange(schedule, "1.1", today.atTime(12, 0)))
    }

    @Test
    fun recordsWithUnreadableDateAreSkipped() {
        val schedule = ScraperRepository.buildSchedule(listOf(response(null), response("???")), updatedAt)

        assertTrue(schedule.days.isEmpty())
    }

    @Test
    fun savedScheduleSurvivesRestartWithItsDates() {
        val saved = ScraperRepository.buildSchedule(listOf(response(tomorrowFrom)), updatedAt)

        val restored = ScheduleStore.decode(ScheduleStore.encode(saved))!!

        assertEquals(saved, restored)
        assertEquals(PowerStatus.OFF, restored.getGroup(today.plusDays(1), "1.1")!!.hours[2].status)
        // Через день сохранённый график уже не считается сегодняшним
        assertNull(restored.getGroup(today.plusDays(2), "1.1"))
    }

    @Test
    fun damagedCacheIsIgnored() {
        assertNull(ScheduleStore.decode("{\"days\":{\"oops\":{}}}"))
        assertNull(ScheduleStore.decode("not json"))
        assertNull(ScheduleStore.decode(""))
    }
}
