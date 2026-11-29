package pl.pandadev.calendar.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/**
 * App theme. Dynamic (wallpaper) color is deliberately off, so both phones look the same
 * (doc/coding-rules.md, UI rules). Typography uses Material 3 defaults until Roboto Flex is
 * bundled in res/font.
 */
@Composable
fun FamilyCalendarTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val memberColors = if (darkTheme) DarkMemberColors else LightMemberColors
    CompositionLocalProvider(LocalMemberColors provides memberColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            content = content,
        )
    }
}
