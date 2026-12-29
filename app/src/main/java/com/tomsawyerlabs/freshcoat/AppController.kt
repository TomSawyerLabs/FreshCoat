package com.tomsawyerlabs.freshcoat

import android.content.Context
import android.util.Log
import com.tomsawyerlabs.freshcoat.config.ConfigException
import com.tomsawyerlabs.freshcoat.config.DeviceProfile
import com.tomsawyerlabs.freshcoat.config.SiteConfig
import com.tomsawyerlabs.freshcoat.ha.AccessTokens
import com.tomsawyerlabs.freshcoat.ha.ConnectionState
import com.tomsawyerlabs.freshcoat.ha.HaAuth
import com.tomsawyerlabs.freshcoat.ha.HaUser
import com.tomsawyerlabs.freshcoat.ha.HomeAssistant
import com.tomsawyerlabs.freshcoat.ha.SavedLogin
import com.tomsawyerlabs.freshcoat.ha.TokenStore
import com.tomsawyerlabs.freshcoat.ha.WebSocketHomeAssistant
import com.tomsawyerlabs.freshcoat.ha.defaultNetwork
import com.tomsawyerlabs.freshcoat.kiosk.AccessStore
import com.tomsawyerlabs.freshcoat.kiosk.PinHash
import com.tomsawyerlabs.freshcoat.kiosk.TabletAccess
import com.tomsawyerlabs.freshcoat.update.UpdateState
import com.tomsawyerlabs.freshcoat.update.Updater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

sealed interface AppState {
    data object Starting : AppState

    /** No login on this tablet, or HA refused it. */
    data class SignedOut(val message: String?) : AppState

    data class Loading(val ha: HomeAssistant) : AppState

    data class Ready(
        val ha: HomeAssistant,
        val config: SiteConfig,
        val profile: DeviceProfile,
        val user: HaUser,
        val updater: Updater,
    ) : AppState

    /** Signed in, but the site config is missing or wrong. */
    data class Broken(val ha: HomeAssistant, val message: String) : AppState
}

/**
 * The app's state, for the life of the process: the login, the HA
 * connection, the site config, the admin unlock and self-updates. Screens
 * only observe it and call into it, so an activity being recreated changes
 * nothing.
 */
