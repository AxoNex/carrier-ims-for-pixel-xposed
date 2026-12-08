package io.github.axonex.carrierims.ui.screen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.content.ContextCompat
import io.github.axonex.carrierims.BuildConfig
import io.github.axonex.carrierims.R
import io.github.axonex.carrierims.diag.DiagChannel
import io.github.axonex.carrierims.diag.DiagEvent
import io.github.axonex.carrierims.diag.DiagStore
import io.github.axonex.carrierims.diag.ImsStatus
import io.github.axonex.carrierims.diag.ImsStatusStore
import io.github.axonex.carrierims.settings.CarrierSettings
import io.github.axonex.carrierims.settings.Feature
import io.github.axonex.carrierims.settings.FrameworkState
import io.github.axonex.carrierims.settings.NrThresholds
import io.github.axonex.carrierims.settings.SettingsStore
import io.github.axonex.carrierims.xposed.CarrierImsModule
import io.github.axonex.carrierims.xposed.ImsStatusProbe
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MainScreen(
    settings: CarrierSettings,
    store: SettingsStore,
    innerPadding: PaddingValues,
    scrollConnection: NestedScrollConnection,
    onOpenThresholds: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollConnection),
        contentPadding = innerPadding,
    ) {
            item(key = "module") { ModuleCard(store) }

            item(key = "calling_header") { SmallTitle(stringResource(R.string.section_calling)) }
            item(key = "calling_card") {
                Card(cardModifier()) {
                    FeatureRow(Feature.VOLTE, settings, store)
                    HorizontalDivider()
                    FeatureRow(Feature.VILTE, settings, store)
                    HorizontalDivider()
                    FeatureRow(Feature.VOWIFI, settings, store)
                    HorizontalDivider()
                    FeatureRow(Feature.VONR, settings, store)
                    HorizontalDivider()
                    FeatureRow(Feature.CROSS_SIM, settings, store)
                    HorizontalDivider()
                    FeatureRow(Feature.UT, settings, store)
                }
            }

            item(key = "network_header") { SmallTitle(stringResource(R.string.section_network)) }
            item(key = "network_card") {
                val nrEnabled = settings.isEnabled(Feature.NR5G)
                Card(cardModifier()) {
                    FeatureRow(Feature.NR5G, settings, store)
                    HorizontalDivider()
                    FeatureRow(Feature.NR5G_PLUS, settings, store, enabled = nrEnabled)
                    HorizontalDivider()
                    FeatureRow(Feature.NR5G_SIGNAL, settings, store)
                    HorizontalDivider()
                    ArrowPreference(
                        title = stringResource(R.string.threshold_editor_title),
                        summary = stringResource(
                            if (settings.thresholds == NrThresholds.Default) {
                                R.string.thresholds_default
                            } else {
                                R.string.thresholds_custom
                            },
                            settings.thresholds.format(),
                        ),
                        enabled = nrEnabled && settings.isEnabled(Feature.NR5G_SIGNAL),
                        onClick = onOpenThresholds,
                    )
                }
            }

            item(key = "misc_header") { SmallTitle(stringResource(R.string.section_misc)) }
            item(key = "misc_card") {
                Card(cardModifier()) {
                    FeatureRow(Feature.IMS_MONITOR, settings, store)
                    HorizontalDivider()
                    FeatureRow(Feature.LTE_AS_4G, settings, store)
                    HorizontalDivider()
                    FeatureRow(Feature.CAPTIVE_PORTAL, settings, store)
                }
            }

            item(key = "footer") {
                Text(
                    text = stringResource(R.string.apply_hint),
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onBackgroundVariant,
                )
                Spacer(Modifier.height(12.dp))
            }
        }
}

private fun cardModifier(): Modifier = Modifier
    .fillMaxWidth()
    .padding(horizontal = 12.dp)
    .padding(bottom = 12.dp)

@Composable
private fun FeatureRow(
    feature: Feature,
    settings: CarrierSettings,
    store: SettingsStore,
    enabled: Boolean = true,
) {
    SwitchPreference(
        title = stringResource(feature.titleRes),
        summary = stringResource(feature.summaryRes),
        checked = settings.isEnabled(feature),
        onCheckedChange = { store.setEnabled(feature, it) },
        enabled = enabled,
    )
}

