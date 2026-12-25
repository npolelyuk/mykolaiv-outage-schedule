package com.example.lightmykolaiv

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class StatusOverviewTest {
    private val today = LocalDate.of(2026, 11, 5)
    private val tomorrow = today.plusDays(1)

    private fun day(date: LocalDate, status: (Int) -> PowerStatus) =
        DaySchedule(date, mapOf("1.1" to GroupSchedule("1.1", (0..47).map { HourData(it, status(it)) })))

    @Test
    fun periodsAndNextOutageAreJoinedAcrossMidnight() {
        val schedule = FullSchedule(listOf(
            day(today) { if (it >= 46) PowerStatus.OFF else PowerStatus.ON },
            day(tomorrow) { if (it < 2) PowerStatus.SURE_OFF else PowerStatus.ON }
        ))

        val overview = buildStatusOverview(schedule, "1.1", today.atTime(12, 0))

        assertEquals(today.atTime(23, 0), overview.current!!.end)
        assertEquals(PowerStatus.OFF, overview.next!!.status)
        assertEquals(today.atTime(23, 0), overview.nextOutage!!.start)
        assertEquals(tomorrow.atTime(1, 0), overview.nextOutage!!.end)
    }

    @Test
    fun runningOutageIsNotReportedAsNext() {
        val schedule = FullSchedule(listOf(day(today) {
            when (it) {
                in 20..21 -> PowerStatus.OFF
                in 22..23 -> PowerStatus.SURE_OFF
                in 40..41 -> PowerStatus.OFF
                else -> PowerStatus.ON
            }
        }))

        assertEquals(today.atTime(20, 0), buildStatusOverview(schedule, "1.1", today.atTime(10, 15)).nextOutage!!.start)
    }

    @Test
    fun missingTodayGivesNothingEvenIfTomorrowIsKnown() {
        val overview = buildStatusOverview(FullSchedule(listOf(day(tomorrow) { PowerStatus.OFF })), "1.1", today.atTime(12, 0))

        assertEquals(StatusOverview(null, null, null, null), overview)
    }
}