class AppController(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val wsClient = http.newBuilder().readTimeout(0, TimeUnit.SECONDS).build()
    val auth = HaAuth(http)
    private val tokenStore = TokenStore(context)

    private val _state = MutableStateFlow<AppState>(AppState.Starting)
    val state: StateFlow<AppState> = _state.asStateFlow()

    /** When the screen was last touched. */
    private val _lastTouch = MutableStateFlow(System.currentTimeMillis())
    val lastTouch: StateFlow<Long> = _lastTouch.asStateFlow()

    /** Until when the kiosk is unlocked for an admin, or null if locked. */
    private val _adminUntil = MutableStateFlow<Long?>(null)
    val adminUntil: StateFlow<Long?> = _adminUntil.asStateFlow()

    private val accessStore = AccessStore(context)
    private var savedAccess: TabletAccess? = null

    /**
     * How this tablet is locked down and the PIN that unlocks it: from the
     * config while there is one, and otherwise as it last was, so the lock
     * holds and the PIN works on a tablet that starts with no network.
     */
    val access: TabletAccess?
        get() = (_state.value as? AppState.Ready)?.let { TabletAccess(it.profile, it.config.admin) } ?: savedAccess

    private var session: WebSocketHomeAssistant? = null
    private var sessionJobs = mutableListOf<Job>()
    private var updateJobs = listOf<Job>()

    /** Whether the tablet has any network at all. */
    val networkUp: StateFlow<Boolean> = defaultNetwork(context)
        .onEach { up -> if (up) checkConnection() }
        .stateIn(scope, SharingStarted.Eagerly, true)

    fun start() {
        val saved = tokenStore.load()
        if (saved == null) {
            _state.value = AppState.SignedOut(null)
        } else {
            savedAccess = accessStore.load()
            startSession(saved.baseUrl.toHttpUrl(), saved.refreshToken, null)
        }
    }

    fun touched() {
        val now = System.currentTimeMillis()
        _lastTouch.value = now
        _adminUntil.value?.let { until ->
            val admin = access?.admin ?: return
            if (until > now) _adminUntil.value = now + admin.unlockMinutes * 60_000L
        }
    }

    /** Finds out now whether HA is there; for when the tablet wakes or gets a network. */
    fun checkConnection() {
        session?.checkNow()
    }

    /** Finishes a login: [tokens] came from [HaAuth.exchangeCode]. */
    fun signedIn(base: HttpUrl, tokens: HaAuth.Tokens) {
        val refresh = tokens.refreshToken ?: error("Home Assistant returned no refresh token")
        tokenStore.save(SavedLogin(base.toString(), refresh))
        startSession(base, refresh, tokens)
    }

    fun signOut() {
        stopSession()
        forgetLogin()
        adminExpiry?.cancel()
        _adminUntil.value = null
        _state.value = AppState.SignedOut(null)
    }

    private fun forgetLogin() {
        tokenStore.clear()
        accessStore.clear()
        savedAccess = null
    }

    /** Fetches the site config again (after editing it in HA). */
    fun reloadConfig() {
        val ha = session ?: return
        _state.value = AppState.Loading(ha)
        scope.launch { loadConfig(ha) }
    }

    /** Checks [pin] against [access]'s hash. Slow (PBKDF2), so it runs off the UI thread. */
    suspend fun checkPin(pin: String): Boolean {
        val admin = access?.admin ?: return false
        return withContext(Dispatchers.Default) { PinHash.parse(admin.pinHash).matches(pin) }
    }

    /** Checks [pin]; true unlocks the tablet for an admin. */
    suspend fun tryUnlock(pin: String): Boolean {
        val admin = access?.admin ?: return false
        val ok = checkPin(pin)
        if (ok) {
            _adminUntil.value = System.currentTimeMillis() + admin.unlockMinutes * 60_000L
            adminExpiry?.cancel()
            adminExpiry = scope.launch {
                // touched() moves the deadline while the admin uses FreshCoat.
                while (true) {
                    val until = _adminUntil.value ?: return@launch
                    val left = until - System.currentTimeMillis()
                    if (left <= 0) break
                    delay(left)
                }
                relock()
            }
        }
        return ok
    }

    /** Locks the kiosk again, and brings FreshCoat back in front if an admin left it in Settings. */
    fun relock() {
        adminExpiry?.cancel()
        if (_adminUntil.value == null) return
        _adminUntil.value = null
        context.startActivity(
            android.content.Intent(context, MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
        )
    }

    private var adminExpiry: Job? = null

    private fun startSession(base: HttpUrl, refreshToken: String, initial: HaAuth.Tokens?) {
        stopSession()
        val ha = WebSocketHomeAssistant(base, AccessTokens(auth, base, refreshToken, initial), wsClient, scope)
        session = ha
        _state.value = AppState.Loading(ha)
        ha.start()
        // Every (re)connection fetches the config again, and so does saving
        // the config dashboard in HA, so edits land without a restart.
        sessionJobs += scope.launch {
            ha.connection
                .map { it == ConnectionState.Connected }
                .distinctUntilChanged()
                .filter { it }
                .collect { loadConfig(ha) }
        }
        sessionJobs += scope.launch {
            ha.dashboardUpdates.filter { it == SiteConfig.DASHBOARD }.collect { loadConfig(ha) }
        }
        sessionJobs += scope.launch {
            ha.connection.collect {
                if (it is ConnectionState.AuthFailed) {
                    stopSession()
                    forgetLogin()
                    _state.value = AppState.SignedOut("Home Assistant refused this tablet's login: sign in again.")
                }
            }
        }
    }

    private fun stopSession() {
        sessionJobs.forEach { it.cancel() }
        sessionJobs.clear()
        updateJobs.forEach { it.cancel() }
        updateJobs = emptyList()
        session?.stop()
        session = null
    }

    private suspend fun loadConfig(ha: WebSocketHomeAssistant) {
        try {
            val config = SiteConfig.fromDashboard(ha.lovelaceConfig(SiteConfig.DASHBOARD))
            val user = ha.currentUser()
            val profile = config.devices[user.name]
                ?: throw ConfigException("No entry in devices for the HA user '${user.name}'")
            ha.watch(config.entityIds())
            val previous = _state.value as? AppState.Ready
            val updater = previous?.updater?.takeIf { previous.config.update == config.update }
                ?: Updater(context, http, config.update.pinUrl).also { startUpdates(it, config) }
            savedAccess = TabletAccess(profile, config.admin).also(accessStore::save)
            _state.value = AppState.Ready(ha, config, profile, user, updater)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "config", e)
            if (session === ha) _state.value = AppState.Broken(ha, e.message ?: e.javaClass.simpleName)
        }
    }

    /** Checks every `check_minutes`; installs once nobody has touched the screen for [INSTALL_IDLE_MS]. */
    private fun startUpdates(updater: Updater, config: SiteConfig) {
        updateJobs.forEach { it.cancel() }
        val check = scope.launch {
            while (true) {
                updater.check()
                delay(config.update.checkMinutes * 60_000L)
            }
        }
        val install = scope.launch {
            updater.state.collect { s ->
                if (s !is UpdateState.Ready) return@collect
                while (System.currentTimeMillis() - _lastTouch.value < INSTALL_IDLE_MS || _adminUntil.value != null) {
                    delay(10_000)
                }
                updater.install()
            }
        }
        updateJobs = listOf(check, install)
    }

    private companion object {
        const val TAG = "FreshCoat"
        const val INSTALL_IDLE_MS = 2 * 60_000L
    }
}
