package app.metastripper.data

import androidx.exifinterface.media.ExifInterface
import app.metastripper.core.BlockKind
import app.metastripper.core.MetadataStripper
import app.metastripper.core.RemovedBlock
import java.io.ByteArrayInputStream
import java.util.Locale
import kotlin.math.roundToInt

/** Builds the human-readable "what's inside this photo" report. */
object MetadataReader {

    fun analyze(bytes: ByteArray): Analysis {
        val format = MetadataStripper.detectFormat(bytes)
        var mode = CleanMode.LOSSLESS
        var removed: List<RemovedBlock> = emptyList()
        try {
            removed = MetadataStripper.strip(bytes, keepOrientation = false).removed
        } catch (e: Exception) {
            mode = CleanMode.REENCODE
        }
        val exif = try {
            ExifInterface(ByteArrayInputStream(bytes))
        } catch (e: Exception) {
            null
        }

        val groups = mutableListOf<MetaGroup>()
        group(groups, MetaCategory.LOCATION, locationEntries(exif, bytes))
        group(groups, MetaCategory.DEVICE, deviceEntries(exif))
        group(groups, MetaCategory.TIME, timeEntries(exif))
        group(groups, MetaCategory.AUTHOR, authorEntries(exif))
        group(groups, MetaCategory.HIDDEN, hiddenEntries(exif, removed))

        return Analysis(
            format = format,
            mode = mode,
            groups = groups,
            removedBytes = removed.sumOf { it.bytes },
        )
    }

    private fun group(target: MutableList<MetaGroup>, category: MetaCategory, entries: List<Pair<String, String>>) {
        if (entries.isNotEmpty()) target += MetaGroup(category, entries)
    }

    private fun ExifInterface.text(tag: String): String? =
        getAttribute(tag)?.trim()?.trimEnd('\u0000')?.takeIf { it.isNotBlank() }

    private fun locationEntries(exif: ExifInterface?, bytes: ByteArray): List<Pair<String, String>> = buildList {
        if (exif != null) {
            exif.latLong?.let { (lat, lon) ->
                add("Coordinates" to String.format(Locale.US, "%.5f, %.5f", lat, lon))
            }
            if (exif.text(ExifInterface.TAG_GPS_ALTITUDE) != null) {
                add("Altitude" to "${exif.getAltitude(0.0).roundToInt()} m")
            }
            exif.text(ExifInterface.TAG_GPS_DATESTAMP)?.let { add("GPS date" to prettyDate(it)) }
            if (isEmpty() && exif.text(ExifInterface.TAG_GPS_LATITUDE) != null) add("GPS data" to "Present")
        }
        if (isEmpty() && containsAscii(bytes, "GPSLatitude")) add("GPS in XMP" to "Present")
    }

    private fun deviceEntries(exif: ExifInterface?): List<Pair<String, String>> = buildList {
        exif ?: return@buildList
        val make = exif.text(ExifInterface.TAG_MAKE)
        val model = exif.text(ExifInterface.TAG_MODEL)
        val camera = when {
            make != null && model != null && model.startsWith(make, ignoreCase = true) -> model
            else -> listOfNotNull(make, model).joinToString(" ")
        }
        if (camera.isNotBlank()) add("Camera" to camera)
        val lens = listOfNotNull(exif.text(ExifInterface.TAG_LENS_MAKE), exif.text(ExifInterface.TAG_LENS_MODEL))
            .distinct().joinToString(" ")
        if (lens.isNotBlank()) add("Lens" to lens)
        exif.text(ExifInterface.TAG_BODY_SERIAL_NUMBER)?.let { add("Serial number" to it) }
        exif.text(ExifInterface.TAG_LENS_SERIAL_NUMBER)?.let { add("Lens serial" to it) }

        val shot = buildList {
            exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }
                ?.let { add(String.format(Locale.US, "f/%.1f", it)) }
            exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 }?.let {
                add(if (it < 1.0) "1/${(1.0 / it).roundToInt()} s" else String.format(Locale.US, "%.1f s", it))
            }
            exif.text(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { add("ISO $it") }
            exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0).takeIf { it > 0 }
                ?.let { add(String.format(Locale.US, "%.1f mm", it)) }
        }
        if (shot.isNotEmpty()) add("Settings" to shot.joinToString(" · "))
    }

    private fun timeEntries(exif: ExifInterface?): List<Pair<String, String>> = buildList {
        exif ?: return@buildList
        exif.text(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { add("Taken" to prettyDate(it)) }
        exif.text(ExifInterface.TAG_DATETIME_DIGITIZED)?.let { d ->
            if (none { it.second == prettyDate(d) }) add("Digitized" to prettyDate(d))
        }
        exif.text(ExifInterface.TAG_DATETIME)?.let { d ->
            if (none { it.second == prettyDate(d) }) add("Modified" to prettyDate(d))
        }
        exif.text(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)?.let { add("Time zone" to "UTC$it") }
    }

    private fun authorEntries(exif: ExifInterface?): List<Pair<String, String>> = buildList {
        exif ?: return@buildList
        exif.text(ExifInterface.TAG_ARTIST)?.let { add("Artist" to it) }
        exif.text(ExifInterface.TAG_CAMERA_OWNER_NAME)?.let { add("Owner" to it) }
        exif.text(ExifInterface.TAG_COPYRIGHT)?.let { add("Copyright" to it) }
        exif.text(ExifInterface.TAG_SOFTWARE)?.let { add("Software" to it) }
        exif.text(ExifInterface.TAG_IMAGE_DESCRIPTION)?.let { add("Description" to it) }
        exif.text(ExifInterface.TAG_USER_COMMENT)?.let { add("Comment" to it) }
        exif.text(ExifInterface.TAG_IMAGE_UNIQUE_ID)?.let { add("Unique ID" to it) }
    }

    private fun hiddenEntries(exif: ExifInterface?, removed: List<RemovedBlock>): List<Pair<String, String>> = buildList {
        removed.groupBy { it.kind }.forEach { (kind, blocks) ->
            add(kind.label to formatBytes(blocks.sumOf { it.bytes }.toLong()))
        }
        if (exif?.hasThumbnail() == true && removed.any { it.kind == BlockKind.EXIF }) {
            add("Embedded thumbnail" to "Yes")
        }
    }

    private fun prettyDate(raw: String): String {
        // EXIF dates look like "2024:05:17 14:03:22"
        val m = Regex("""^(\d{4}):(\d{2}):(\d{2})(?:\s+(\d{2}):(\d{2}))?""").find(raw) ?: return raw
        val (y, mo, d, h, mi) = m.destructured
        return if (h.isNotEmpty()) "$y-$mo-$d $h:$mi" else "$y-$mo-$d"
    }

    private fun containsAscii(bytes: ByteArray, needle: String): Boolean {
        val n = needle.toByteArray(Charsets.US_ASCII)
        if (n.isEmpty() || bytes.size < n.size) return false
        val first = n[0]
        outer@ for (i in 0..bytes.size - n.size) {
            if (bytes[i] != first) continue
            for (k in 1 until n.size) if (bytes[i + k] != n[k]) continue@outer
            return true
        }
        return false
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
}
