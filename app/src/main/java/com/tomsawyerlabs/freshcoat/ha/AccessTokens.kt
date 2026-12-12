package com.tomsawyerlabs.freshcoat.ha

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl

/**
 * Hands out a current access token, refreshing it from the saved refresh
 * token when it is within a minute of expiring.
 */
class AccessTokens(
    private val auth: HaAuth,
    private val base: HttpUrl,
    private val refreshToken: String,
    initial: HaAuth.Tokens? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private var current: HaAuth.Tokens? = initial

    /** Throws [HaAuth.InvalidGrantException] if the login was revoked. */
    suspend fun get(): String = mutex.withLock {
        val tokens = current
        if (tokens != null && tokens.expiresAtMillis - now() > MARGIN_MS) return tokens.accessToken
        auth.refresh(base, refreshToken).also { current = it }.accessToken
    }

    /** HA rejected the token anyway (clock skew, server restart): refresh next time. */
    suspend fun invalidate() = mutex.withLock { current = null }

    private companion object {
        const val MARGIN_MS = 60_000L
    }
}
