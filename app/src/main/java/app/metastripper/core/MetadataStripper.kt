package app.metastripper.core

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32

/**
 * Lossless metadata removal for JPEG, PNG and WebP.
 *
 * The image data itself is never decoded or re-compressed: the file is parsed
 * into its container blocks (JPEG segments, PNG chunks, RIFF chunks) and only
 * the blocks that carry metadata are dropped. Pure Kotlin, no Android APIs, so
 * it can be unit-tested on the JVM.
 */
object MetadataStripper {

    fun detectFormat(data: ByteArray): ImageFormat {
        if (data.size >= 3 && u8(data, 0) == 0xFF && u8(data, 1) == 0xD8 && u8(data, 2) == 0xFF) {
            return ImageFormat.JPEG
        }
        if (data.size >= 8 && PNG_SIGNATURE.indices.all { data[it] == PNG_SIGNATURE[it] }) {
            return ImageFormat.PNG
        }
        if (data.size >= 12 && ascii(data, 0, 4) == "RIFF" && ascii(data, 8, 4) == "WEBP") {
            return ImageFormat.WEBP
        }
        return ImageFormat.UNKNOWN
    }

    /**
     * Returns a cleaned copy of [input].
     *
     * @param keepOrientation when true and the original said the photo is rotated,
     *        a minimal EXIF block containing only the Orientation tag is written
     *        back, so the photo is not displayed sideways.
     * @throws UnsupportedFormatException for formats other than JPEG/PNG/WebP.
     * @throws CorruptImageException when the container structure is broken.
     */
    fun strip(input: ByteArray, keepOrientation: Boolean = true): StripResult =
        when (val format = detectFormat(input)) {
            ImageFormat.JPEG -> stripJpeg(input, keepOrientation)
            ImageFormat.PNG -> stripPng(input, keepOrientation)
            ImageFormat.WEBP -> stripWebp(input, keepOrientation)
            ImageFormat.UNKNOWN -> throw UnsupportedFormatException(format)
        }

    // ---------------------------------------------------------------- JPEG

