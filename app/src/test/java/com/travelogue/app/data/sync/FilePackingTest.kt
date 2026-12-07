package com.travelogue.app.data.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.random.Random

class FilePackingTest {

    private val text = ("Boarding pass  BLR to COK  Seat 14C  Gate 22\n".repeat(400)).toByteArray()
    private val noise = Random(7).nextBytes(64 * 1024)
    private val marker = byteArrayOf('T'.code.toByte(), 'L'.code.toByte(), 'G'.code.toByte(), 'Z'.code.toByte(), 1)

    @Test fun `a file that compresses goes up smaller and comes back byte for byte`() {
        val packed = FilePacking.pack(text)
        assertTrue(packed.size < text.size / 4)
        assertTrue(FilePacking.isPacked(packed))
        assertArrayEquals(text, FilePacking.unpack(packed))
    }

    @Test fun `a file that does not compress goes up untouched`() {
        val packed = FilePacking.pack(noise)
        assertSame(noise, packed)
        assertFalse(FilePacking.isPacked(packed))
        assertArrayEquals(noise, FilePacking.unpack(packed))
    }

    @Test fun `a saving under five percent is not worth unpacking for`() {
        // Mostly noise with a little text: gzip saves something, but not enough.
        val mixed = noise + text.copyOf(1024)
        assertSame(mixed, FilePacking.pack(mixed))
    }

    @Test fun `files uploaded before packing existed are left as they are`() {
        val pdf = "%PDF-1.7 anything".toByteArray()
        val webp = "RIFF....WEBP".toByteArray()
        assertSame(pdf, FilePacking.unpack(pdf))
        assertSame(webp, FilePacking.unpack(webp))
    }

    @Test fun `a user's own gzip file is not mistaken for a packed one`() {
        val gz = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(text) } }.toByteArray()
        assertArrayEquals(gz, FilePacking.unpack(FilePacking.pack(gz)))
        assertSame(gz, FilePacking.unpack(gz))
    }

    @Test fun `a file that starts with the marker still round-trips`() {
        val odd = marker + noise
        val packed = FilePacking.pack(odd)
        assertTrue(packed.size > odd.size) // packed although bigger, so it is not unpacked as something else
        assertArrayEquals(odd, FilePacking.unpack(packed))
    }

    @Test fun `empty and tiny files round-trip`() {
        for (bytes in listOf(ByteArray(0), byteArrayOf(1), marker.copyOf(3))) {
            assertArrayEquals(bytes, FilePacking.unpack(FilePacking.pack(bytes)))
        }
    }
}
