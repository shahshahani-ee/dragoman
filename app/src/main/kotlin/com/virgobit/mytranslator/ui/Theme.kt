package com.virgobit.mytranslator.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** The colors of one person's box. [quiet]: for what matters less in it. */
@Immutable
data class SideColors(val container: Color, val onContainer: Color, val quiet: Color, val chip: Color, val onChip: Color)

/** Violet for the one person, amber for the other. */
internal val SidesLight =
    listOf(
        SideColors(Color(0xFFE6DBFD), Color(0xFF1E1037), Color(0xFF564A73), Color(0xFF5B21B6), Color.White),
        SideColors(Color(0xFFFCEAD0), Color(0xFF2B1A00), Color(0xFF6B4E22), Color(0xFF8A5300), Color.White),
    )
internal val SidesDark =
    listOf(
        SideColors(Color(0xFF2C1B55), Color(0xFFF1EAFF), Color(0xFFC3B5E3), Color(0xFFC9B2FF), Color(0xFF2A0F63)),
        SideColors(Color(0xFF3B2A10), Color(0xFFFFEFD6), Color(0xFFDCC196), Color(0xFFF2B35A), Color(0xFF331F00)),
    )

internal val LocalSides = staticCompositionLocalOf { SidesLight }

private val Light =
    lightColorScheme(
        primary = Color(0xFF6B2BD9),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD9C8FB),
        onPrimaryContainer = Color(0xFF2A0F63),
        secondary = Color(0xFF5E5578),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFEBE3FD),
        onSecondaryContainer = Color(0xFF1E1037),
        tertiary = Color(0xFF8A5300),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFCEFD9),
        onTertiaryContainer = Color(0xFF2B1A00),
        background = Color(0xFFF6F3FD),
        onBackground = Color(0xFF1E1037),
        surface = Color(0xFFF6F3FD),
        onSurface = Color(0xFF1E1037),
        onSurfaceVariant = Color(0xFF5E5578),
        surfaceContainerHigh = Color.White,
        surfaceContainerHighest = Color(0xFFEBE3FD),
        outline = Color(0xFF85799F),
        outlineVariant = Color(0xFFD3C9E8),
        error = Color(0xFFB3261E),
    )

private val Dark =
    darkColorScheme(
        primary = Color(0xFFC9B2FF),
        onPrimary = Color(0xFF2A0F63),
        primaryContainer = Color(0xFF4B2E8F),
        onPrimaryContainer = Color(0xFFEBE3FD),
        secondary = Color(0xFFC3B5E3),
        onSecondary = Color(0xFF2A1F47),
        secondaryContainer = Color(0xFF33264F),
        onSecondaryContainer = Color(0xFFF1EAFF),
        tertiary = Color(0xFFF2B35A),
        onTertiary = Color(0xFF331F00),
        tertiaryContainer = Color(0xFF3B2A10),
        onTertiaryContainer = Color(0xFFFFEFD6),
        background = Color(0xFF130A26),
        onBackground = Color(0xFFF1EAFF),
        surface = Color(0xFF130A26),
        onSurface = Color(0xFFF1EAFF),
        onSurfaceVariant = Color(0xFFC3B5E3),
        surfaceContainerHigh = Color(0xFF241743),
        surfaceContainerHighest = Color(0xFF33264F),
        outline = Color(0xFF978AB5),
        outlineVariant = Color(0xFF4A3D69),
        error = Color(0xFFFFB4A9),
    )

@Composable
fun TranslatorTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSides provides if (dark) SidesDark else SidesLight) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
    }
}