    private fun stripJpeg(src: ByteArray, keepOrientation: Boolean): StripResult {
        val n = src.size
        val out = ByteArrayOutputStream(n)
        val removed = mutableListOf<RemovedBlock>()
        var keptOrientation: Int? = null

        out.write(0xFF); out.write(0xD8)
        var pos = 2

        while (pos < n) {
            if (u8(src, pos) != 0xFF) throw CorruptImageException("Expected JPEG marker at $pos")
            while (pos < n && u8(src, pos) == 0xFF) pos++ // fill bytes
            if (pos >= n) break
            val marker = u8(src, pos)
            pos++

            // Markers without a length field.
            if (marker == 0xD9) { // EOI
                out.write(0xFF); out.write(0xD9)
                val trailer = n - pos
                if (trailer > 0) removed += RemovedBlock(BlockKind.TRAILER, trailer)
                return StripResult(ImageFormat.JPEG, out.toByteArray(), removed, keptOrientation)
            }
            if (marker == 0x01 || marker in 0xD0..0xD7) {
                out.write(0xFF); out.write(marker)
                continue
            }
            if (marker == 0xD8 || marker == 0x00) throw CorruptImageException("Unexpected marker $marker")

            if (pos + 2 > n) throw CorruptImageException("Truncated segment header")
            val len = u16be(src, pos)
            if (len < 2 || pos + len > n) throw CorruptImageException("Bad segment length")
            val pStart = pos + 2
            val pLen = len - 2
            val segTotal = len + 2

            when (marker) {
                0xE0 -> { // APP0
                    when {
                        startsWith(src, pStart, pLen, JFIF_ID) -> writeJfifWithoutThumbnail(out, src, pStart, pLen, removed)
                        startsWith(src, pStart, pLen, JFXX_ID) -> removed += RemovedBlock(BlockKind.EXTRA_IMAGES, segTotal)
                        else -> removed += RemovedBlock(BlockKind.OTHER, segTotal)
                    }
                }
                0xE1 -> { // APP1: EXIF or XMP
                    when {
                        startsWith(src, pStart, pLen, EXIF_ID) -> {
                            removed += RemovedBlock(BlockKind.EXIF, segTotal)
                            val o = readTiffOrientation(src, pStart + EXIF_ID.size, pLen - EXIF_ID.size)
                            if (keepOrientation && keptOrientation == null && o in 2..8) {
                                val tiff = minimalOrientationTiff(o)
                                val segLen = 2 + EXIF_ID.size + tiff.size
                                out.write(0xFF); out.write(0xE1)
                                out.write(segLen shr 8); out.write(segLen and 0xFF)
                                out.write(EXIF_ID); out.write(tiff)
                                keptOrientation = o
                            }
                        }
                        startsWith(src, pStart, pLen, XMP_ID) || startsWith(src, pStart, pLen, XMP_EXT_ID) ->
                            removed += RemovedBlock(BlockKind.XMP, segTotal)
                        else -> removed += RemovedBlock(BlockKind.OTHER, segTotal)
                    }
                }
                0xE2 -> { // APP2: ICC profile (keep, needed for correct colours) or MPF
                    when {
                        startsWith(src, pStart, pLen, ICC_ID) -> copySegment(out, marker, src, pos, len)
                        startsWith(src, pStart, pLen, MPF_ID) -> removed += RemovedBlock(BlockKind.EXTRA_IMAGES, segTotal)
                        else -> removed += RemovedBlock(BlockKind.OTHER, segTotal)
                    }
                }
                0xED -> removed += RemovedBlock(BlockKind.IPTC, segTotal) // APP13 Photoshop / IPTC
                0xEE -> { // APP14 Adobe: colour transform info, required to decode some CMYK files
                    if (startsWith(src, pStart, pLen, ADOBE_ID)) copySegment(out, marker, src, pos, len)
                    else removed += RemovedBlock(BlockKind.OTHER, segTotal)
                }
                in 0xE3..0xEF -> removed += RemovedBlock(BlockKind.OTHER, segTotal)
                0xFE -> removed += RemovedBlock(BlockKind.COMMENT, segTotal)
                else -> copySegment(out, marker, src, pos, len) // DQT, DHT, SOFn, DRI, SOS...
            }
            pos += len

            if (marker == 0xDA) { // SOS: copy entropy-coded data up to the next real marker
                val scanStart = pos
                var i = pos
                while (i < n) {
                    if (u8(src, i) == 0xFF && i + 1 < n) {
                        val m = u8(src, i + 1)
                        if (m == 0x00 || m in 0xD0..0xD7) { i += 2; continue }
                        if (m == 0xFF) { i++; continue }
                        break
                    }
                    i++
                }
                out.write(src, scanStart, i - scanStart)
                pos = i
            }
        }
        // File ended without EOI: close it properly.
        out.write(0xFF); out.write(0xD9)
        return StripResult(ImageFormat.JPEG, out.toByteArray(), removed, keptOrientation)
    }

    private fun copySegment(out: ByteArrayOutputStream, marker: Int, src: ByteArray, lenPos: Int, len: Int) {
        out.write(0xFF); out.write(marker)
        out.write(src, lenPos, len)
    }

    /** Keeps the JFIF header (harmless, some decoders want it) but drops its embedded thumbnail. */
    private fun writeJfifWithoutThumbnail(
        out: ByteArrayOutputStream, src: ByteArray, pStart: Int, pLen: Int, removed: MutableList<RemovedBlock>,
    ) {
        if (pLen < 14) { // malformed, copy as-is
            out.write(0xFF); out.write(0xE0); out.write((pLen + 2) shr 8); out.write((pLen + 2) and 0xFF)
            out.write(src, pStart, pLen)
            return
        }
        out.write(0xFF); out.write(0xE0); out.write(0); out.write(16)
        out.write(src, pStart, 12)       // "JFIF\0", version, units, densities
        out.write(0); out.write(0)       // no thumbnail
        if (pLen > 14) removed += RemovedBlock(BlockKind.EXTRA_IMAGES, pLen - 14)
    }

