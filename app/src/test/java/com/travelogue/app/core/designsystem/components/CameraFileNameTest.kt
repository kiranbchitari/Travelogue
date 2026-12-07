package com.travelogue.app.core.designsystem.components

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class CameraFileNameTest {
    private val now = LocalDateTime.of(2026, 12, 7, 10, 45, 12)

    @Test fun `a picture is named after when it was taken`() {
        assertEquals("Photo 7 Dec 10.45.jpg", cameraFileName(now) { false })
    }

    @Test fun `pictures taken in the same minute get their own names`() {
        val used = mutableSetOf<String>()
        val names = List(3) { cameraFileName(now) { it in used }.also(used::add) }
        assertEquals(listOf("Photo 7 Dec 10.45.jpg", "Photo 7 Dec 10.45 (2).jpg", "Photo 7 Dec 10.45 (3).jpg"), names)
    }

    @Test fun `the name is in English whatever the phone's language`() {
        val before = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        try {
            assertEquals("Photo 3 Mar 08.05.jpg", cameraFileName(LocalDateTime.of(2027, 3, 3, 8, 5)) { false })
        } finally {
            java.util.Locale.setDefault(before)
        }
    }
}
