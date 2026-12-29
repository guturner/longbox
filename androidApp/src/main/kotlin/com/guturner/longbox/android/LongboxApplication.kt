package com.guturner.longbox.android

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.ui.AppGraph
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import java.time.LocalDate

class LongboxApplication : Application() {

    /** Application-scoped so the outbox keeps syncing while you move between screens. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The app for whichever server this phone uses (FIX-103). */
    lateinit var device: AppGraph.OnDevice
        private set

    /** The status bar icon while scans are waiting (FEAT-39). */
    internal lateinit var pendingScansNotifier: PendingScansNotifier
        private set

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onCreate() {
        super.onCreate()
        val tokens = KeystoreTokenStore(this)
        device = AppGraph.OnDevice(
            engine = OkHttp.create {},
            tokens = tokens,
            localStore = FileKeyValueStore(filesDir.resolve("longbox")),
            appScope = appScope,
            clock = Clock { LocalDate.now().let { CalendarDate(it.year, it.monthValue, it.dayOfMonth) } },
            nowMillis = System::currentTimeMillis,
            presetServer = { BuildConfig.LONGBOX_SERVER_URL.ifEmpty { serverBeforeTheyWereChosen(isSignedIn = tokens.load() != null) } },
        )
        registerNetworkCallback()
        val pendingScans = device.state.flatMapLatest { (it as? AppGraph.OnDevice.State.Connected)?.graph?.observePendingScans() ?: emptyFlow() }
        pendingScansNotifier = PendingScansNotifier(pendingScans, AndroidPendingScanNotifications(this)).also { it.start(appScope) }
    }

    private fun registerNetworkCallback() {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        cm.registerNetworkCallback(
            request,
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    appScope.launch { device.graph?.syncRepository?.syncNow() }
                }
            },
        )
    }
}
