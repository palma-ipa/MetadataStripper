package app.metastripper.data

import android.Manifest
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import app.metastripper.core.CorruptImageException
import app.metastripper.core.ImageFormat
import app.metastripper.core.MetadataStripper
import app.metastripper.core.UnsupportedFormatException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

/** All file I/O: reading picked photos, writing cleaned copies, saving and sharing. */
class ImageProcessor(private val context: Context) {

    private val resolver = context.contentResolver
    private val outputRoot: File get() = File(context.cacheDir, "cleaned")

    /** Fills in name, size and the metadata report for a freshly picked photo. */
    fun describe(item: PhotoItem): PhotoItem {
        val (name, size) = queryNameAndSize(item.uri)
        return try {
            val bytes = readBytes(item.uri)
            item.copy(
                name = name,
                sizeBytes = if (size > 0) size else bytes.size.toLong(),
                analysis = MetadataReader.analyze(bytes),
            )
        } catch (e: OutOfMemoryError) {
            item.copy(name = name, sizeBytes = size, analysis = Analysis.failed("File is too large"))
        } catch (e: Exception) {
            item.copy(name = name, sizeBytes = size, analysis = Analysis.failed(e.message ?: "Can't read this file"))
        }
    }

    fun clean(item: PhotoItem, settings: AppSettings): CleanResult {
        return try {
            val name = item.name.ifBlank { queryNameAndSize(item.uri).first }
            val bytes = readBytes(item.uri)

            val output = try {
                val result = MetadataStripper.strip(bytes, settings.keepOrientation)
                Output(result.data, result.format, result.removedBytes, result.keptOrientation != null, false)
            } catch (e: Exception) {
                if (e !is UnsupportedFormatException && e !is CorruptImageException) throw e
                Output(reencodeAsJpeg(bytes), ImageFormat.JPEG, item.analysis?.removedBytes ?: 0, false, true)
            }
            val data = output.data
            val format = output.format

            val outName = outputName(name, format, settings.addSuffix, output.reencoded)
            val dir = File(outputRoot, item.id.toString()).apply { mkdirs() }
            val file = File(dir, outName)
            file.writeBytes(data)

            CleanResult(
                item = item.copy(name = name),
                file = file,
                outputName = outName,
                mimeType = format.mimeType,
                removedBytes = output.removedBytes,
                reencoded = output.reencoded,
                keptOrientation = output.keptOrientation,
                verified = verify(data, settings.keepOrientation),
            )
        } catch (e: OutOfMemoryError) {
            CleanResult(item = item, error = "File is too large to process")
        } catch (e: Exception) {
            CleanResult(item = item, error = e.message ?: "Couldn't clean this photo")
        }
    }

    /**
     * Double-checks the output: running the stripper again must change nothing
     * (so no metadata block is left) and no GPS position may be readable.
     */
    private fun verify(data: ByteArray, keepOrientation: Boolean): Boolean = try {
        val again = MetadataStripper.strip(data, keepOrientation)
        val exif = ExifInterface(ByteArrayInputStream(data))
        again.data.contentEquals(data) &&
            exif.latLong == null &&
            exif.getAttribute(ExifInterface.TAG_MAKE) == null &&
            exif.getAttribute(ExifInterface.TAG_MODEL) == null
    } catch (e: Exception) {
        false
    }

    private fun reencodeAsJpeg(bytes: ByteArray): ByteArray {
        // ImageDecoder applies the original rotation, so the result needs no orientation tag.
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        return try {
            ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    fun saveToGallery(result: CleanResult): CleanResult {
        val file = result.file ?: return result
        if (result.savedUri != null) return result
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Images.Media.MIME_TYPE, result.mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$GALLERY_FOLDER")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values) ?: throw IOException("Gallery refused the file")
            try {
                val out = resolver.openOutputStream(uri) ?: throw IOException("Can't write to gallery")
                out.use { o -> file.inputStream().use { it.copyTo(o) } }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            result.copy(savedUri = uri, saveError = null)
        } catch (e: Exception) {
            result.copy(saveError = e.message ?: "Couldn't save")
        }
    }

    fun shareIntent(results: List<CleanResult>): Intent? {
        val ready = results.filter { it.ok }
        if (ready.isEmpty()) return null
        val authority = "${context.packageName}.files"
        val uris = ArrayList(ready.map { FileProvider.getUriForFile(context, authority, it.file!!) })
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        send.type = ready.map { it.mimeType }.distinct().singleOrNull() ?: "image/*"
        send.clipData = ClipData.newRawUri(null, uris[0]).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, null)
    }

    fun clearCache() {
        outputRoot.deleteRecursively()
    }

    // ------------------------------------------------------------ helpers

    private fun readBytes(uri: Uri): ByteArray {
        val stream = openOriginal(uri) ?: resolver.openInputStream(uri) ?: throw IOException("Can't open file")
        return stream.use { it.readBytes() }
    }

    /**
     * Android hides GPS data from apps unless they ask for the original file.
     * Try that first so the report can show the real location; fall back quietly.
     */
    private fun openOriginal(uri: Uri): InputStream? {
        if (uri.authority != MediaStore.AUTHORITY) return null
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return null
        return try {
            resolver.openInputStream(MediaStore.setRequireOriginal(uri))
        } catch (e: Exception) {
            null
        }
    }

    private fun queryNameAndSize(uri: Uri): Pair<String, Long> {
        var name: String? = null
        var size = 0L
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val si = c.getColumnIndex(OpenableColumns.SIZE)
                        if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                        if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                    }
                }
        } catch (e: Exception) {
            // Some providers don't support queries; fall through to defaults.
        }
        return (name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "photo") to size
    }

    private fun outputName(original: String, format: ImageFormat, addSuffix: Boolean, reencoded: Boolean): String {
        val safe = original.replace(Regex("""[\\/:*?"<>|]"""), "_")
        val dot = safe.lastIndexOf('.')
        val base = (if (dot > 0) safe.substring(0, dot) else safe).ifBlank { "photo" }
        val originalExt = if (dot > 0) safe.substring(dot + 1).lowercase() else ""
        val ext = if (!reencoded && originalExt in format.validExtensions()) originalExt else format.extension
        return "$base${if (addSuffix) "_clean" else ""}.$ext"
    }

    private fun ImageFormat.validExtensions(): Set<String> = when (this) {
        ImageFormat.JPEG -> setOf("jpg", "jpeg")
        ImageFormat.PNG -> setOf("png")
        ImageFormat.WEBP -> setOf("webp")
        ImageFormat.UNKNOWN -> emptySet()
    }

    private class Output(
        val data: ByteArray,
        val format: ImageFormat,
        val removedBytes: Int,
        val keptOrientation: Boolean,
        val reencoded: Boolean,
    )

    companion object {
        const val GALLERY_FOLDER = "Metadata Stripper"
    }
}
