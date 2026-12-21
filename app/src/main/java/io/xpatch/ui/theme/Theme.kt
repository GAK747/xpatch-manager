package io.xpatch.ui.theme
import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.colorResource
import androidx.core.view.WindowCompat
import io.xpatch.data.PaletteStyle
import io.xpatch.data.SettingsStore
import io.xpatch.data.ThemeColor
import io.xpatch.data.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeColorSpec as MiuixColorSpec
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle
internal val LocalXpDark = staticCompositionLocalOf { false }

internal fun paletteStyleOf(style: PaletteStyle): ThemePaletteStyle = when (style) {
    PaletteStyle.TONAL_SPOT -> ThemePaletteStyle.TonalSpot
    PaletteStyle.NEUTRAL -> ThemePaletteStyle.Neutral
    PaletteStyle.VIBRANT -> ThemePaletteStyle.Vibrant
    PaletteStyle.EXPRESSIVE -> ThemePaletteStyle.Expressive
    PaletteStyle.RAINBOW -> ThemePaletteStyle.Rainbow
    PaletteStyle.FRUIT_SALAD -> ThemePaletteStyle.FruitSalad
    PaletteStyle.MONOCHROME -> ThemePaletteStyle.Monochrome
    PaletteStyle.FIDELITY -> ThemePaletteStyle.Fidelity
    PaletteStyle.CONTENT -> ThemePaletteStyle.Content
    PaletteStyle.CMF -> ThemePaletteStyle.Cmf
}

internal fun colorSpecOf(spec: ThemeColorSpec): MiuixColorSpec = when (spec) {
    ThemeColorSpec.SPEC_2021 -> MiuixColorSpec.Spec2021
    else -> MiuixColorSpec.Spec2025
}

@Composable
fun XPatchTheme(
    themeMode: Int = SettingsStore.THEME_SYSTEM,
    themeColor: ThemeColor = ThemeColor.DEFAULT,
    customSeed: Long = 0L,
    useDynamicColor: Boolean = true,
    useMonet: Boolean = true,
    paletteStyle: PaletteStyle = PaletteStyle.TONAL_SPOT,
    colorSpec: ThemeColorSpec = ThemeColorSpec.SPEC_2025,
    oledDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        SettingsStore.THEME_LIGHT -> false
        SettingsStore.THEME_DARK -> true
        else -> isSystemInDarkTheme()
    }

    val animationQuality = rememberAnimationQuality()
    val seed = remember(themeColor, customSeed) {
        if (customSeed != 0L) Color(customSeed) else seedOf(themeColor)
    }
    val dynamicColor = if (useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        colorResource(android.R.color.system_accent1_500)
    } else {
        seed
    }
    val style = remember(paletteStyle) { paletteStyleOf(paletteStyle) }
    val effectiveSpec = paletteStyle.effectiveSpec(colorSpec)
    val spec = remember(effectiveSpec) { colorSpecOf(effectiveSpec) }
    val mode = when (themeMode) {
        SettingsStore.THEME_LIGHT -> ColorSchemeMode.MonetLight
        SettingsStore.THEME_DARK -> ColorSchemeMode.MonetDark
        else -> ColorSchemeMode.MonetSystem
    }
    val controller = remember(dark, useMonet, dynamicColor, style, spec, mode) {
        if (useMonet) {
            ThemeController(
                colorSchemeMode = mode,
                keyColor = dynamicColor,
                colorSpec = spec,
                paletteStyle = style,
                isDark = dark,
            )
        } else {
            ThemeController(
                colorSchemeMode = if (dark) ColorSchemeMode.Dark else ColorSchemeMode.Light,
                keyColor = null,
                colorSpec = spec,
                paletteStyle = style,
                isDark = dark,
            )
        }
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
            window.isNavigationBarContrastEnforced = false
        }
    }

    CompositionLocalProvider(
        LocalAnimationQuality provides animationQuality,
        LocalXpDark provides dark,
    ) {
        MiuixTheme(controller = controller) {
            val colors = if (dark && oledDark) {
                MiuixTheme.colorScheme.withOledDark()
            } else {
                MiuixTheme.colorScheme
            }
            MiuixTheme(colors = colors) {
                content()
            }
        }
    }
}

internal fun Colors.withOledDark(): Colors = copy(surface = Color.Black)
