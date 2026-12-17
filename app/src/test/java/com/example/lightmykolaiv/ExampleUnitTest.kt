package com.example.lightmykolaiv

import org.junit.Test
import org.junit.Assert.*
import java.time.LocalDate
import java.time.LocalDateTime

class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun testDateParsingFromApi() {
        val date = ScraperRepository.parseDateFromApi("2026-11-04T22:00:00.000000Z")
        assertEquals(LocalDate.of(2026, 11, 5), date)
    }

    @Test
    fun testTimerLooksAheadIntoTomorrow() {
        val todayDate = LocalDate.of(2026, 11, 5)
        val tomorrowDate = LocalDate.of(2026, 11, 6)

        // Today: slots 40..47 are ON (20:00 to 24:00, 4 hours)
        val todayHours = (0..47).map { i ->
            HourData(i, if (i >= 40) PowerStatus.ON else PowerStatus.OFF)
        }
        val todayGroup = GroupSchedule("1.1", todayHours)

        // Tomorrow: slots 0..5 are ON (00:00 to 03:00, 3 hours), slot 6 is MAYBE (03:00)
        val tomorrowHours = (0..47).map { i ->
            val status = when {
                i < 6 -> PowerStatus.ON
                i == 6 -> PowerStatus.MAYBE
                else -> PowerStatus.OFF
            }
            HourData(i, status)
        }
        val tomorrowGroup = GroupSchedule("1.1", tomorrowHours)

        val schedule = FullSchedule(
            today = DaySchedule(todayDate, mapOf("1.1" to todayGroup)),
            tomorrow = DaySchedule(tomorrowDate, mapOf("1.1" to tomorrowGroup)),
            days = listOf(
                DaySchedule(todayDate, mapOf("1.1" to todayGroup)),
                DaySchedule(tomorrowDate, mapOf("1.1" to tomorrowGroup))
            ),
            lastUpdated = LocalDateTime.now()
        )

        // Now is 20:00:00
        val now = todayDate.atTime(20, 0, 0)
        val timeUntilChange = MainViewModel.calculateTimeUntilChange(schedule, "1.1", now)

        assertNotNull(timeUntilChange)
        assertEquals(7L, timeUntilChange!!.hours)
        assertEquals(0L, timeUntilChange.minutes)
        assertEquals(0L, timeUntilChange.seconds)
        assertEquals(PowerStatus.MAYBE, timeUntilChange.nextStatus)
    }

    @Test
    fun testTimerWithoutTomorrowStopsAtMidnight() {
        val todayDate = LocalDate.of(2026, 11, 5)
        val todayHours = (0..47).map { i ->
            HourData(i, if (i >= 40) PowerStatus.ON else PowerStatus.OFF)
        }
        val todayGroup = GroupSchedule("1.1", todayHours)

        val schedule = FullSchedule(
            today = DaySchedule(todayDate, mapOf("1.1" to todayGroup)),
            tomorrow = null,
            days = listOf(DaySchedule(todayDate, mapOf("1.1" to todayGroup))),
            lastUpdated = LocalDateTime.now()
        )

        val now = todayDate.atTime(20, 0, 0)
        val timeUntilChange = MainViewModel.calculateTimeUntilChange(schedule, "1.1", now)

        assertNotNull(timeUntilChange)
        assertEquals(4L, timeUntilChange!!.hours)
        assertEquals(0L, timeUntilChange.minutes)
        assertEquals(0L, timeUntilChange.seconds)
    }

    @Test
    fun testTomorrowScheduleDetection() {
        val today = LocalDate.of(2026, 11, 5)
        val tomorrow = LocalDate.of(2026, 11, 6)

        val scheduleWithoutTomorrow = FullSchedule(
            today = DaySchedule(today, emptyMap()),
            tomorrow = null
        )
        assertFalse(scheduleWithoutTomorrow.hasTomorrow)

        val scheduleWithTomorrow = FullSchedule(
            today = DaySchedule(today, emptyMap()),
            tomorrow = DaySchedule(tomorrow, mapOf("3.1" to GroupSchedule("3.1", listOf(HourData(0, PowerStatus.ON)))))
        )
        assertTrue(scheduleWithTomorrow.hasTomorrow)
        assertEquals(tomorrow, scheduleWithTomorrow.tomorrow?.date)
    }

    @Test
    fun testSeriesPriorityWithPossibleOutageAndOverlappingRecords() {
        // Queue "1.1" has outage_queue_id = 14
        val series = listOf(
            // Slot 1: OFF followed by POSSIBLE_OUTAGE -> must remain OFF
            ScheduleSeries(outage_queue_id = 14, time_series_id = 1, type = "OFF"),
            ScheduleSeries(outage_queue_id = 14, time_series_id = 1, type = "POSSIBLE_OUTAGE"),
            // Slot 2: PROBABLY_OFF followed by POSSIBLE_OUTAGE -> must remain MAYBE
            ScheduleSeries(outage_queue_id = 14, time_series_id = 2, type = "PROBABLY_OFF"),
            ScheduleSeries(outage_queue_id = 14, time_series_id = 2, type = "POSSIBLE_OUTAGE"),
            // Slot 3: OFF then SURE_OFF then POSSIBLE_OUTAGE -> must remain OFF
            ScheduleSeries(outage_queue_id = 14, time_series_id = 3, type = "OFF"),
            ScheduleSeries(outage_queue_id = 14, time_series_id = 3, type = "SURE_OFF"),
            ScheduleSeries(outage_queue_id = 14, time_series_id = 3, type = "POSSIBLE_OUTAGE"),
            // Slot 4: standalone POSSIBLE_OUTAGE -> POSSIBLE_OUTAGE
            ScheduleSeries(outage_queue_id = 14, time_series_id = 4, type = "POSSIBLE_OUTAGE"),
            // Slot 5: POSSIBLE_OUTAGE followed by ENABLE -> ON
            ScheduleSeries(outage_queue_id = 14, time_series_id = 5, type = "POSSIBLE_OUTAGE"),
            ScheduleSeries(outage_queue_id = 14, time_series_id = 5, type = "ENABLE")
            // Slot 6: absent -> ON
        )

        val groups = ScraperRepository.buildGroupsFromSeries(series)
        val queue11 = groups["1.1"]!!

        assertEquals(PowerStatus.OFF, queue11.hours[0].status)
        assertEquals(PowerStatus.MAYBE, queue11.hours[1].status)
        assertEquals(PowerStatus.OFF, queue11.hours[2].status)
        assertEquals(PowerStatus.POSSIBLE_OUTAGE, queue11.hours[3].status)
        assertEquals(PowerStatus.ON, queue11.hours[4].status)
        assertEquals(PowerStatus.ON, queue11.hours[5].status)
    }

    @Test
    fun testEmergencyOutageMappingAndSummary() {
        val rawGav = listOf(
            OutageQueueApiItem(id = 1, name = "1", type_id = 1, enabled = 1, deleted = 0),
            OutageQueueApiItem(id = 2, name = "2", type_id = 1, enabled = 0, deleted = 0),
            OutageQueueApiItem(id = 29, name = "1(Р)", type_id = 1, enabled = 1, deleted = 0),
            OutageQueueApiItem(id = 99, name = "OLD", type_id = 1, enabled = 1, deleted = 1)
        )
        val rawSgav = listOf(
            OutageQueueApiItem(id = 11, name = "1", type_id = 2, enabled = 0, deleted = 0),
            OutageQueueApiItem(id = 12, name = "2", type_id = 2, enabled = 1, deleted = 0)
        )

        val gav = ScraperRepository.mapOutageQueues(rawGav, isSpecial = false)
        val sgav = ScraperRepository.mapOutageQueues(rawSgav, isSpecial = true)
        val state = EmergencyOutageState(gav = gav, sgav = sgav)

        assertEquals(3, gav.size)
        assertEquals(2, sgav.size)
        assertTrue(state.isLoaded)
        assertTrue(state.hasActiveOutages)
        assertEquals(3, state.totalActiveCount)
        assertEquals("ГАВ 1, ГАВ 1(Р), СГАВ 2", state.activeSummaryText())
        assertEquals("gav:1,gav:29,sgav:12", state.activeSignature())
    }

    @Test
    fun testUpdateCheckerVersionAndNotes() {
        assertTrue(UpdateChecker.isNewerVersion("v1.8.1", "1.8.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.8.1", "1.7.3"))
        assertFalse(UpdateChecker.isNewerVersion("v1.8.1", "1.8.1"))
        assertFalse(UpdateChecker.isNewerVersion("1.8.0", "1.8.1"))

        assertEquals(
            "v1.8.1",
            UpdateChecker.extractTagFromReleaseUrl("https://github.com/npolelyuk/mykolaiv-outage-schedule/releases/tag/v1.8.1")
        )

        val formatted = UpdateChecker.formatReleaseNotes("### Виправлено\n- **Оновлення** `check`\n---\n**Full Changelog**: https://github.com/x")
        assertEquals("Виправлено\n• Оновлення check", formatted)
    }
}