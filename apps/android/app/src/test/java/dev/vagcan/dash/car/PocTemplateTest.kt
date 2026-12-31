package dev.vagcan.dash.car

import androidx.car.app.navigation.model.NavigationTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test

class PocTemplateTest {
    @Test
    fun buildPocTemplateReturnsValidNavigationTemplateWithMinimalActionStrip() {
        val template = PocNavigationScreen.buildPocTemplate()
        val strip = template.actionStrip
        assertNotNull("NavigationTemplate must include non-null ActionStrip", strip)

        val actions = strip!!.actions
        assertEquals(1, actions.size)
        assertEquals("vagcan", actions[0].title?.toString())
    }

    @Test
    fun omittingActionStripThrowsIllegalStateException() {
        assertThrows(IllegalStateException::class.java) {
            NavigationTemplate.Builder().build()
        }
    }
}
