package com.whatcode.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomLimitsTest {
    @Test
    fun `the largest zoom size is never under the smallest`() {
        assertEquals(20, EditorSettings.orderedZoomMax(20, 18))
        assertEquals(32, EditorSettings.orderedZoomMax(10, 32))
    }

    @Test
    fun `the largest zoom size stays within its bounds`() {
        assertEquals(EditorSettings.MIN_ZOOM_MAX_BOUND, EditorSettings.orderedZoomMax(8, 1))
        assertEquals(EditorSettings.MAX_ZOOM_BOUND, EditorSettings.orderedZoomMax(8, 500))
    }
}
