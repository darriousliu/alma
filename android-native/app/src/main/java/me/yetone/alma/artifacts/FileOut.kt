package me.yetone.alma.artifacts

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException

/**
 * The ways a file opened here leaves for the phone: into Downloads, into an
 * app that reads its kind, or through the share sheet. The viewer had the
 * share sheet alone, which an e-book reader isn't in, and nothing at all for
 * a text longer than the preview (GitHub: #1737).
 */
internal object FileOut {
    /** What the file's own extension says it is, "" where the phone knows none. */
    private fun known(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(FileKind.pathExtension(name).lowercase()).orEmpty()

    /** The type it opens as: a log or a config is text, whatever it ends in. */
    fun opensAs(known: String, text: Boolean): String =
        known.ifEmpty { if (text) "text/plain" else "application/octet-stream" }

    /** The type it is kept under. Downloads adds ".txt" to a name that
     *  doesn't end like its type, so a name of no known type claims none. */
    fun keptAs(known: String): String = known.ifEmpty { "application/octet-stream" }

    /** Before Android 10 a new download takes a permission Alma doesn't ask for. */
    val canSave: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    fun save(context: Context, file: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val resolver = context.contentResolver
        val uri = resolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.MIME_TYPE, keptAs(known(file.name)))
                put(MediaStore.Downloads.IS_PENDING, 1)
            },
        ) ?: throw IOException("Downloads isn't available.")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("Downloads isn't available.")).use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    fun open(context: Context, file: File, text: Boolean) {
        val uri = fileUri(context, file)
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, opensAs(known(file.name), text))
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(view, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
