package org.openekg.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backs up and restores everything on-device: recordings (ECG + audio + meta), the health
 * profile and measurement log, and app settings — as a single portable zip. Separate from the
 * share/export flow so a backup round-trips exactly, including the raw audio.
 */
class BackupManager(private val context: Context) {
    private val recordingsDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "recordings")
    private val healthDir = File(context.filesDir, "health")
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun backup(out: OutputStream) {
        ZipOutputStream(out).use { zos ->
            addTree(zos, recordingsDir, "recordings")
            addTree(zos, healthDir, "health")
            zos.putNextEntry(ZipEntry("settings.json"))
            zos.write(settingsJson().toByteArray())
            zos.closeEntry()
        }
    }

    /** Extracts a backup zip over the current data. Returns the number of files written. */
    fun restore(input: InputStream): Int {
        var n = 0
        ZipInputStream(input).use { zis ->
            var e: ZipEntry? = zis.nextEntry
            while (e != null) {
                val name = e.name
                when {
                    e.isDirectory -> {}
                    name == "settings.json" -> applySettings(String(zis.readBytes()))
                    name.startsWith("recordings/") -> { writeFile(File(recordingsDir, name.removePrefix("recordings/")), zis); n++ }
                    name.startsWith("health/") -> { writeFile(File(healthDir, name.removePrefix("health/")), zis); n++ }
                }
                zis.closeEntry()
                e = zis.nextEntry
            }
        }
        return n
    }

    private fun addTree(zos: ZipOutputStream, dir: File, prefix: String) {
        if (!dir.isDirectory) return
        dir.walkTopDown().filter { it.isFile }.forEach { f ->
            zos.putNextEntry(ZipEntry("$prefix/${f.relativeTo(dir).path}"))
            f.inputStream().use { it.copyTo(zos) }
            zos.closeEntry()
        }
    }

    private fun writeFile(dest: File, input: InputStream) {
        dest.parentFile?.mkdirs()
        dest.outputStream().use { input.copyTo(it) }
    }

    /** Preferences serialised with a type tag so they restore with the correct type. */
    private fun settingsJson(): String {
        val o = JSONObject()
        prefs.all.forEach { (k, v) ->
            val (t, value) = when (v) {
                is Boolean -> "b" to v
                is Int -> "i" to v
                is Long -> "l" to v
                is Float -> "f" to v.toDouble()
                is String -> "s" to v
                else -> return@forEach
            }
            o.put(k, JSONObject().put("t", t).put("v", value))
        }
        return o.toString()
    }

    private fun applySettings(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        prefs.edit {
            o.keys().forEach { k ->
                val e = o.getJSONObject(k)
                when (e.getString("t")) {
                    "b" -> putBoolean(k, e.getBoolean("v"))
                    "i" -> putInt(k, e.getInt("v"))
                    "l" -> putLong(k, e.getLong("v"))
                    "f" -> putFloat(k, e.getDouble("v").toFloat())
                    "s" -> putString(k, e.getString("v"))
                }
            }
        }
    }
}
