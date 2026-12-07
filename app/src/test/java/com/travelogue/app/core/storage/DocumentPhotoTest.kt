package com.travelogue.app.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which attachments are shrunk on import, and what they are called afterwards. */
class DocumentPhotoTest {
    private val mb = 1024L * 1024

    @Test fun `a camera picture is shrunk`() {
        assertTrue(MediaStorage.isLargePhoto("image/jpeg", 6 * mb))
        assertTrue(MediaStorage.isLargePhoto("image/heic", 3 * mb))
        assertTrue(MediaStorage.isLargePhoto("IMAGE/JPEG", 6 * mb))
    }

    @Test fun `a small photo is left as it is`() {
        assertFalse(MediaStorage.isLargePhoto("image/jpeg", 300 * 1024))
        assertFalse(MediaStorage.isLargePhoto("image/jpeg", MediaStorage.PHOTO_COMPRESS_ABOVE_BYTES))
    }

    @Test fun `screenshots and files are never re-encoded`() {
        assertFalse(MediaStorage.isLargePhoto("image/png", 6 * mb))
        assertFalse(MediaStorage.isLargePhoto("image/webp", 6 * mb))
        assertFalse(MediaStorage.isLargePhoto("application/pdf", 6 * mb))
        assertFalse(MediaStorage.isLargePhoto("application/octet-stream", 6 * mb))
    }

    @Test fun `a photo of unknown size is left alone`() {
        assertFalse(MediaStorage.isLargePhoto("image/jpeg", 0))
    }

    @Test fun `a jpeg keeps its name`() {
        assertEquals("Photo 7 Dec 10.45.jpg", MediaStorage.jpegName("Photo 7 Dec 10.45.jpg"))
        assertEquals("IMG_2041.JPEG", MediaStorage.jpegName("IMG_2041.JPEG"))
    }

    @Test fun `a heic photo is renamed to match what is stored`() {
        assertEquals("IMG_2041.jpg", MediaStorage.jpegName("IMG_2041.HEIC"))
        assertEquals("boarding.pass.jpg", MediaStorage.jpegName("boarding.pass.heif"))
    }

    @Test fun `a name with no usable extension gains one`() {
        assertEquals("Ticket.jpg", MediaStorage.jpegName("Ticket"))
        assertEquals("E-Ticket 21.11.jpg", MediaStorage.jpegName("E-Ticket 21.11"))
    }
}