@Composable
private fun ModuleCard(store: SettingsStore) {
    val framework by store.framework.collectAsStateWithLifecycle()
    val imsStatus by ImsStatusStore.get(LocalContext.current).status.collectAsStateWithLifecycle()

    // The framework service can be bound after the activity is created (and the set of
    // injected processes changes when com.android.phone restarts), so poll the framework
    // state while the screen is visible instead of trusting the bind-time value.
    LaunchedEffect(Unit) {
        // One sample request per visit: the injected side polls on its own afterwards, but a
        // status line that is up to a minute old would look wrong on a fresh open.
        store.requestImsStatusRefresh()
        while (true) {
            store.refreshFramework()
            delay(5_000)
        }
    }

    // IMS samples and diagnostics arrive as broadcasts from the injected phone process: it
    // cannot write our provider or the framework preferences, but a plain broadcast reaches
    // us while this screen exists.
    val context = LocalContext.current
    DisposableEffect(context) {
        val expectedToken = store.statusToken
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                if (intent.action != DiagChannel.ACTION) return
                // Any app can send this broadcast; only the injected process knows the token.
                if (intent.getStringExtra(DiagChannel.EXTRA_TOKEN) != expectedToken) return
                when (intent.getStringExtra(DiagChannel.EXTRA_TYPE)) {
                    DiagChannel.TYPE_STATUS -> ImsStatusStore.get(receiverContext).publish(
                        intent.getStringExtra(DiagChannel.EXTRA_STATE) ?: "",
                        intent.getLongExtra(DiagChannel.EXTRA_TIME, 0L),
                    )
                    DiagChannel.TYPE_EVENT -> DiagStore.get(receiverContext).append(
                        DiagEvent(
                            time = intent.getLongExtra(DiagChannel.EXTRA_TIME, System.currentTimeMillis()),
                            pid = intent.getIntExtra(DiagChannel.EXTRA_PID, 0),
                            event = intent.getStringExtra(DiagChannel.EXTRA_EVENT) ?: "",
                            detail = intent.getStringExtra(DiagChannel.EXTRA_DETAIL) ?: "",
                            process = intent.getStringExtra(DiagChannel.EXTRA_PROCESS) ?: "",
                        ),
                    )
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(DiagChannel.ACTION),
            ContextCompat.RECEIVER_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    Card(modifier = cardModifier(), insideMargin = PaddingValues(16.dp)) {
        Text(
            text = stringResource(
                if (framework.connected) R.string.module_status_active else R.string.module_status_inactive,
            ),
            style = MiuixTheme.textStyles.headline1,
        )
        if (framework.connected) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(
                    R.string.module_status_detail,
                    framework.frameworkName,
                    framework.frameworkVersion,
                    framework.apiVersion,
                ),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
            )
            Text(
                text = stringResource(
                    if (framework.remotePreferences) R.string.module_remote_ok else R.string.module_remote_missing,
                ),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
            )
            ScopeLine(framework)
            Text(
                text = if (framework.runningTargets.isEmpty()) {
                    stringResource(R.string.module_targets_none)
                } else {
                    stringResource(R.string.module_targets_active, framework.runningTargets.size)
                },
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
            )
            framework.error?.let { error ->
                Text(
                    text = stringResource(R.string.module_error, error),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
                )
            }
        } else {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.module_status_hint),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = imsSummary(imsStatus),
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.module_version, BuildConfig.VERSION_NAME),
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
        )
    }
}

/** "IMS registration: SIM1 registered · updated 08:12" or the waiting hint. */
@Composable
private fun imsSummary(status: ImsStatus?): String {
    if (status == null) {
        return stringResource(R.string.module_ims_unknown)
    }
    if (status.slots.isEmpty()) {
        return stringResource(R.string.module_ims_no_sim)
    }
    val slots = status.slots.sortedBy { it.slot }.map { slot ->
        stringResource(
            when (slot.state) {
                ImsStatusProbe.REGISTERED -> R.string.ims_slot_registered
                ImsStatusProbe.DEREGISTERED -> R.string.ims_slot_deregistered
                else -> R.string.ims_slot_unknown
            },
            slot.slot + 1,
        )
    }
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(status.time))
    return stringResource(
        R.string.module_ims_state,
        slots.joinToString(" · "),
        stringResource(R.string.ims_updated, time),
    )
}

@Composable
private fun ScopeLine(framework: FrameworkState) {
    val phone = CarrierImsModule.PHONE_PACKAGE
    val inScope = framework.scope.contains(phone)
    Text(
        text = stringResource(
            if (inScope) R.string.module_scope_ok else R.string.module_scope_missing,
            phone,
        ),
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
    )
}


