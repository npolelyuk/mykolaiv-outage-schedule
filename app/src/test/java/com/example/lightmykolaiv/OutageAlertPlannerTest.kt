package com.example.lightmykolaiv

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class OutageAlertPlannerTest {
    private val today = LocalDate.of(2026, 11, 5)
    private val settings = AlertSettings(minutesBeforeOff = 15, minutesBeforeOn = 5, notifyOnYellow = false)

    private fun day(date: LocalDate, status: (Int) -> PowerStatus) =
        DaySchedule(date, mapOf("1.1" to GroupSchedule("1.1", (0..47).map { HourData(it, status(it)) })))

    private fun alerts(schedule: FullSchedule, hour: Int, minute: Int, s: AlertSettings = settings) =
        OutageAlertPlanner.upcomingAlerts(schedule, "1.1", today.atTime(hour, minute), s)

    // Відключення 18:00–20:00
    private val evening = FullSchedule(listOf(day(today) { if (it in 36..39) PowerStatus.OFF else PowerStatus.ON }))

    @Test
    fun alertsComeExactlyAtChosenLeadTime() {
        val result = alerts(evening, 12, 0)

        assertEquals(listOf(PowerStatus.OFF, PowerStatus.ON), result.map { it.status })
        assertEquals(today.atTime(17, 45), result[0].trigger)
        assertEquals(today.atTime(18, 0), result[0].target)
        assertEquals(today.atTime(19, 55), result[1].trigger)
    }

    @Test
    fun outageInProgressLeavesOnlyRestoreAlert() {
        assertEquals(listOf(today.atTime(20, 0)), alerts(evening, 18, 30).map { it.target })
    }

    @Test
    fun justStartedOutageIsStillReportedWithinGrace() {
        assertEquals(today.atTime(18, 0), alerts(evening, 18, 4).first().target)
        assertEquals(today.atTime(20, 0), alerts(evening, 18, 6).first().target)
    }

    @Test
    fun yellowZoneCountsAsRestoreOnlyWhenEnabled() {
        val schedule = FullSchedule(listOf(day(today) {
            when (it) {
                in 36..39 -> PowerStatus.OFF
                in 40..41 -> PowerStatus.MAYBE
                else -> PowerStatus.ON
            }
        }))

        assertEquals(today.atTime(21, 0), alerts(schedule, 18, 30).single().target)
        val withYellow = alerts(schedule, 18, 30, settings.copy(notifyOnYellow = true)).single()
        assertEquals(today.atTime(20, 0), withYellow.target)
        assertEquals(PowerStatus.MAYBE, withYellow.status)
    }

    @Test
    fun outageAtMidnightIsPlannedFromTomorrowSchedule() {
        val schedule = FullSchedule(listOf(
            day(today) { PowerStatus.ON },
            day(today.plusDays(1)) { if (it < 4) PowerStatus.OFF else PowerStatus.ON }
        ))

        val first = alerts(schedule, 20, 0).first()
        assertEquals(today.plusDays(1).atStartOfDay(), first.target)
        assertEquals(today.atTime(23, 45), first.trigger)
    }

    @Test
    fun outageContinuingPastMidnightIsNotAnnouncedAgain() {
        val schedule = FullSchedule(listOf(
            day(today) { if (it >= 44) PowerStatus.OFF else PowerStatus.ON },
            day(today.plusDays(1)) { if (it < 4) PowerStatus.OFF else PowerStatus.ON }
        ))

        assertEquals(listOf(today.plusDays(1).atTime(2, 0)), alerts(schedule, 23, 0).map { it.target })
    }

    @Test
    fun additionalOutageRightAfterPlannedOneIsNotAnnouncedAgain() {
        val schedule = FullSchedule(listOf(day(today) {
            when (it) {
                in 36..37 -> PowerStatus.OFF
                in 38..39 -> PowerStatus.SURE_OFF
                else -> PowerStatus.ON
            }
        }))

        assertEquals(listOf(today.atTime(18, 0), today.atTime(20, 0)), alerts(schedule, 12, 0).map { it.target })
    }

    @Test
    fun oldScheduleGivesNoAlerts() {
        val schedule = FullSchedule(listOf(day(today.minusDays(1)) { if (it in 36..39) PowerStatus.OFF else PowerStatus.ON }))

        assertTrue(alerts(schedule, 12, 0).isEmpty())
    }

    @Test
    fun minutesLeftAreRoundedUp() {
        assertEquals(15, OutageAlertPlanner.minutesLeft(today.atTime(17, 45, 1), today.atTime(18, 0)))
        assertEquals(0, OutageAlertPlanner.minutesLeft(today.atTime(18, 1), today.atTime(18, 0)))
    }
}