    // ----------------------------------------------------------------- PNG

    private fun stripPng(src: ByteArray, keepOrientation: Boolean): StripResult {
        val n = src.size
        val out = ByteArrayOutputStream(n)
        val removed = mutableListOf<RemovedBlock>()
        var keptOrientation: Int? = null
        out.write(src, 0, 8)
        var pos = 8
        while (pos < n) {
            if (pos + 8 > n) throw CorruptImageException("Truncated PNG chunk")
            val len = u32be(src, pos)
            if (len < 0 || len > n) throw CorruptImageException("Bad PNG chunk length")
            val type = ascii(src, pos + 4, 4)
            val total = 12 + len
            if (pos + total > n) throw CorruptImageException("Truncated PNG chunk data")
            val dStart = pos + 8

            when (type) {
                "tEXt", "zTXt" -> removed += RemovedBlock(BlockKind.TEXT, total)
                "iTXt" -> removed += RemovedBlock(
                    if (startsWith(src, dStart, len, PNG_XMP_KEY)) BlockKind.XMP else BlockKind.TEXT, total,
                )
                "eXIf" -> {
                    removed += RemovedBlock(BlockKind.EXIF, total)
                    val o = readTiffOrientation(src, dStart, len)
                    if (keepOrientation && keptOrientation == null && o in 2..8) {
                        writePngChunk(out, "eXIf", minimalOrientationTiff(o))
                        keptOrientation = o
                    }
                }
                "tIME" -> removed += RemovedBlock(BlockKind.TIMESTAMP, total)
                "dSIG", "caBX" -> removed += RemovedBlock(BlockKind.OTHER, total)
                else -> out.write(src, pos, total)
            }
            pos += total
            if (type == "IEND") {
                val trailer = n - pos
                if (trailer > 0) removed += RemovedBlock(BlockKind.TRAILER, trailer)
                return StripResult(ImageFormat.PNG, out.toByteArray(), removed, keptOrientation)
            }
        }
        throw CorruptImageException("PNG has no IEND chunk")
    }

