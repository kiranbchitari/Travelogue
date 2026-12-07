package com.travelogue.app.data.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Makes the uploaded copy of a document smaller without changing a byte of what comes back.
 * Photos, receipts and picture documents are shrunk by [ImageOptimizer] instead; this is for the
 * rest (PDF tickets, text, spreadsheets), where nothing may be lost.
 *
 * A packed upload is [MAGIC] followed by the gzip of the file. A file gzip cannot shrink by at least
 * [MIN_SAVING] (most PDFs with scanned pages, anything already zipped) goes up as it is, so a
 * download only pays for unpacking when it saved something.
 */
object FilePacking {
    private val MAGIC = byteArrayOf('T'.code.toByte(), 'L'.code.toByte(), 'G'.code.toByte(), 'Z'.code.toByte(), 1)
    private const val MIN_SAVING = 0.05

    /** The bytes to upload for a file whose content is [raw]. */
    fun pack(raw: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(raw.size / 2 + 64)
        out.write(MAGIC)
        GZIPOutputStream(out).use { it.write(raw) }
        val packed = out.toByteArray()
        // A file that happens to start with the marker must be packed, or it would be unpacked as one.
        return if (packed.size <= raw.size * (1 - MIN_SAVING) || raw.startsWith(MAGIC)) packed else raw
    }

    /** The file's content from downloaded [bytes], whether or not they were packed. */
    fun unpack(bytes: ByteArray): ByteArray {
        if (!bytes.startsWith(MAGIC)) return bytes
        return GZIPInputStream(ByteArrayInputStream(bytes, MAGIC.size, bytes.size - MAGIC.size)).use { it.readBytes() }
    }

    fun isPacked(bytes: ByteArray): Boolean = bytes.startsWith(MAGIC)

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
}
