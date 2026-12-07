package dev.axonex.carrierims.ui.screen

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.axonex.carrierims.BuildConfig
import dev.axonex.carrierims.diag.DiagEvent
import dev.axonex.carrierims.diag.DiagStore
import dev.axonex.carrierims.R
import dev.axonex.carrierims.settings.CarrierSettings
import dev.axonex.carrierims.settings.Feature
import dev.axonex.carrierims.settings.FrameworkState
import dev.axonex.carrierims.settings.NrThresholds
import dev.axonex.carrierims.settings.SettingsStore
import dev.axonex.carrierims.xposed.CarrierImsModule
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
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
                    FeatureRow(Feature.LTE_AS_4G, settings, store)
                    HorizontalDivider()
                    FeatureRow(Feature.CAPTIVE_PORTAL, settings, store)
                }
            }

            item(key = "diag_header") { SmallTitle(stringResource(R.string.section_diagnostics)) }
            item(key = "diag_card") { DiagnosticsCard() }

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

    // The framework service can be bound after the activity is created (and the set of
    // injected processes changes when com.android.phone restarts), so poll the status while
    // the screen is visible instead of trusting the value captured at bind time.
    LaunchedEffect(Unit) {
        while (true) {
            store.refreshFramework()
            delay(5_000)
        }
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
            text = stringResource(R.string.module_version, BuildConfig.VERSION_NAME),
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
        )
    }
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

/**
 * What the injected processes actually did. The manager log only shows module lifecycle
 * events, so the decisive signal - "an overridden carrier config was handed back" - is
 * recorded here through the app's own diagnostics provider.
 */
@Composable
private fun DiagnosticsCard() {
    val context = LocalContext.current
    val diag = remember { DiagStore.get(context) }
    val events by diag.events.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        while (true) {
            diag.refresh()
            delay(2_000)
        }
    }

    Card(modifier = cardModifier(), insideMargin = PaddingValues(16.dp)) {
        if (events.isEmpty()) {
            Text(
                text = stringResource(R.string.diag_empty),
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
            )
        } else {
            events.take(MAX_DIAG_ROWS).forEach { event ->
                Text(
                    text = formatEvent(event),
                    modifier = Modifier.padding(vertical = 2.dp),
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceContainer,
                )
            }
        }
        TextButton(
            text = stringResource(R.string.diag_clear),
            onClick = { diag.clear() },
        )
    }
}

private const val MAX_DIAG_ROWS = 8

private val diagTimeFormat = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())

private fun formatEvent(event: DiagEvent): String = buildString {
    append(diagTimeFormat.format(java.util.Date(event.time)))
    append("  ")
    append(if (event.process.isEmpty()) "?" else event.process)
    append("  ")
    append(event.event)
    if (event.detail.isNotEmpty()) {
        append("  ")
        append(event.detail)
    }
}
