package io.github.axonex.carrierims.ui.screen

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.axonex.carrierims.R
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val REPOSITORY_URL = "https://github.com/AxoNex/carrier-ims-for-pixel-xposed"

private data class License(val name: String, val license: String, val url: String)

private data class Credit(val name: String, @StringRes val contributionRes: Int, val url: String)

/** Third party libraries this module links against, each with its repository for the license text. */
private val Libraries = listOf(
    License("libxposed API", "Apache-2.0", "https://github.com/libxposed/api"),
    License("libxposed Service", "Apache-2.0", "https://github.com/libxposed/service"),
    License("MiuiX", "Apache-2.0", "https://github.com/compose-miuix-ui/miuix"),
    License("Jetpack Compose / AndroidX", "Apache-2.0", "https://github.com/androidx/androidx"),
    License("Compose Multiplatform", "Apache-2.0", "https://github.com/JetBrains/compose-multiplatform"),
    License("Kotlin", "Apache-2.0", "https://github.com/JetBrains/kotlin"),
    License("kotlinx.coroutines", "Apache-2.0", "https://github.com/Kotlin/kotlinx.coroutines"),
    License("MaterialKolor", "MIT", "https://github.com/jordond/materialkolor"),
)

private val Credits = listOf(
    Credit("vvb2060/Ims", R.string.credit_ims, "https://github.com/vvb2060/Ims"),
    Credit("nku100/carrier-ims", R.string.credit_carrier_ims, "https://github.com/nku100/carrier-ims"),
    Credit("libxposed", R.string.credit_libxposed, "https://github.com/libxposed/api"),
    Credit("MiuiX", R.string.credit_miuix, "https://github.com/compose-miuix-ui/miuix"),
)

@Composable
fun AboutScreen(
    innerPadding: PaddingValues,
    scrollConnection: NestedScrollConnection,
) {
    val uriHandler = LocalUriHandler.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollConnection),
        contentPadding = innerPadding,
    ) {
        item(key = "identity") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    modifier = Modifier.padding(horizontal = 28.dp),
                    style = MiuixTheme.textStyles.title3,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = REPOSITORY_URL,
                    modifier = Modifier
                        .clickable { uriHandler.openUri(REPOSITORY_URL) }
                        .padding(horizontal = 28.dp, vertical = 4.dp),
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
            }
        }

        item(key = "licenses_header") { SmallTitle(stringResource(R.string.about_licenses)) }
        item(key = "licenses_card") {
            Card(modifier = aboutCardModifier()) {
                Libraries.forEachIndexed { index, library ->
                    if (index > 0) HorizontalDivider()
                    ArrowPreference(
                        title = library.name,
                        summary = library.license,
                        onClick = { uriHandler.openUri(library.url) },
                    )
                }
            }
        }

        item(key = "credits_header") { SmallTitle(stringResource(R.string.about_credits)) }
        item(key = "credits_card") {
            Card(modifier = aboutCardModifier()) {
                Credits.forEachIndexed { index, credit ->
                    if (index > 0) HorizontalDivider()
                    ArrowPreference(
                        title = credit.name,
                        summary = stringResource(credit.contributionRes),
                        onClick = { uriHandler.openUri(credit.url) },
                    )
                }
            }
        }

        item(key = "bottom_spacer") { Spacer(Modifier.height(12.dp)) }
    }
}

private fun aboutCardModifier(): Modifier = Modifier
    .fillMaxWidth()
    .padding(horizontal = 12.dp)
    .padding(bottom = 12.dp)