    private fun writePngChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        writeU32be(out, data.size)
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32().apply { update(typeBytes); update(data) }
        writeU32be(out, crc.value.toInt())
    }

    // ---------------------------------------------------------------- WebP

    private fun stripWebp(src: ByteArray, keepOrientation: Boolean): StripResult {
        val n = src.size
        val removed = mutableListOf<RemovedBlock>()
        val riffSize = u32le(src, 4).toLong() and 0xFFFFFFFFL
        val end = minOf(n.toLong(), 8L + riffSize).toInt()
        val chunks = mutableListOf<Pair<String, ByteArray>>()
        var keptOrientation: Int? = null
        var hasVp8x = false

        var pos = 12
        while (pos + 8 <= end) {
            val fourcc = ascii(src, pos, 4)
            val size = u32le(src, pos + 4)
            if (size < 0 || pos + 8L + size > end) throw CorruptImageException("Bad WebP chunk size")
            val padded = size + (size and 1)
            val total = 8 + minOf(padded, end - pos - 8)
            val dStart = pos + 8
            when (fourcc) {
                "EXIF" -> {
                    removed += RemovedBlock(BlockKind.EXIF, total)
                    // Some writers prefix the TIFF data with "Exif\0\0".
                    val o = if (startsWith(src, dStart, size, EXIF_ID)) {
                        readTiffOrientation(src, dStart + EXIF_ID.size, size - EXIF_ID.size)
                    } else {
                        readTiffOrientation(src, dStart, size)
                    }
                    if (keepOrientation && keptOrientation == null && o in 2..8) {
                        chunks += "EXIF" to minimalOrientationTiff(o)
                        keptOrientation = o
                    }
                }
                "XMP " -> removed += RemovedBlock(BlockKind.XMP, total)
                else -> {
                    if (fourcc == "VP8X") hasVp8x = true
                    chunks += fourcc to src.copyOfRange(dStart, dStart + size)
                }
            }
            pos += 8 + padded
        }
        if (end < n) removed += RemovedBlock(BlockKind.TRAILER, n - end)

        // Without a VP8X header a reader ignores EXIF anyway, so do not write one.
        if (!hasVp8x && keptOrientation != null) {
            chunks.removeAll { it.first == "EXIF" }
            keptOrientation = null
        }
        // Update VP8X feature flags: bit 3 = EXIF present, bit 2 = XMP present.
        chunks.firstOrNull { it.first == "VP8X" }?.second?.let { vp8x ->
            if (vp8x.isNotEmpty()) {
                var flags = vp8x[0].toInt() and 0xFF
                flags = flags and 0x04.inv()
                flags = if (keptOrientation != null) flags or 0x08 else flags and 0x08.inv()
                vp8x[0] = flags.toByte()
            }
        }
        // Keep EXIF after the image data, where the spec expects it.
        val exif = chunks.filter { it.first == "EXIF" }
        val ordered = chunks.filter { it.first != "EXIF" } + exif

        val body = ByteArrayOutputStream(n)
        for ((fourcc, data) in ordered) {
            body.write(fourcc.toByteArray(Charsets.US_ASCII))
            writeU32le(body, data.size)
            body.write(data)
            if (data.size and 1 == 1) body.write(0)
        }
        val out = ByteArrayOutputStream(body.size() + 12)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeU32le(out, body.size() + 4)
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        body.writeTo(out)
        return StripResult(ImageFormat.WEBP, out.toByteArray(), removed, keptOrientation)
    }

    // ---------------------------------------------------------------- TIFF

    /** Reads the Orientation tag (0x0112) from IFD0 of a TIFF/EXIF block. Returns 1 when absent. */
    fun readTiffOrientation(d: ByteArray, start: Int, length: Int): Int {
        if (length < 8 || start < 0 || start + length > d.size) return 1
        val le = when (ascii(d, start, 2)) {
            "II" -> true
            "MM" -> false
            else -> return 1
        }
        fun r16(off: Int): Int? = if (off < 0 || off + 2 > length) null else {
            val a = u8(d, start + off); val b = u8(d, start + off + 1)
            if (le) a or (b shl 8) else (a shl 8) or b
        }
        fun r32(off: Int): Long? = if (off < 0 || off + 4 > length) null else {
            val b0 = u8(d, start + off).toLong(); val b1 = u8(d, start + off + 1).toLong()
            val b2 = u8(d, start + off + 2).toLong(); val b3 = u8(d, start + off + 3).toLong()
            if (le) b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24) else (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        }
        if (r16(2) != 42) return 1
        val ifd = r32(4)?.toInt() ?: return 1
        val count = r16(ifd) ?: return 1
        for (i in 0 until count) {
            val e = ifd + 2 + i * 12
            val tag = r16(e) ?: return 1
            if (tag == 0x0112) {
                val type = r16(e + 2) ?: return 1
                return if (type == 3) (r16(e + 8) ?: 1) else 1
            }
        }
        return 1
    }

    /** Big-endian TIFF with one IFD holding only Orientation. */
    fun minimalOrientationTiff(orientation: Int): ByteArray = byteArrayOf(
        0x4D, 0x4D, 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08, // "MM", 42, IFD0 at 8
        0x00, 0x01,                                     // 1 entry
        0x01, 0x12, 0x00, 0x03, 0x00, 0x00, 0x00, 0x01, // tag 0x0112, SHORT, count 1
        0x00, orientation.toByte(), 0x00, 0x00,         // value
        0x00, 0x00, 0x00, 0x00,                         // no next IFD
    )

    // ------------------------------------------------------------- helpers

    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val EXIF_ID = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1)
    private val JFIF_ID = "JFIF\u0000".toByteArray(Charsets.ISO_8859_1)
    private val JFXX_ID = "JFXX\u0000".toByteArray(Charsets.ISO_8859_1)
    private val XMP_ID = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1)
    private val XMP_EXT_ID = "http://ns.adobe.com/xmp/extension/\u0000".toByteArray(Charsets.ISO_8859_1)
    private val ICC_ID = "ICC_PROFILE\u0000".toByteArray(Charsets.ISO_8859_1)
    private val MPF_ID = "MPF\u0000".toByteArray(Charsets.ISO_8859_1)
    private val ADOBE_ID = "Adobe".toByteArray(Charsets.ISO_8859_1)
    private val PNG_XMP_KEY = "XML:com.adobe.xmp\u0000".toByteArray(Charsets.ISO_8859_1)

    private fun u8(d: ByteArray, i: Int) = d[i].toInt() and 0xFF
    private fun u16be(d: ByteArray, i: Int) = (u8(d, i) shl 8) or u8(d, i + 1)
    private fun u32be(d: ByteArray, i: Int) =
        (u8(d, i) shl 24) or (u8(d, i + 1) shl 16) or (u8(d, i + 2) shl 8) or u8(d, i + 3)
    private fun u32le(d: ByteArray, i: Int) =
        u8(d, i) or (u8(d, i + 1) shl 8) or (u8(d, i + 2) shl 16) or (u8(d, i + 3) shl 24)
    private fun ascii(d: ByteArray, i: Int, len: Int) = String(d, i, len, Charsets.ISO_8859_1)

    private fun startsWith(d: ByteArray, start: Int, avail: Int, prefix: ByteArray): Boolean {
        if (avail < prefix.size || start + prefix.size > d.size) return false
        for (k in prefix.indices) if (d[start + k] != prefix[k]) return false
        return true
    }

    private fun writeU32be(out: ByteArrayOutputStream, v: Int) {
        out.write(v ushr 24); out.write((v ushr 16) and 0xFF); out.write((v ushr 8) and 0xFF); out.write(v and 0xFF)
    }

    private fun writeU32le(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF); out.write((v ushr 8) and 0xFF); out.write((v ushr 16) and 0xFF); out.write(v ushr 24)
    }
}

