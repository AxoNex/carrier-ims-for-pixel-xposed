package dev.axonex.carrierims.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.axonex.carrierims.R
import dev.axonex.carrierims.settings.SettingsStore
import dev.axonex.carrierims.ui.screen.AboutScreen
import dev.axonex.carrierims.ui.screen.MainScreen
import dev.axonex.carrierims.ui.screen.ThresholdsScreen
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.symbol.toImageVector

/** The two top level destinations of the bottom navigation bar. */
enum class AppTab { Features, About }

@Composable
fun CarrierImsApp() {
    val context = LocalContext.current
    val store = remember(context) { SettingsStore.get(context) }
    val settings by store.state.collectAsStateWithLifecycle()

    var showThresholds by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(AppTab.Features.ordinal) }

    BackHandler(enabled = showThresholds) { showThresholds = false }

    if (showThresholds) {
        ThresholdsScreen(
            settings = settings,
            store = store,
            onBack = { showThresholds = false },
        )
        return
    }

    val scrollBehavior = MiuixScrollBehavior()
    val currentTab = AppTab.entries[tab]

    val featuresIcon = remember { MiuixIcons.Symbol.Tune.toImageVector() }
    val aboutIcon = remember { MiuixIcons.Symbol.Info.toImageVector() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = stringResource(
                    when (currentTab) {
                        AppTab.Features -> R.string.tab_features
                        AppTab.About -> R.string.tab_about
                    },
                ),
                scrollBehavior = scrollBehavior,
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentTab == AppTab.Features,
                    onClick = { tab = AppTab.Features.ordinal },
                    icon = featuresIcon,
                    label = stringResource(R.string.tab_features),
                )
                NavigationBarItem(
                    selected = currentTab == AppTab.About,
                    onClick = { tab = AppTab.About.ordinal },
                    icon = aboutIcon,
                    label = stringResource(R.string.tab_about),
                )
            }
        },
    ) { innerPadding ->
        when (currentTab) {
            AppTab.Features -> MainScreen(
                settings = settings,
                store = store,
                innerPadding = innerPadding,
                scrollConnection = scrollBehavior.nestedScrollConnection,
                onOpenThresholds = { showThresholds = true },
            )

            AppTab.About -> AboutScreen(
                innerPadding = innerPadding,
                scrollConnection = scrollBehavior.nestedScrollConnection,
            )
        }
    }
}
