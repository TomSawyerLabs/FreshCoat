package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomsawyerlabs.freshcoat.config.WeatherConfig
import com.tomsawyerlabs.freshcoat.ha.EntityState
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import com.tomsawyerlabs.freshcoat.weather.DayForecast
import com.tomsawyerlabs.freshcoat.weather.Forecasts
import com.tomsawyerlabs.freshcoat.weather.conditionLabel
import com.tomsawyerlabs.freshcoat.weather.conditionSymbol
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** Now (from the entity) and the daily forecast (`weather.get_forecasts`, refreshed with the entity). */
@Composable
fun WeatherPane(config: WeatherConfig, state: EntityState?, ha: HomeAssistant, modifier: Modifier = Modifier) {
    val forecast by rememberPolled(state?.lastChanged, FORECAST_MS) {
        Forecasts.parse(
            ha.fetchFromService("weather", "get_forecasts", config.entity, buildJsonObject { put("type", JsonPrimitive("daily")) }),
            ZoneId.systemDefault(),
        )
    }
    val attrs = state?.attributes
    val unit = attrs?.get("temperature_unit")?.jsonPrimitive?.contentOrNull ?: "°"
    val temperature = attrs?.get("temperature")?.jsonPrimitive?.doubleOrNull
    val humidity = attrs?.get("humidity")?.jsonPrimitive?.doubleOrNull
    val condition = state?.state?.takeUnless { it == "unavailable" || it == "unknown" }

    Panel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(conditionSymbol(condition), fontSize = 40.sp)
            Text(temperature?.let { "${it.roundToInt()}$unit" } ?: "—", fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Column {
                Text(if (condition == null) "Weather offline" else conditionLabel(condition), fontSize = 18.sp)
                if (humidity != null) Text("Humidity ${humidity.roundToInt()}%", fontSize = 14.sp, color = Palette.textDim)
            }
        }
        when (val f = forecast) {
            is Fetched.Ok -> ForecastRow(f.value.take(config.forecastDays), Modifier.fillMaxWidth().padding(top = 10.dp))
            is Fetched.Failed -> Text("Forecast unavailable: ${f.message}", color = Palette.error, fontSize = 13.sp)
            Fetched.Loading -> Unit
        }
    }
}

@Composable
private fun ForecastRow(days: List<DayForecast>, modifier: Modifier) {
    val today = LocalDate.now()
    Row(modifier, horizontalArrangement = Arrangement.SpaceBetween) {
        days.forEach { d ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Text(
                    if (d.date == today) "Today" else d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US),
                    fontSize = 13.sp,
                    color = Palette.textDim,
                )
                // A daily forecast is for the day: some sources (met.no) still call a clear one "clear-night".
                Text(conditionSymbol(if (d.condition == "clear-night") "sunny" else d.condition), fontSize = 22.sp)
                Text(d.high?.let { "${it.roundToInt()}°" } ?: "—", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(d.low?.let { "${it.roundToInt()}°" } ?: "", fontSize = 13.sp, color = Palette.textDim)
                d.precipitationChance?.takeIf { it >= 20 }?.let {
                    Text("$it%", fontSize = 12.sp, color = Palette.blue, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

private const val FORECAST_MS = 30 * 60_000L
