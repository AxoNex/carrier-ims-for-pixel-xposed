package io.github.axonex.carrierims.settings

import android.content.Context
import android.os.SystemClock
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the app knows about the Xposed framework right now. */
data class FrameworkState(
    val connected: Boolean = false,
    val frameworkName: String = "",
    val frameworkVersion: String = "",
    val apiVersion: Int = 0,
    val scope: List<String> = emptyList(),
    val runningTargets: List<String> = emptyList(),
    val remotePreferences: Boolean = false,
    val error: String? = null,
)

/**
 * Single source of truth of the settings UI.
 *
 * Two layers are kept in sync:
 *  - a local `SharedPreferences` mirror, so the UI still renders the last configuration
 *    before the framework service is bound (and survives a framework restart);
 *  - the framework remote preferences group ([Remote.GROUP]), which is what the injected
 *    `com.android.phone` process actually reads. The framework daemon stores it in its own
 *    database, so it outlives app updates and reboots.
 *
 * Writes always go to both. On [attach] the newer of the two wins.
 */
class SettingsStore private constructor(context: Context) {

    private val local = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val auth = context.getSharedPreferences(AUTH_PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Secret the injected process echoes in diagnostics broadcasts. Generated once, then kept
     * in private storage; the copy in the remote preferences group is what the phone process
     * reads (also after a reboot, which is why it lives there and not only in memory).
     */
    val statusToken: String by lazy {
        auth.getString(AUTH_KEY_TOKEN, null) ?: java.util.UUID.randomUUID().toString().also {
            auth.edit().putString(AUTH_KEY_TOKEN, it).apply()
        }
    }

    private val _state = MutableStateFlow(loadLocal())
    val state: StateFlow<CarrierSettings> = _state.asStateFlow()

    private val _framework = MutableStateFlow(FrameworkState())
    val framework: StateFlow<FrameworkState> = _framework.asStateFlow()

    @Volatile
    private var service: XposedService? = null

    @Volatile
    private var lastStatusPingAt = 0L

    /** Called from `Application.onServiceBind`. */
    fun attach(service: XposedService) {
        this.service = service
        refreshFramework()
        adoptRemote(service)
        publishToken(service)
    }

    /** Called from `Application.onServiceDied`. */
    fun detach() {
        service = null
        _framework.value = FrameworkState()
    }

    fun refreshFramework() {
        val service = service
        if (service == null) {
            _framework.value = FrameworkState()
            return
        }
        _framework.value = try {
            val capabilities = service.frameworkProperties
            FrameworkState(
                connected = true,
                frameworkName = service.frameworkName,
                frameworkVersion = service.frameworkVersion,
                apiVersion = service.apiVersion,
                scope = service.scope.orEmpty(),
                runningTargets = service.runningTargets
                    .mapNotNull { it.processName }
                    .distinct(),
                remotePreferences = (capabilities and XposedService.PROP_CAP_REMOTE) != 0L,
            )
        } catch (t: Throwable) {
            FrameworkState(connected = true, error = t.message ?: t.javaClass.simpleName)
        }
    }

    fun setEnabled(feature: Feature, enabled: Boolean) {
        commit(_state.value.withEnabled(feature, enabled))
    }

    fun setThresholds(value: NrThresholds) {
        commit(_state.value.withThresholds(value.clamped()))
    }

    fun resetThresholds() {
        commit(_state.value.withThresholds(NrThresholds.Default))
    }

    /**
     * Asks the injected process for a fresh IMS status sample.
     *
     * The write lands in the same remote preferences group the module already listens to;
     * the module reacts to the key, never to the value. Throttled because the screen polls
     * the framework status every few seconds, while one sample is enough per open.
     */
    fun requestImsStatusRefresh() {
        val service = service ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - lastStatusPingAt < PING_INTERVAL_MS) return
        lastStatusPingAt = now
        try {
            service.getRemotePreferences(Remote.GROUP).edit()
                .putString(Remote.KEY_TOKEN, statusToken)
                .putLong(Remote.KEY_STATUS_PING, System.currentTimeMillis())
                .apply()
        } catch (t: Throwable) {
            _framework.value = _framework.value.copy(error = t.message ?: t.javaClass.simpleName)
        }
    }

    private fun publishToken(service: XposedService) {
        try {
            service.getRemotePreferences(Remote.GROUP).edit()
                .putString(Remote.KEY_TOKEN, statusToken)
                .apply()
        } catch (t: Throwable) {
            _framework.value = _framework.value.copy(error = t.message ?: t.javaClass.simpleName)
        }
    }

    private fun commit(next: CarrierSettings) {
        synchronized(LOCK) {
            val stamped = next.stamped()
            Remote.write(local.edit(), stamped).apply()
            _state.value = stamped
            pushRemote(stamped)
        }
    }

    private fun pushRemote(settings: CarrierSettings) {
        val service = service ?: return
        try {
            Remote.write(service.getRemotePreferences(Remote.GROUP).edit(), settings).apply()
        } catch (t: Throwable) {
            _framework.value = _framework.value.copy(error = t.message ?: t.javaClass.simpleName)
        }
    }

    private fun adoptRemote(service: XposedService) {
        try {
            val remote = Remote.read(service.getRemotePreferences(Remote.GROUP))
            val current = _state.value
            when {
                // Framework side already has a configuration: it is the one the hooks have
                // been serving, so it wins unless this app has a newer local edit.
                remote.version > 0L && remote.version >= current.version -> {
                    Remote.write(local.edit(), remote).apply()
                    _state.value = remote
                }
                // First run after installing, or the UI edited while the framework was
                // unreachable: publish the local configuration.
                else -> pushRemote(current)
            }
        } catch (t: Throwable) {
            _framework.value = _framework.value.copy(error = t.message ?: t.javaClass.simpleName)
        }
    }

    private fun loadLocal(): CarrierSettings = Remote.read(local)

    companion object {
        private const val PREFS_NAME = "carrier_settings"

        private const val AUTH_PREFS_NAME = "diagnostics_auth"

        private const val AUTH_KEY_TOKEN = "token"

        private const val PING_INTERVAL_MS = 10_000L

        private val LOCK = Any()

        @Volatile
        private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore = instance ?: synchronized(LOCK) {
            instance ?: SettingsStore(context.applicationContext).also { instance = it }
        }

        fun require(): SettingsStore = instance
            ?: error("SettingsStore has not been created yet")
    }
}
