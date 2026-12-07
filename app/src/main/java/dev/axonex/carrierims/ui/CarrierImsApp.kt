package dev.axonex.carrierims.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.axonex.carrierims.settings.SettingsStore
import dev.axonex.carrierims.ui.screen.MainScreen
import dev.axonex.carrierims.ui.screen.ThresholdsScreen

@Composable
fun CarrierImsApp() {
    val context = LocalContext.current
    val store = remember(context) { SettingsStore.get(context) }
    val settings by store.state.collectAsStateWithLifecycle()
    var showThresholds by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = showThresholds) { showThresholds = false }

    if (showThresholds) {
        ThresholdsScreen(
            settings = settings,
            store = store,
            onBack = { showThresholds = false },
        )
    } else {
        MainScreen(
            settings = settings,
            store = store,
            onOpenThresholds = { showThresholds = true },
        )
    }
}
