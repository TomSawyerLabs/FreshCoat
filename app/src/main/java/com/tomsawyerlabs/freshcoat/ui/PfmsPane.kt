package com.tomsawyerlabs.freshcoat.ui

import android.annotation.SuppressLint
import android.net.http.SslError
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tomsawyerlabs.freshcoat.config.PfmsConfig

/**
 * Which screen a pFMS tablet shows: the HA screen ([showing] null) or one of
 * the pFMS pages. A page, once opened, stays loaded while another shows, so
 * switching back is instant and it keeps its live connection.
 */
@Stable
class PfmsState(val pfms: PfmsConfig) {
    var showing by mutableStateOf<Int?>(null)
        private set

    internal val opened = mutableStateListOf<Int>()
    internal val errors = mutableStateMapOf<Int, String>()
    internal val canGoBack = mutableStateMapOf<Int, Boolean>()
    internal val generation = mutableStateMapOf<Int, Int>()
    internal val views = mutableMapOf<Int, WebView>()

    /** Show page [index], or the HA screen for null. Choosing the page already showing goes back to its start. */
    fun show(index: Int?) {
        if (index != null) {
            if (index == showing) views[index]?.loadUrl(pfms.urlOf(pfms.pages[index]))
            if (index !in opened) opened += index
        }
        showing = index
    }

    internal fun retry(index: Int) {
        errors.remove(index)
        views[index]?.reload() ?: run { generation[index] = (generation[index] ?: 0) + 1 }
    }

    /** The page's renderer died: drop its WebView and start a new one. */
    internal fun rendererGone(index: Int) {
        views.remove(index)
        errors.remove(index)
        canGoBack.remove(index)
        generation[index] = (generation[index] ?: 0) + 1
    }
}

/**
 * pFMS mode: [home] or one pFMS page fills the screen. One button at the
 * bottom middle opens a chooser of Home and the pages, so switching takes two
 * deliberate taps and a stray touch can't change the screen.
 */
@Composable
fun PfmsNavigation(state: PfmsState, home: @Composable () -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    val choose = { page: Int? ->
        state.show(page)
        choosing = false
    }
    Box(Modifier.fillMaxSize()) {
        if (state.showing == null) home()
        PfmsPages(state, Modifier.fillMaxSize())
        if (choosing) {
            BackHandler { choosing = false }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).pointerInput(Unit) { detectTapGestures { choosing = false } })
        }
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (choosing) {
                val shape = RoundedCornerShape(20.dp)
                Row(
                    Modifier.clip(shape).background(Palette.surface).border(1.dp, Palette.divider, shape).padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PfmsChoice(Mdi.homeAssistant, "Home", selected = state.showing == null) { choose(null) }
                    state.pfms.pages.forEachIndexed { i, page ->
                        PfmsChoice(Mdi.named(page.icon), page.name, selected = state.showing == i) { choose(i) }
                    }
                }
            }
            val here = state.showing?.let { state.pfms.pages[it] }
            PfmsButton(
                icon = here?.let { Mdi.named(it.icon) } ?: Mdi.flagCheckered,
                label = here?.name ?: "pFMS",
                open = choosing,
            ) { choosing = !choosing }
        }
    }
}

@Composable
private fun PfmsButton(icon: ImageVector, label: String, open: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.clip(shape).background(Palette.surfaceHigh).border(1.dp, Palette.divider, shape)
            .clickable(onClickLabel = if (open) "Close screen switcher" else "Open screen switcher", onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Palette.text, modifier = Modifier.size(24.dp))
        Text(if (open) "Close" else label, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.text)
        // Decoration only: TalkBack would read the triangle out.
        Text(if (open) "▾" else "▴", fontSize = 18.sp, color = Palette.textDim, modifier = Modifier.clearAndSetSemantics { })
    }
}

@Composable
private fun PfmsChoice(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.size(width = 112.dp, height = 96.dp).clip(shape)
            .background(if (selected) Palette.primary.copy(alpha = 0.25f) else Palette.surfaceHigh)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = Palette.text, modifier = Modifier.size(32.dp))
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.text)
    }
}

/**
 * The opened pFMS pages, filling [modifier]; only the one [PfmsState.showing]
 * is visible. [failedHint] is what to do about a page that didn't load.
 */
