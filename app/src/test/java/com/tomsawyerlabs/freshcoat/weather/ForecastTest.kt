package com.tomsawyerlabs.freshcoat.weather

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ForecastTest {
    @Test
    fun `dates the days in local time and keeps missing values missing`() {
        val response = Json.parseToJsonElement(
            """
            {"forecast": [
              {"datetime": "2026-12-14T20:00:00+00:00", "condition": "rainy", "temperature": 56, "templow": 44.5, "precipitation_probability": 80},
              {"datetime": "2026-12-15T07:30:00+00:00", "condition": "sunny", "temperature": 60}
            ]}
            """.trimIndent(),
        ).jsonObject
        val days = Forecasts.parse(response, ZoneId.of("America/Los_Angeles"))
        assertEquals(LocalDate.of(2026, 12, 14), days[0].date)
        assertEquals(44.5, days[0].low!!, 0.0)
        assertEquals(80, days[0].precipitationChance)
        // 07:30Z on the 15th is still the 14th in Pacific time.
        assertEquals(LocalDate.of(2026, 12, 14), days[1].date)
        assertNull(days[1].low)
        assertEquals("Sunny", conditionLabel(days[1].condition))
    }
}
