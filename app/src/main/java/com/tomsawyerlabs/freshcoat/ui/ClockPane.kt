package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.calendar.Events
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The time and date, from the tablet's own clock. No card around it: it isn't a button. */
@Composable
fun ClockPane(modifier: Modifier = Modifier) {
    // Looks every second, so a corrected clock or time zone shows at once; redraws only when the minute changes.
    val now by produceState(thisMinute()) {
        while (true) {
            delay(1000 - System.currentTimeMillis() % 1000)
            value = thisMinute()
        }
    }
    BoxWithConstraints(modifier.padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
        // Bigger where there's room (a wall tablet, read from across the shop).
        val scale = if (maxWidth < 400.dp) 1f else 1.5f
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp * scale),
        ) {
            Text(Events.clock(now), fontSize = 38.sp * scale, lineHeight = 44.sp * scale, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            Column {
                Text(now.format(WEEKDAY), fontSize = 15.sp * scale, lineHeight = 19.sp * scale, maxLines = 1, softWrap = false)
                Text(now.format(DATE), fontSize = 15.sp * scale, lineHeight = 19.sp * scale, color = Palette.textDim, maxLines = 1, softWrap = false)
            }
        }
    }
}

private fun thisMinute(): LocalDateTime = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)

private val WEEKDAY = DateTimeFormatter.ofPattern("EEE", Locale.US)
private val DATE = DateTimeFormatter.ofPattern("MMM d", Locale.US)