@Composable
fun PfmsPages(
    state: PfmsState,
    modifier: Modifier = Modifier,
    failedHint: String = "Check the Wi-Fi and the pFMS server, then try again.",
) {
    val showing = state.showing
    BackHandler(enabled = showing != null && state.canGoBack[showing] == true) {
        showing?.let { state.views[it]?.goBack() }
    }
    Box(modifier) {
        for (index in state.opened) {
            key(index, state.generation[index] ?: 0) {
                PfmsPage(state, index, visible = index == showing)
            }
        }
        if (showing != null) {
            state.errors[showing]?.let { message ->
                Column(
                    Modifier.fillMaxSize().background(Palette.background).padding(32.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("${state.pfms.pages[showing].name} didn't load", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Palette.text)
                    Text(failedHint, color = Palette.text)
                    Text(message, color = Palette.textDim)
                    Button(onClick = { state.retry(showing) }) { Text("Try again") }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled") // pFMS is a JavaScript app, and only its own origin loads.
@Composable
private fun PfmsPage(state: PfmsState, index: Int, visible: Boolean) {
    if (LocalInspectionMode.current) {
        if (visible) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("${state.pfms.urlOf(state.pfms.pages[index])}", color = Palette.textDim) }
        return
    }
    // A hidden page keeps running, at no size, so it doesn't sit over the screen that's showing.
    AndroidView(
        modifier = if (visible) Modifier.fillMaxSize() else Modifier.size(0.dp),
        factory = { context ->
            WebView(context).apply {
                // AndroidView defaults to WRAP_CONTENT, which Chromium takes as
                // a page sized to its content: it then resolves vh/dvh against
                // a zero height and pFMS (100dvh root) renders 0 px tall.
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = PfmsClient(state, index)
                webChromeClient = PfmsConsole
                state.views[index] = this
                loadUrl(state.pfms.urlOf(state.pfms.pages[index]))
            }
        },
        update = { it.visibility = if (visible) View.VISIBLE else View.INVISIBLE },
        onRelease = {
            if (state.views[index] === it) state.views.remove(index)
            it.destroy()
        },
    )
    // Pause with the app, like a browser tab in the background.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, index) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> state.views[index]?.onResume()
                Lifecycle.Event.ON_STOP -> state.views[index]?.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

private class PfmsClient(private val state: PfmsState, private val index: Int) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url.toString()
        if (state.pfms.allows(url)) return false
        Log.i(TAG, "blocked a link off the pFMS: $url")
        return true
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) state.errors[index] = "${error.description} (${request.url})"
    }

    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
        if (request.isForMainFrame) state.errors[index] = "HTTP ${response.statusCode} ${response.reasonPhrase} (${request.url})"
    }

    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        handler.cancel()
        state.errors[index] = "Certificate problem (SSL error ${error.primaryError}) at ${error.url}"
    }

    override fun onPageFinished(view: WebView, url: String) {
        // What the page laid itself out in, for when a page shows blank.
        view.evaluateJavascript(VIEWPORT_PROBE) { Log.i(TAG, "loaded $url: $it") }
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
        state.canGoBack[index] = view.canGoBack()
    }

    override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
        Log.w(TAG, "pFMS page renderer gone (crashed: ${detail.didCrash()}); starting it again")
        state.rendererGone(index)
        return true
    }
}

/** The pages' console, in logcat under [TAG]. */
private object PfmsConsole : WebChromeClient() {
    override fun onConsoleMessage(message: ConsoleMessage): Boolean {
        val text = "console ${message.messageLevel()}: ${message.message()} (${message.sourceId()}:${message.lineNumber()})"
        when (message.messageLevel()) {
            ConsoleMessage.MessageLevel.ERROR -> Log.e(TAG, text)
            ConsoleMessage.MessageLevel.WARNING -> Log.w(TAG, text)
            else -> Log.i(TAG, text)
        }
        return true
    }
}

private const val VIEWPORT_PROBE =
    "(() => { const d = document.createElement('div'); d.style.height = '100dvh'; document.body.appendChild(d); " +
        "const dvh = d.getBoundingClientRect().height; d.remove(); " +
        "const root = document.getElementById('root'); " +
        "return 'viewport ' + innerWidth + 'x' + innerHeight + ', 100dvh ' + dvh + ', #root ' + (root ? root.getBoundingClientRect().height + ' tall, ' + root.innerText.length + ' chars' : 'missing'); })()"

private const val TAG = "FreshCoat/pFMS"
