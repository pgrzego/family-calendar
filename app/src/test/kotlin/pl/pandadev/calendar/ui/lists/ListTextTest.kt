package pl.pandadev.calendar.ui.lists

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.pandadev.calendar.core.model.Limits

class ListTextTest {
    @Test
    fun itemTextIsOneTrimmedLine() {
        assertEquals("Milk 2 l", ListViewModel.cleanText("  Milk\n2\t l  "))
        assertEquals("", ListViewModel.cleanText(" \n "))
    }

    @Test
    fun itemTextIsCutAtTheLimit() {
        assertEquals(Limits.LIST_ITEM_MAX, ListViewModel.cleanText("x".repeat(Limits.LIST_ITEM_MAX + 10)).length)
    }

    @Test
    fun clipDoesNotCutAnEmojiInHalf() {
        val text = "ab🥛" // "ab" and a glass of milk, which takes two chars
        assertEquals("ab", ListViewModel.clip(text, 3))
        assertEquals(text, ListViewModel.clip(text, 4))
        assertEquals("a", ListViewModel.clip(text, 1))
    }
}
