package com.guturner.longbox.android

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.ui.AppGraph
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate

class LongboxApplication : Application() {

    /** Application-scoped so the outbox keeps syncing while you move between screens. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var graph: AppGraph
        private set

    /** The status bar icon while scans are waiting (FEAT-39). */
    internal lateinit var pendingScansNotifier: PendingScansNotifier
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(
            engine = OkHttp.create {},
            baseUrl = BuildConfig.LONGBOX_SERVER_URL,
            transport = SessionTransport.Bearer(KeystoreTokenStore(this)),
            localStore = FileKeyValueStore(filesDir.resolve("longbox")),
            appScope = appScope,
            clock = Clock { LocalDate.now().let { CalendarDate(it.year, it.monthValue, it.dayOfMonth) } },
            nowMillis = System::currentTimeMillis,
        )
        registerNetworkCallback()
        pendingScansNotifier = PendingScansNotifier(graph.observePendingScans(), AndroidPendingScanNotifications(this)).also { it.start(appScope) }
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
                    appScope.launch { graph.syncRepository.syncNow() }
                }
            },
        )
    }
}
