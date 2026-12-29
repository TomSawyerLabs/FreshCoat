package com.tomsawyerlabs.freshcoat.kiosk

import com.tomsawyerlabs.freshcoat.config.AdminConfig
import com.tomsawyerlabs.freshcoat.config.DeviceProfile
import org.junit.Assert.assertEquals
import org.junit.Test

class TabletAccessTest {
    private val access = TabletAccess(
        DeviceProfile("Wall Tablet", kiosk = true, keepScreenOn = true, showMarker = true, turnMap = false),
        AdminConfig("pbkdf2-sha256$1000\$c2FsdA==\$aGFzaA==", 5),
    )

    @Test
    fun `reads back what it saved`() = assertEquals(access, TabletAccess.fromJson(access.toJson()))

    @Test
    fun `reads what a build with more settings saved`() =
        assertEquals(access, TabletAccess.fromJson(access.toJson().replaceFirst("{\"name\"", "{\"some_new_key\":true,\"name\"")))
}
