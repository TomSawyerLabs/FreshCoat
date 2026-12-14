package com.tomsawyerlabs.freshcoat.calendar

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One event from `calendar.get_events`, in local time. All-day events end at the start of their (exclusive) end date. */
data class CalendarEvent(
    val summary: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val location: String?,
)

/** A day's line in the list: the event and how its time reads on that day. */
data class DayEntry(val event: CalendarEvent, val time: String)

object Events {
    /** The entity's part of the response: `{"events": [...]}`; times end up in [zone]. */
    fun parse(response: JsonObject, zone: ZoneId): List<CalendarEvent> {
        val events = response["events"]?.jsonArray ?: return emptyList()
        return events.map { it.jsonObject }.map { e ->
            val start = e.getValue("start").jsonPrimitive.content
            val end = e.getValue("end").jsonPrimitive.content
            val allDay = !start.contains('T')
            CalendarEvent(
                summary = e["summary"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "(no title)",
                start = local(start, zone),
                end = local(end, zone),
                allDay = allDay,
                location = e["location"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            )
        }.sortedWith(compareBy({ it.start }, { it.summary }))
    }

    private fun local(text: String, zone: ZoneId): LocalDateTime =
        if (text.contains('T')) {
            OffsetDateTime.parse(text).atZoneSameInstant(zone).toLocalDateTime()
        } else {
            LocalDate.parse(text).atStartOfDay()
        }

    /**
     * The calendar's "list week": each day from [from] for [days] days that
     * has something on it, with every event touching that day (a multi-day
     * event shows on each).
     */
    fun byDay(events: List<CalendarEvent>, from: LocalDate, days: Int): List<Pair<LocalDate, List<DayEntry>>> =
        (0 until days).map { from.plusDays(it.toLong()) }.mapNotNull { day ->
            val dayStart = day.atStartOfDay()
            val dayEnd = day.plusDays(1).atStartOfDay()
            val entries = events
                .filter { it.start < dayEnd && (it.end > dayStart || (it.end == it.start && it.start >= dayStart)) }
                .map { DayEntry(it, timeOn(it, dayStart, dayEnd)) }
            if (entries.isEmpty()) null else day to entries
        }

    private fun timeOn(e: CalendarEvent, dayStart: LocalDateTime, dayEnd: LocalDateTime): String {
        if (e.allDay) return "All day"
        val startsToday = e.start >= dayStart
        val endsToday = e.end <= dayEnd
        return when {
            startsToday && endsToday -> if (e.end == e.start) clock(e.start) else "${clock(e.start)} – ${clock(e.end)}"
            startsToday -> "From ${clock(e.start)}"
            endsToday -> "Until ${clock(e.end)}"
            else -> "All day"
        }
    }

    private val clockFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

    fun clock(t: LocalDateTime): String = t.format(clockFormat)
}