enum class ImageFormat(val label: String, val extension: String, val mimeType: String) {
    JPEG("JPEG", "jpg", "image/jpeg"),
    PNG("PNG", "png", "image/png"),
    WEBP("WebP", "webp", "image/webp"),
    UNKNOWN("Other", "jpg", "image/jpeg"),
}

enum class BlockKind(val label: String) {
    EXIF("EXIF"),
    XMP("XMP"),
    IPTC("IPTC / Photoshop"),
    COMMENT("Comments"),
    TEXT("Text chunks"),
    TIMESTAMP("Timestamp"),
    EXTRA_IMAGES("Thumbnails & extra images"),
    TRAILER("Hidden trailing data"),
    OTHER("Other app data"),
}

data class RemovedBlock(val kind: BlockKind, val bytes: Int)

class StripResult(
    val format: ImageFormat,
    val data: ByteArray,
    val removed: List<RemovedBlock>,
    /** Orientation value written back (2..8), or null if none was kept. */
    val keptOrientation: Int?,
) {
    val removedBytes: Int get() = removed.sumOf { it.bytes }
    val removedKinds: Set<BlockKind> get() = removed.mapTo(linkedSetOf()) { it.kind }
}

class UnsupportedFormatException(val format: ImageFormat) : Exception("Unsupported format: ${format.label}")
class CorruptImageException(message: String) : Exception(message)
