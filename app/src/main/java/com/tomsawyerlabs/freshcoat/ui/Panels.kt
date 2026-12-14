package com.tomsawyerlabs.freshcoat.ui

import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** The rounded card every main-screen panel sits in. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.clip(shape).background(Palette.surface).border(1.dp, Palette.divider, shape).padding(14.dp),
        content = content,
    )
}

/** The latest answer of [fetch], or its failure. */
sealed interface Fetched<out T> {
    data object Loading : Fetched<Nothing>

    data class Ok<T>(val value: T) : Fetched<T>

    data class Failed(val message: String) : Fetched<Nothing>
}

/**
 * Runs [fetch] now, then every [everyMs] (every [RETRY_MS] after a failure),
 * and again whenever [key] changes. A failure keeps the last good value
 * showing; it only shows when there never was one.
 */
@Composable
fun <T> rememberPolled(key: Any?, everyMs: Long, fetch: suspend () -> T): State<Fetched<T>> =
    produceState<Fetched<T>>(Fetched.Loading, key) {
        while (true) {
            val ok = try {
                value = Fetched.Ok(fetch())
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("FreshCoat/Poll", "fetch failed", e)
                if (value !is Fetched.Ok) value = Fetched.Failed(e.message ?: e.javaClass.simpleName)
                false
            }
            delay(if (ok) everyMs else RETRY_MS)
        }
    }

private const val RETRY_MS = 15_000L

/** An image from [url] (album art), downscaled to about [maxPx]; null until loaded or if it fails. */
@Composable
fun rememberRemoteImage(http: OkHttpClient, url: HttpUrl?, maxPx: Int): State<ImageBitmap?> =
    produceState<ImageBitmap?>(null, url) {
        value = null
        if (url == null) return@produceState
        value = try {
            withContext(Dispatchers.IO) {
                http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    check(r.isSuccessful) { "HTTP ${r.code}" }
                    val bytes = r.body.bytes()
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (bounds.outWidth / (sample * 2) >= maxPx) sample *= 2
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                        ?.asImageBitmap()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("FreshCoat/Image", "couldn't load $url", e)
            null
        }
    }
