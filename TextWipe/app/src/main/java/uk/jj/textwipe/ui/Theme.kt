// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.ui

import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Amber = Color(0xFFFFBA70)
val Coral = Color(0xFFFF746D)
val Mint = Color(0xFF6ADCB5)
val Ink = Color(0xFF090D16)

private val Dark = darkColorScheme(
    primary = Amber, onPrimary = Color(0xFF3F260B), primaryContainer = Color(0xFF49301B), onPrimaryContainer = Amber,
    secondary = Mint, onSecondary = Color(0xFF0C362B),
    background = Ink, onBackground = Color(0xFFF2F3F8),
    surface = Color(0xFF101725), onSurface = Color(0xFFF2F3F8),
    surfaceVariant = Color(0xFF1A2434), onSurfaceVariant = Color(0xFF9EAAC0),
    outline = Color(0xFF344056), outlineVariant = Color(0xFF253044),
    error = Coral, onError = Color(0xFF420B09)
)
private val Light = lightColorScheme(
    primary = Color(0xFF8C4800), onPrimary = Color.White, primaryContainer = Color(0xFFFFDFC0), onPrimaryContainer = Color(0xFF553000),
    secondary = Color(0xFF006C51), background = Color(0xFFF3F5F9), onBackground = Color(0xFF131D2D),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF131D2D), surfaceVariant = Color(0xFFE8EDF5),
    onSurfaceVariant = Color(0xFF4C5C73), outline = Color(0xFF718198), outlineVariant = Color(0xFFD5DCE7),
    error = Color(0xFFB3261E)
)

@Composable fun TextWipeTheme(mode: String = "dark", content: @Composable () -> Unit) {
    val dark = mode == "dark" || (mode == "system" && isSystemInDarkTheme())
    // Status and navigation bar icons follow the app's own theme, not the phone's,
    // so the clock and battery stay readable on the dark and light backgrounds.
    val activity = LocalActivity.current as? ComponentActivity
    LaunchedEffect(activity, dark) {
        activity?.enableEdgeToEdge(
            statusBarStyle = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT) else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT) else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Typography(
        displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 48.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold, letterSpacing = (-2).sp),
        headlineLarge = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
        headlineMedium = TextStyle(fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp),
        titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 25.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
        labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
        labelSmall = TextStyle(fontSize = 10.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
    ), content = content)
}
