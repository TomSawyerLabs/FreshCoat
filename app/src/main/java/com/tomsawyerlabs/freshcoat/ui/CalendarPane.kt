package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.calendar.Events
import com.tomsawyerlabs.freshcoat.config.CalendarConfig
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The next [CalendarConfig.days] days of one calendar, by day (like the "list week" view). */
@Composable
fun CalendarPane(config: CalendarConfig, state: EntityState?, ha: HomeAssistant, modifier: Modifier = Modifier) {
    val zone = ZoneId.systemDefault()
    val days by rememberPolled(state?.lastChanged, CALENDAR_MS) {
        val today = LocalDate.now(zone)
        val start = today.atStartOfDay(zone).toOffsetDateTime()
        val end = today.plusDays(config.days.toLong()).atStartOfDay(zone).toOffsetDateTime()
        val events = Events.parse(
            ha.fetchFromService(
                "calendar",
                "get_events",
                config.entity,
                buildJsonObject {
                    put("start_date_time", JsonPrimitive(start.toString()))
                    put("end_date_time", JsonPrimitive(end.toString()))
                },
            ),
            zone,
        )
        Events.byDay(events, today, config.days)
    }

    Panel(modifier) {
        Text(config.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
        when (val d = days) {
            Fetched.Loading -> Text("Loading…", color = Palette.textDim)
            is Fetched.Failed -> Text("Calendar unavailable: ${d.message}", color = Palette.error, fontSize = 14.sp)
            is Fetched.Ok -> if (d.value.isEmpty()) {
                Text("Nothing in the next ${config.days} days", color = Palette.textDim)
            } else {
                val today = LocalDate.now(zone)
                LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    d.value.forEach { (day, entries) ->
                        item(key = day.toString()) {
                            Text(
                                when (day) {
                                    today -> "Today"
                                    today.plusDays(1) -> "Tomorrow"
                                    else -> day.format(DAY)
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Palette.primary,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        entries.forEachIndexed { i, e ->
                            item(key = "$day/$i") {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(e.time, fontSize = 14.sp, color = Palette.textDim, modifier = Modifier.width(150.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(e.event.summary, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        e.event.location?.let {
                                            Text(it, fontSize = 12.sp, color = Palette.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val DAY = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.US)
private const val CALENDAR_MS = 5 * 60_000L
