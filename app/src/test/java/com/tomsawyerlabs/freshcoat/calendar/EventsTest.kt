package com.tomsawyerlabs.freshcoat.calendar

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class EventsTest {
    private val zone = ZoneId.of("America/Los_Angeles")

    private val response = Json.parseToJsonElement(
        """
        {"events": [
          {"start": "2026-12-15T09:00:00-08:00", "end": "2026-12-15T11:30:00-08:00", "summary": "Team A"},
          {"start": "2026-12-14", "end": "2026-12-15", "summary": "Setup day"},
          {"start": "2026-12-16T22:00:00-08:00", "end": "2026-12-17T02:00:00-08:00", "summary": "Overnight", "location": "Field"},
          {"start": "2026-12-15T17:00:00+00:00", "end": "2026-12-15T18:00:00+00:00", "summary": ""}
        ]}
        """.trimIndent(),
    ).jsonObject

    @Test
    fun `parses timed and all-day events into local time, sorted`() {
        val events = Events.parse(response, zone)
        assertEquals(listOf("Setup day", "(no title)", "Team A", "Overnight"), events.map { it.summary })
        // 17:00Z is 9 AM Pacific.
        assertEquals("9:00 AM", Events.clock(events[1].start))
        assertEquals(true, events[0].allDay)
        assertEquals("Field", events[3].location)
    }

    @Test
    fun `groups by day, skipping empty days, and splits an overnight event`() {
        val days = Events.byDay(Events.parse(response, zone), LocalDate.of(2026, 12, 14), 7)
        assertEquals(
            listOf(LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 17)),
            days.map { it.first },
        )
        assertEquals(listOf("All day"), days[0].second.map { it.time })
        assertEquals(listOf("9:00 AM – 10:00 AM", "9:00 AM – 11:30 AM"), days[1].second.map { it.time })
        assertEquals(listOf("From 10:00 PM"), days[2].second.map { it.time })
        assertEquals(listOf("Until 2:00 AM"), days[3].second.map { it.time })
    }

    @Test
    fun `an all-day event ends before its end date`() {
        val days = Events.byDay(Events.parse(response, zone), LocalDate.of(2026, 12, 14), 2)
        assertEquals(listOf("Setup day"), days[0].second.map { it.event.summary })
        assertEquals(false, days[1].second.any { it.event.summary == "Setup day" })
    }
}
