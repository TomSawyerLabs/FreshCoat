package com.tomsawyerlabs.freshcoat.ha

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What the sign-in screen starts with: HA's own default address on a LAN. */
const val DEFAULT_HA_URL = "http://homeassistant.local:8123"

/**
 * The Home Assistant address typed at sign-in, or null if it isn't one we
 * connect to: https anywhere, or plain http only to a `.local` host on the
 * LAN. That matches `res/xml/network_security_config.xml`, which permits
 * cleartext to `.local` hosts and nowhere else.
 */
fun parseHaUrl(text: String): HttpUrl? {
    val url = text.trim().toHttpUrlOrNull() ?: return null
    return url.takeIf { it.isHttps || it.host.endsWith(".local") }
}
