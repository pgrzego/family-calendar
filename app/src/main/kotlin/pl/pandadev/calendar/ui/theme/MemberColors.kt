package pl.pandadev.calendar.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Colors for one family member: accent for dots and avatars, container pair for event cards. */
@Immutable
data class MemberColor(
    val accent: Color,
    val onAccent: Color,
    val container: Color,
    val onContainer: Color,
)

/**
 * Member palette indexed by `Member.colorSlot` (doc/data-model.md). Harmonized toward the seed
 * color; values from the "Color & type tokens" board. "Everyone" uses the primary color roles.
 */
@Immutable
data class MemberColors(val slots: List<MemberColor>) {
    fun forSlot(slot: Int): MemberColor = slots[slot.mod(slots.size)]
}

val LocalMemberColors = staticCompositionLocalOf { LightMemberColors }

internal val LightMemberColors = MemberColors(
    listOf(
        // Blue: "Me" in the designs
        MemberColor(Color(0xFF005EB2), Color(0xFFFFFFFF), Color(0xFFD5E3FF), Color(0xFF004788)),
        // Orange: "Partner"
        MemberColor(Color(0xFF865300), Color(0xFFFFFFFF), Color(0xFFFFDDB8), Color(0xFF653E00)),
        // Magenta: "Kid"
        MemberColor(Color(0xFF9F2A97), Color(0xFFFFFFFF), Color(0xFFFFD7F3), Color(0xFF82027D)),
    ),
)

internal val DarkMemberColors = MemberColors(
    listOf(
        MemberColor(Color(0xFFA7C8FF), Color(0xFF003060), Color(0xFF004788), Color(0xFFD5E3FF)),
        MemberColor(Color(0xFFFFB960), Color(0xFF472A00), Color(0xFF653E00), Color(0xFFFFDDB8)),
        MemberColor(Color(0xFFFFABEF), Color(0xFF5C0058), Color(0xFF82027D), Color(0xFFFFD7F3)),
    ),
)
