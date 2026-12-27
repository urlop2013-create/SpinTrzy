package dev.spinshot.data

import dev.spinshot.core.CaptureMode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.Locale
import java.util.UUID

private const val MANIFEST = "manifest.json"
private const val TEMP_SUFFIX = ".tmp"

data class Capture(
    val id: String,
    val createdAtMillis: Long,
    val mode: CaptureMode,
    val width: Int,
    val height: Int,
    val sweepDegrees: Float,
    val frames: List<File>,
)

/**
 * Layout: root/<id>/{manifest.json, frame_0000.jpg, ...}
 * A recording is written to root/<id>.tmp and renamed when complete, so the gallery
 * never sees half-written captures.
 */
class CaptureRepository(private val root: File) {

    fun newCapture(mode: CaptureMode, now: Long = System.currentTimeMillis()): CaptureWriter {
        val id = "${now}_${UUID.randomUUID().toString().take(8)}"
        val temp = File(root, id + TEMP_SUFFIX)
        if (!temp.mkdirs()) throw IOException("Cannot create $temp")
        return CaptureWriter(temp, File(root, id), mode, now)
    }

    fun list(): List<Capture> = root.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.endsWith(TEMP_SUFFIX) }
        .mapNotNull { read(it) }
        .sortedByDescending { it.createdAtMillis }

    fun get(id: String): Capture? = read(File(root, id))

    fun delete(id: String) {
        File(root, id).deleteRecursively()
    }

    /** Removes leftovers of recordings interrupted by process death. Call only at app start. */
    fun cleanupIncomplete() {
        root.listFiles().orEmpty()
            .filter { it.name.endsWith(TEMP_SUFFIX) }
            .forEach { it.deleteRecursively() }
    }

    private fun read(dir: File): Capture? = runCatching {
        val json = JSONObject(File(dir, MANIFEST).readText())
        val entries = json.getJSONArray("frames")
        val frames = (0 until entries.length())
            .map { File(dir, entries.getJSONObject(it).getString("file")) }
            .filter { it.isFile }
        require(frames.isNotEmpty())
        Capture(
            id = dir.name,
            createdAtMillis = json.getLong("createdAtMillis"),
            mode = CaptureMode.valueOf(json.getString("mode").uppercase(Locale.ROOT)),
            width = json.getInt("width"),
            height = json.getInt("height"),
            sweepDegrees = json.getDouble("sweepDegrees").toFloat(),
            frames = frames,
        )
    }.getOrNull()
}

class CaptureWriter internal constructor(
    private val temp: File,
    private val target: File,
    private val mode: CaptureMode,
    private val createdAtMillis: Long,
) {
    private val entries = JSONArray()
    private var startMs = 0L
    private var width = 0
    private var height = 0

    fun addFrame(
        timeMs: Long,
        yawDegrees: Float,
        frameWidth: Int,
        frameHeight: Int,
        write: (OutputStream) -> Unit,
    ) {
        if (entries.length() == 0) {
            startMs = timeMs
            width = frameWidth
            height = frameHeight
        }
        val name = String.format(Locale.ROOT, "frame_%04d.jpg", entries.length())
        File(temp, name).outputStream().use(write)
        entries.put(
            JSONObject()
                .put("file", name)
                .put("timeMs", timeMs - startMs)
                .put("yawDeg", yawDegrees.toDouble()),
        )
    }

    /** Returns the capture id, or null if there were too few frames to keep. */
    fun finish(sweepDegrees: Float): String? {
        if (entries.length() < 2) {
            abort()
            return null
        }
        val manifest = JSONObject()
            .put("version", 1)
            .put("id", target.name)
            .put("createdAtMillis", createdAtMillis)
            .put("mode", mode.name.lowercase(Locale.ROOT))
            .put("width", width)
            .put("height", height)
            .put("sweepDegrees", sweepDegrees.toDouble())
            .put("frames", entries)
        File(temp, MANIFEST).writeText(manifest.toString(2))
        if (!temp.renameTo(target)) throw IOException("Cannot finalize $target")
        return target.name
    }

    fun abort() {
        temp.deleteRecursively()
    }
}
