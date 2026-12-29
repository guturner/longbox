package com.guturner.longbox.web

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.debugging.entities.ClientEnvironment
import com.guturner.longbox.presentation.debugging.constants.FileSaveResult
import com.guturner.longbox.ui.AppGraph
import com.guturner.longbox.ui.FileSaver
import com.guturner.longbox.ui.LongboxApp
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.ScannerContent
import io.ktor.client.engine.js.Js
import kotlinx.browser.document
import kotlinx.browser.localStorage
import kotlinx.browser.window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlin.io.encoding.Base64

@JsFun("(s) => encodeURIComponent(s)")
private external fun encodeUriComponent(s: String): String

@JsFun("() => { const d = new Date(); return d.getFullYear() * 10000 + (d.getMonth() + 1) * 100 + d.getDate(); }")
private external fun todayYmd(): Int

@JsFun("() => Date.now()")
private external fun nowMillis(): Double

/** Has the browser download [base64] as a file: bytes cross from Wasm to JavaScript as text. */
@JsFun(
    """(name, base64) => {
      const bytes = Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
      const url = URL.createObjectURL(new Blob([bytes], { type: 'application/zip' }));
      const link = document.createElement('a');
      link.href = url;
      link.download = name;
      link.click();
      setTimeout(() => URL.revokeObjectURL(url), 60000);
    }""",
)
private external fun downloadFile(
    name: String,
    base64: String,
)

/**
 * Ctrl + wheel (and a trackpad pinch, which browsers send the same way) zooms the shelves, not the
 * page (FEAT-34). Ctrl + plus/minus still zoom the page.
 */
@JsFun("() => document.addEventListener('wheel', (e) => { if (e.ctrlKey) e.preventDefault(); }, { passive: false })")
private external fun keepCtrlWheelForTheApp()

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    keepCtrlWheelForTheApp()
    val graph = AppGraph(
        engine = Js.create(),
        // Served by the Longbox server itself: same origin, so HttpOnly SameSite=Strict cookies just work.
        baseUrl = window.location.origin,
        transport = SessionTransport.CookieSession,
        localStore = LocalStorageKeyValueStore,
        appScope = CoroutineScope(SupervisorJob()),
        clock = Clock { todayYmd().let { CalendarDate(it / 10000, it / 100 % 100, it % 100) } },
        nowMillis = { nowMillis().toLong() },
    )
    val platform = object : PlatformServices {
        override suspend fun openSignIn(pageFor: suspend (returnTo: String) -> String?): String? {
            pageFor("web")?.let { window.location.assign(it) }
            return null // the page is left, and opened again with the answer in its address
        }
        override val scanner: ScannerContent? = null
        override val environment = ClientEnvironment(platform = "Web", appVersion = APP_VERSION, system = window.navigator.userAgent)

        // The browser saves it, asking where or not as the user has set it, and doesn't say how that went.
        override val fileSaver = FileSaver { fileName, bytes ->
            downloadFile(fileName, Base64.encode(bytes))
            FileSaveResult.SAVED
        }

        // The catalog's image CDN may not allow cross-origin fetches from Wasm; go via the server. The
        // address must be absolute: Coil treats one without http(s) as a file path and never fetches it.
        override fun imageUrl(original: String) = "${window.location.origin}/api/v1/image?src=${encodeUriComponent(original)}"
    }
    var signInReturnedTo by mutableStateOf(window.location.search.takeIf { "state=" in it })
    // It only works once, so it shouldn't stay in the address bar to be reloaded or bookmarked.
    if (signInReturnedTo != null) window.history.replaceState(null, "", window.location.pathname)
    ComposeViewport(document.body!!) {
        LongboxApp(graph, platform, signInReturnedTo = signInReturnedTo, onSignInReturnConsumed = { signInReturnedTo = null })
    }
}

/** No tokens are stored here (cookies are HttpOnly); only the library cache and outbox. */
private object LocalStorageKeyValueStore : KeyValueStore {
    override suspend fun read(key: String): String? = localStorage.getItem("longbox.$key")
    override suspend fun write(
        key: String,
        value: String,
    ) = localStorage.setItem("longbox.$key", value)
    override suspend fun delete(key: String) = localStorage.removeItem("longbox.$key")
}
