package dev.spinshot.export

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

private const val FOLDER = "SpinShot"
private const val MP4 = "video/mp4"

/** Copies a finished MP4 into Movies/SpinShot so that gallery apps list it. */
object GalleryPublisher {

    fun publish(context: Context, video: File, baseName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            publishScoped(context, video, "$baseName.mp4")
        } else {
            publishLegacy(context, video, baseName)
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun publishScoped(context: Context, video: File, name: String) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, MP4)
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$FOLDER")
            // Hidden from other apps until the copy is complete.
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("MediaStore insert failed")
        try {
            val stream = resolver.openOutputStream(uri) ?: throw IOException("Cannot open $uri")
            stream.use { out -> video.inputStream().use { it.copyTo(out) } }
            val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            if (resolver.update(uri, done, null, null) != 1) throw IOException("Cannot publish $uri")
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    /** Android 8 and 9: needs WRITE_EXTERNAL_STORAGE, requested by the caller. */
    @Suppress("DEPRECATION")
    private fun publishLegacy(context: Context, video: File, baseName: String) {
        val movies = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
        val folder = File(movies, FOLDER)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Cannot create $folder")
        var target = File(folder, "$baseName.mp4")
        var copy = 1
        while (target.exists()) target = File(folder, "$baseName (${copy++}).mp4")
        try {
            video.copyTo(target)
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(MP4), null)
    }
}
