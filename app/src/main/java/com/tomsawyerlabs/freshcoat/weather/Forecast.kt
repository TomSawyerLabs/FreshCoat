package com.tomsawyerlabs.freshcoat.weather

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/** One day of a `weather.get_forecasts` (type `daily`) answer. */
data class DayForecast(
    val date: LocalDate,
    val condition: String?,
    val high: Double?,
    val low: Double?,
    /** Percent, when the source gives one. */
    val precipitationChance: Int?,
)

object Forecasts {
    /** The entity's part of the response: `{"forecast": [...]}`. Days are dated in [zone]. */
    fun parse(response: JsonObject, zone: ZoneId): List<DayForecast> {
        val days = response["forecast"]?.jsonArray ?: return emptyList()
        return days.map { it.jsonObject }.map { day ->
            fun num(key: String) = day[key]?.jsonPrimitive?.doubleOrNull
            DayForecast(
                date = OffsetDateTime.parse(day.getValue("datetime").jsonPrimitive.content).atZoneSameInstant(zone).toLocalDate(),
                condition = day["condition"]?.jsonPrimitive?.contentOrNull,
                high = num("temperature"),
                low = num("templow"),
                precipitationChance = num("precipitation_probability")?.toInt(),
            )
        }
    }
}

/** HA's weather conditions (https://www.home-assistant.io/integrations/weather/), as a symbol and a label. */
fun conditionSymbol(condition: String?): String = when (condition) {
    "clear-night" -> "🌙"
    "cloudy" -> "☁️"
    "exceptional" -> "⚠️"
    "fog" -> "🌫️"
    "hail" -> "🌨️"
    "lightning" -> "🌩️"
    "lightning-rainy" -> "⛈️"
    "partlycloudy" -> "⛅"
    "pouring" -> "🌧️"
    "rainy" -> "🌦️"
    "snowy" -> "❄️"
    "snowy-rainy" -> "🌨️"
    "sunny" -> "☀️"
    "windy", "windy-variant" -> "💨"
    else -> "·"
}

fun conditionLabel(condition: String?): String = when (condition) {
    "clear-night" -> "Clear"
    "cloudy" -> "Cloudy"
    "exceptional" -> "Exceptional"
    "fog" -> "Fog"
    "hail" -> "Hail"
    "lightning" -> "Lightning"
    "lightning-rainy" -> "Thunderstorms"
    "partlycloudy" -> "Partly cloudy"
    "pouring" -> "Pouring"
    "rainy" -> "Rain"
    "snowy" -> "Snow"
    "snowy-rainy" -> "Sleet"
    "sunny" -> "Sunny"
    "windy", "windy-variant" -> "Windy"
    null -> ""
    else -> condition
}
