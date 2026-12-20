package com.burock.doco.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutTest {
    private fun check(expected: Layout, width: Int, height: Int) =
        assertEquals("$width x $height", expected, layoutFor(width.toFloat(), height.toFloat()))

    @Test
    fun picksTheLayoutFromTheWindowSize() {
        check(Layout.NARROW, 360, 640)
        check(Layout.NARROW, 412, 915)
        check(Layout.MEDIUM, 640, 360)
        check(Layout.MEDIUM, 800, 1280)
        check(Layout.WIDE, 841, 701)
        check(Layout.WIDE, 1280, 800)
    }

    /** Wide but very low: the two bars of the wide layout would take a quarter of the height. */
    @Test
    fun phonesOnTheirSideKeepTheRail() = check(Layout.MEDIUM, 915, 412)
}
