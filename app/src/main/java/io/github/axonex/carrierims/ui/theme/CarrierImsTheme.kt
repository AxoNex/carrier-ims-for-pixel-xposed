package io.github.axonex.carrierims.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * Follows the system wallpaper on Android 12+ (what a Pixel user expects from a system
 * utility) and falls back to the stock miuix palette on older releases, where dynamic
 * color is unavailable.
 */
@Composable
fun CarrierImsTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ColorSchemeMode.MonetSystem
    } else {
        ColorSchemeMode.System
    }
    val controller = remember(mode, dark) {
        ThemeController(colorSchemeMode = mode, isDark = dark)
    }
    MiuixTheme(controller = controller, content = content)
}
