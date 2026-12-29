package com.tomsawyerlabs.freshcoat.ha

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl

/**
 * The app's one view of Home Assistant. Screens read [states] and call
 * [callService]; nothing else talks to HA. [WebSocketHomeAssistant] is the
 * real backend; tests and previews use a fake.
 */
interface HomeAssistant {
    val connection: StateFlow<ConnectionState>

    /** Live state of every entity in [watch]'s latest set, by entity_id. */
    val states: StateFlow<Map<String, EntityState>>

    /** Replaces the set of entities whose state is kept in [states]. */
    fun watch(entityIds: Set<String>)

    /**
     * Calls a service and returns once HA has run it. Throws [HaException] if
     * HA reports an error, or [NotConnectedException] at once if there is no
     * connection, so a tap never waits on a reconnect.
     */
    suspend fun callService(domain: String, service: String, data: JsonObject)

    /**
     * Calls a service that returns data (`return_response`), such as
     * `calendar.get_events`, on [entityId], and returns that entity's part
     * of the response. Throws like [callService].
     */
    suspend fun fetchFromService(domain: String, service: String, entityId: String, data: JsonObject): JsonObject

    /** Where HA is, for the plain-HTTP things it serves (`/local/…`, media art). */
    val baseUrl: HttpUrl

    /** The url_path of each dashboard saved in HA from now on (HA's `lovelace_updated` event). */
    val dashboardUpdates: Flow<String>

    /** A dashboard's raw config (`lovelace/config`). Waits for a connection. */
    suspend fun lovelaceConfig(urlPath: String): JsonObject

    /** The signed-in user (`auth/current_user`). Waits for a connection. */
    suspend fun currentUser(): HaUser
}

data class EntityState(
    val entityId: String,
    val state: String,
    val attributes: JsonObject,
    /** Seconds since the epoch, as HA sends it. */
    val lastChanged: Double,
)

data class HaUser(val id: String, val name: String, val isAdmin: Boolean)

sealed interface ConnectionState {
    data object Connecting : ConnectionState

    data object Connected : ConnectionState

    /** Lost or not yet made; retrying. [reason] is the error as it came; [noSuchHost]: HA's name didn't resolve. */
    data class Disconnected(val reason: String, val noSuchHost: Boolean = false) : ConnectionState

    /** HA refused the login. Only signing in again fixes it. */
    data class AuthFailed(val reason: String) : ConnectionState
}

open class HaException(message: String, cause: Throwable? = null) : Exception(message, cause)

class NotConnectedException : HaException("Not connected to Home Assistant")
