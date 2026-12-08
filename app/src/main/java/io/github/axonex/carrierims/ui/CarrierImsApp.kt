package io.github.axonex.carrierims.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.axonex.carrierims.R
import io.github.axonex.carrierims.settings.CarrierSettings
import io.github.axonex.carrierims.settings.SettingsStore
import io.github.axonex.carrierims.ui.screen.AboutScreen
import io.github.axonex.carrierims.ui.screen.MainScreen
import io.github.axonex.carrierims.ui.screen.ThresholdsScreen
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

/** Screen enter/leave motion: pages slide a little and cross-fade, like the platform's own pushes. */
private const val PAGE_MS = 320
private const val PAGE_FADE_MS = 240
private const val TAB_MS = 260

@Composable
fun CarrierImsApp() {
    val context = LocalContext.current
    val store = remember(context) { SettingsStore.get(context) }
    val settings by store.state.collectAsStateWithLifecycle()

    var showThresholds by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(AppTab.Features.ordinal) }

    BackHandler(enabled = showThresholds) { showThresholds = false }

    AnimatedContent(
        targetState = showThresholds,
        transitionSpec = {
            if (targetState) {
                // Push: the threshold editor comes in from the right while the list recedes.
                (slideInHorizontally(tween(PAGE_MS, easing = FastOutSlowInEasing)) { it } +
                    fadeIn(tween(PAGE_MS)))
                    .togetherWith(
                        slideOutHorizontally(tween(PAGE_MS, easing = FastOutSlowInEasing)) { -it / 5 } +
                            fadeOut(tween(PAGE_FADE_MS)),
                    )
            } else {
                // Pop: the editor leaves to the right and the list settles back in place.
                (slideInHorizontally(tween(PAGE_MS, easing = FastOutSlowInEasing)) { -it / 5 } +
                    fadeIn(tween(PAGE_MS)))
                    .togetherWith(
                        slideOutHorizontally(tween(PAGE_MS, easing = FastOutSlowInEasing)) { it } +
                            fadeOut(tween(PAGE_FADE_MS)),
                    )
            }.using(SizeTransform(clip = false))
        },
        label = "page",
    ) { thresholds ->
        if (thresholds) {
            ThresholdsScreen(
                settings = settings,
                store = store,
                onBack = { showThresholds = false },
            )
        } else {
            HomeScaffold(
                tab = tab,
                onTabChange = { tab = it },
                settings = settings,
                store = store,
                onOpenThresholds = { showThresholds = true },
            )
        }
    }
}

@Composable
private fun HomeScaffold(
    tab: Int,
    onTabChange: (Int) -> Unit,
    settings: CarrierSettings,
    store: SettingsStore,
    onOpenThresholds: () -> Unit,
) {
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
                    onClick = { onTabChange(AppTab.Features.ordinal) },
                    icon = featuresIcon,
                    label = stringResource(R.string.tab_features),
                )
                NavigationBarItem(
                    selected = currentTab == AppTab.About,
                    onClick = { onTabChange(AppTab.About.ordinal) },
                    icon = aboutIcon,
                    label = stringResource(R.string.tab_about),
                )
            }
        },
    ) { innerPadding ->
        AnimatedContent(
            targetState = currentTab,
            transitionSpec = {
                // Move in the direction the user is walking along the bar; the incoming page
                // slides in from that side and the outgoing one fades away towards the other.
                val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (slideInHorizontally(tween(TAB_MS, easing = FastOutSlowInEasing)) { direction * it / 10 } +
                    fadeIn(tween(TAB_MS)))
                    .togetherWith(
                        slideOutHorizontally(tween(TAB_MS, easing = FastOutSlowInEasing)) { -direction * it / 10 } +
                            fadeOut(tween(TAB_MS / 2)),
                    )
            },
            label = "tab",
        ) { targetTab ->
            when (targetTab) {
                AppTab.Features -> FeaturesTab(
                    settings = settings,
                    store = store,
                    innerPadding = innerPadding,
                    scrollConnection = scrollBehavior.nestedScrollConnection,
                    onOpenThresholds = onOpenThresholds,
                )

                AppTab.About -> AboutScreen(
                    innerPadding = innerPadding,
                    scrollConnection = scrollBehavior.nestedScrollConnection,
                )
            }
        }
    }
}

@Composable
private fun FeaturesTab(
    settings: CarrierSettings,
    store: SettingsStore,
    innerPadding: PaddingValues,
    scrollConnection: NestedScrollConnection,
    onOpenThresholds: () -> Unit,
) {
    MainScreen(
        settings = settings,
        store = store,
        innerPadding = innerPadding,
        scrollConnection = scrollConnection,
        onOpenThresholds = onOpenThresholds,
    )
}
