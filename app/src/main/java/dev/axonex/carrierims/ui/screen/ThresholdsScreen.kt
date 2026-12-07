package dev.axonex.carrierims.ui.screen

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.axonex.carrierims.R
import dev.axonex.carrierims.settings.CarrierSettings
import dev.axonex.carrierims.settings.NrThresholds
import dev.axonex.carrierims.settings.SettingsStore
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@Composable
fun ThresholdsScreen(
    settings: CarrierSettings,
    store: SettingsStore,
    onBack: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    var draft by remember(settings.thresholds) { mutableStateOf(settings.thresholds) }

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = stringResource(R.string.threshold_editor_title),
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Back),
                            contentDescription = stringResource(R.string.action_back),
                            modifier = Modifier.size(24.dp),
                            tint = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = innerPadding,
        ) {
            item(key = "sliders") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    ThresholdSlider(
                        titleRes = R.string.threshold_poor,
                        value = draft.poor,
                        onValueChange = { draft = draft.withValueAt(0, it) },
                        onFinished = { store.setThresholds(draft) },
                    )
                    HorizontalDivider()
                    ThresholdSlider(
                        titleRes = R.string.threshold_moderate,
                        value = draft.moderate,
                        onValueChange = { draft = draft.withValueAt(1, it) },
                        onFinished = { store.setThresholds(draft) },
                    )
                    HorizontalDivider()
                    ThresholdSlider(
                        titleRes = R.string.threshold_good,
                        value = draft.good,
                        onValueChange = { draft = draft.withValueAt(2, it) },
                        onFinished = { store.setThresholds(draft) },
                    )
                    HorizontalDivider()
                    ThresholdSlider(
                        titleRes = R.string.threshold_great,
                        value = draft.great,
                        onValueChange = { draft = draft.withValueAt(3, it) },
                        onFinished = { store.setThresholds(draft) },
                    )
                }
            }

            item(key = "hint") {
                Text(
                    text = stringResource(R.string.threshold_hint, NrThresholds.MIN, NrThresholds.MAX),
                    modifier = Modifier.padding(horizontal = 28.dp),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onBackgroundVariant,
                )
                Spacer(Modifier.height(12.dp))
            }

            item(key = "reset") {
                TextButton(
                    text = stringResource(R.string.action_reset),
                    onClick = {
                        store.resetThresholds()
                        draft = NrThresholds.Default
                    },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ThresholdSlider(
    titleRes: Int,
    value: Int,
    onValueChange: (Int) -> Unit,
    onFinished: () -> Unit,
) {
    SliderPreference(
        value = value.toFloat(),
        onValueChange = { onValueChange(it.roundToInt()) },
        onValueChangeFinished = onFinished,
        title = stringResource(titleRes),
        valueText = stringResource(R.string.dbm_value, value),
        valueRange = NrThresholds.MIN.toFloat()..NrThresholds.MAX.toFloat(),
        steps = (NrThresholds.MAX - NrThresholds.MIN) - 1,
        insideMargin = PaddingValues(16.dp, 16.dp, 16.dp, 0.dp),
    )
}
