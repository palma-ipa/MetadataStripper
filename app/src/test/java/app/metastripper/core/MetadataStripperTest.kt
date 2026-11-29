package app.metastripper.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetadataStripperTest {

    private fun resource(name: String): ByteArray =
        requireNotNull(javaClass.classLoader?.getResourceAsStream(name)) { "missing $name" }.use { it.readBytes() }

    private fun ByteArray.contains(text: String): Boolean {
        val needle = text.toByteArray(Charsets.US_ASCII)
        return (0..size - needle.size).any { i -> needle.indices.all { this[i + it] == needle[it] } }
    }

    private val leaks = listOf("Xiaomi", "Redmi", "MIUI", "2026:11", "xmpmeta", "secret")

    @Test
    fun jpegRemovesEverythingButKeepsRotation() {
        val result = MetadataStripper.strip(resource("gps_photo.jpg"), keepOrientation = true)
        assertEquals(ImageFormat.JPEG, result.format)
        assertEquals(6, result.keptOrientation)
        assertTrue(BlockKind.EXIF in result.removedKinds)
        assertTrue(BlockKind.XMP in result.removedKinds)
        assertTrue(BlockKind.COMMENT in result.removedKinds)
        assertTrue(BlockKind.TRAILER in result.removedKinds)
        leaks.forEach { assertFalse("leaked $it", result.data.contains(it)) }
        assertTrue("ICC profile must be kept", result.data.contains("ICC_PROFILE"))
    }

    @Test
    fun jpegWithoutRotation() {
        val result = MetadataStripper.strip(resource("gps_photo.jpg"), keepOrientation = false)
        assertNull(result.keptOrientation)
        assertFalse(result.data.contains("Exif"))
    }

    @Test
    fun pngRemovesTextAndExif() {
        val result = MetadataStripper.strip(resource("text_chunks.png"), keepOrientation = true)
        assertEquals(ImageFormat.PNG, result.format)
        assertEquals(8, result.keptOrientation)
        leaks.forEach { assertFalse("leaked $it", result.data.contains(it)) }
        assertFalse(result.data.contains("tEXt"))
    }

    @Test
    fun webpRemovesExifAndXmp() {
        val result = MetadataStripper.strip(resource("exif_xmp.webp"), keepOrientation = false)
        assertEquals(ImageFormat.WEBP, result.format)
        leaks.forEach { assertFalse("leaked $it", result.data.contains(it)) }
        assertFalse(result.data.contains("XMP "))
        assertFalse(result.data.contains("EXIF"))
    }

    @Test
    fun strippingIsIdempotent() {
        for (name in listOf("gps_photo.jpg", "text_chunks.png", "exif_xmp.webp")) {
            val once = MetadataStripper.strip(resource(name), keepOrientation = true).data
            val twice = MetadataStripper.strip(once, keepOrientation = true).data
            assertArrayEquals(name, once, twice)
        }
    }

    @Test(expected = UnsupportedFormatException::class)
    fun unknownFormatIsRejected() {
        MetadataStripper.strip(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12))
    }

    @Test
    fun minimalTiffRoundTrips() {
        val tiff = MetadataStripper.minimalOrientationTiff(3)
        assertEquals(3, MetadataStripper.readTiffOrientation(tiff, 0, tiff.size))
    }
}
