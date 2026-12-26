package com.waveplayer.app.core.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.waveplayer.app.model.AppPreferences
import com.waveplayer.app.model.ThemeMode

@Composable
fun WavePlayerTheme(
    preferences: AppPreferences,
    artworkAccent: Color? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val useDark = when (preferences.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }

    val accent = if (preferences.useArtworkColor && artworkAccent != null) {
        artworkAccent
    } else {
        Color(preferences.accentColorHex)
    }

    val colorScheme = when {
        preferences.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val base = if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (preferences.themeMode == ThemeMode.AMOLED) {
                base.copy(background = Color.Black, surface = Color(0xFF0B0B0F), surfaceVariant = Color(0xFF17171D))
            } else {
                base
            }
        }
        preferences.themeMode == ThemeMode.AMOLED -> darkColorScheme(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = accent.copy(alpha = 0.22f),
            onPrimaryContainer = accent,
            secondary = accent,
            background = Color.Black,
            onBackground = Color(0xFFF5F5F7),
            surface = Color(0xFF0D0D11),
            onSurface = Color(0xFFF5F5F7),
            surfaceVariant = Color(0xFF18181F),
            onSurfaceVariant = Color(0xFFA0A0B2),
            outline = Color(0xFF282834)
        )
        useDark -> darkColorScheme(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = accent.copy(alpha = 0.22f),
            onPrimaryContainer = accent,
            secondary = accent,
            background = Color(0xFF121218),
            onBackground = Color(0xFFF2F2F7),
            surface = Color(0xFF1B1B24),
            onSurface = Color(0xFFF2F2F7),
            surfaceVariant = Color(0xFF252532),
            onSurfaceVariant = Color(0xFFA0A0B2),
            outline = Color(0xFF323244)
        )
        else -> lightColorScheme(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = accent.copy(alpha = 0.16f),
            onPrimaryContainer = accent,
            secondary = accent,
            background = Color(0xFFF6F6FA),
            onBackground = Color(0xFF14141C),
            surface = Color.White,
            onSurface = Color(0xFF14141C),
            surfaceVariant = Color(0xFFECECF4),
            onSurfaceVariant = Color(0xFF636378),
            outline = Color(0xFFDADAE5)
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        content = content
    )
}
