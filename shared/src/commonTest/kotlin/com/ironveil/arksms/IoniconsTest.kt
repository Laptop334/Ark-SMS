package com.ironveil.arksms

import com.ironveil.arksms.ionicons.HelpCircleOutline
import com.ironveil.arksms.ionicons.IonStyle
import com.ironveil.arksms.ionicons.Ionicons
import com.ironveil.arksms.ionicons.all
import com.ironveil.arksms.ionicons.byName
import com.ironveil.arksms.ionicons.byNameOrDefault
import com.ironveil.arksms.ionicons.search
import androidx.compose.ui.graphics.vector.VectorPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class IoniconsTest {

    @Test
    fun allHas936IconsWithNoDuplicates() {
        val all = Ionicons.all
        assertEquals(936, all.size)
        assertEquals(all.size, all.map { it.name }.toSet().size, "duplicate names")
        assertEquals(421, all.count { it.style == IonStyle.Outline })
        assertEquals(421, all.count { it.style == IonStyle.Filled })
        assertEquals(94, all.count { it.style == IonStyle.Logo })
    }

    @Test
    fun everyIconBuilds() {
        Ionicons.all.forEach { info ->
            assertNotNull(Ionicons.byName(info.name), "byName(${info.name}) is null")
            assertNotNull(info.vector, "${info.name} didn't build")
        }
    }

    @Test
    fun lookups() {
        assertNotNull(Ionicons.byName("restaurant-outline"))
        assertNull(Ionicons.byName("restaurant-sharp"))
        assertSame(Ionicons.HelpCircleOutline, Ionicons.byNameOrDefault("nope"))
    }

    @Test
    fun outlineIconsSetNoFillOnTheSvgTagStayLines() {
        // wifi-outline's SVG says fill="none" on <svg>, not on its paths (converter bug, 2026-12-07)
        val paths = Ionicons.byName("wifi-outline")!!.root.filterIsInstance<VectorPath>()
        assertTrue(paths.isNotEmpty())
        assertTrue(paths.all { it.fill == null }, "wifi-outline has a filled path")
    }

    private fun names(query: String, style: IonStyle) = Ionicons.search(query, style).map { it.name }

    @Test
    fun searchByName() {
        assertEquals("restaurant-outline", names("restaurant", IonStyle.Outline).first())
    }

    @Test
    fun searchByKeyword() {
        assertTrue("pizza-outline" in names("food", IonStyle.Outline))
    }

    @Test
    fun searchByPrefix() {
        val r = names("cal", IonStyle.Outline)
        assertTrue("calendar-outline" in r)
        assertTrue("calculator-outline" in r)
    }

    @Test
    fun searchKeepsToOneStyle() {
        val r = names("star", IonStyle.Filled)
        assertTrue("star" in r)
        assertTrue("star-outline" !in r)
    }

    @Test
    fun emptyAndNoMatch() {
        assertEquals(94, Ionicons.search("", IonStyle.Logo).size)
        assertTrue(Ionicons.search("zzzz", IonStyle.Outline).isEmpty())
    }
}
