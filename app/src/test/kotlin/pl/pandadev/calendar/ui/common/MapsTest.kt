package pl.pandadev.calendar.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class MapsTest {
    @Test
    fun theLocationBecomesAnEncodedMapSearch() {
        // Spaces, "&" and "," would otherwise break the query; Polish letters go as UTF-8.
        assertEquals("geo:0,0?q=1st+%26+Pike%2C+Seattle", mapSearchUri(" 1st & Pike, Seattle "))
        assertEquals("geo:0,0?q=%C5%81%C3%B3d%C5%BA+%23+3", mapSearchUri("Łódź # 3"))
    }
}
