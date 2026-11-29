package app.metastripper.data

import android.net.Uri
import app.metastripper.core.ImageFormat
import java.io.File

enum class MetaCategory(val label: String) {
    LOCATION("Location"),
    DEVICE("Device"),
    TIME("Date & time"),
    AUTHOR("Author & software"),
    HIDDEN("Hidden data blocks"),
}

data class MetaGroup(val category: MetaCategory, val entries: List<Pair<String, String>>)

enum class CleanMode {
    /** Metadata blocks are cut out; image data is untouched. */
    LOSSLESS,

    /** Format can't be edited safely (e.g. HEIC): decoded and saved as a high-quality JPEG. */
    REENCODE,
}

data class Analysis(
    val format: ImageFormat,
    val mode: CleanMode,
    val groups: List<MetaGroup>,
    val removedBytes: Int,
    val error: String? = null,
) {
    val hasLocation: Boolean get() = groups.any { it.category == MetaCategory.LOCATION }
    val hasMetadata: Boolean get() = groups.isNotEmpty()
    fun has(category: MetaCategory): Boolean = groups.any { it.category == category }

    companion object {
        fun failed(message: String) = Analysis(ImageFormat.UNKNOWN, CleanMode.LOSSLESS, emptyList(), 0, message)
    }
}

data class PhotoItem(
    val id: Long,
    val uri: Uri,
    val name: String = "",
    val sizeBytes: Long = 0,
    /** Null while the photo is still being scanned. */
    val analysis: Analysis? = null,
)

data class CleanResult(
    val item: PhotoItem,
    val file: File? = null,
    val outputName: String = "",
    val mimeType: String = "image/jpeg",
    val removedBytes: Int = 0,
    val reencoded: Boolean = false,
    val keptOrientation: Boolean = false,
    val verified: Boolean = false,
    val error: String? = null,
    val savedUri: Uri? = null,
    val saveError: String? = null,
) {
    val ok: Boolean get() = file != null && error == null
}
