package io.github.cloudmail.ui.theme

import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.cloudmail.data.ThemeMode
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@Composable
fun CloudMailTheme(
    themeMode: ThemeMode,
    monetEnabled: Boolean,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDarkBars = when (themeMode) {
        ThemeMode.Light -> false
        ThemeMode.Dark, ThemeMode.Oled -> true
        ThemeMode.System -> systemDark
    }

    val controller = remember(themeMode, monetEnabled) {
        val mode = when (themeMode) {
            ThemeMode.Light -> if (monetEnabled) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
            ThemeMode.Dark, ThemeMode.Oled -> if (monetEnabled) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
            ThemeMode.System -> if (monetEnabled) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
        }
        ThemeController(colorSchemeMode = mode)
    }

    val activity = LocalContext.current as? ComponentActivity
    SideEffect {
        val barStyle = if (useDarkBars) {
            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        } else {
            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        }
        activity?.enableEdgeToEdge(
            statusBarStyle = barStyle,
            navigationBarStyle = barStyle,
        )
    }

    if (themeMode == ThemeMode.Oled) {
        val baseColors = controller.currentColors()
        val oledColors = remember(baseColors) {
            baseColors.copy(
                background = Color.Black,
                surface = Color.Black,
                surfaceContainer = Color(0xFF101012),
                surfaceContainerHigh = Color(0xFF18181B),
                surfaceContainerHighest = Color(0xFF222226),
            )
        }
        MiuixTheme(colors = oledColors, content = content)
    } else {
        MiuixTheme(controller = controller, content = content)
    }
}
