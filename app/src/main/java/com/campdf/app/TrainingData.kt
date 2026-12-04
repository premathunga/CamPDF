package com.campdf.app

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot

/**
 * v3.21 developer "training data" collection (off by default, hidden until the version line in Settings is tapped
 * 7 times). When the user has to move the crop corners noticeably - the automatic crop was wrong - the original
 * photo and the corrected corners are kept in the app's private folder:
 *     filesDir/training/<name>.jpg  +  filesDir/training/labels/<name>.json
 * in exactly the layout of tools/ml (tune/ + tune/labels/, "quad" in photo pixels, TL TR BR BL), so the exported ZIP
 * is unpacked into tune/ and is ready for training. Nothing leaves the phone unless the user exports it.
 */
object TrainingData {
    /** A correction smaller than this (largest corner move, % of the photo diagonal) is not worth keeping. */
    const val MIN_ERR = 1.5f
    const val MAX_ITEMS = 400

    private fun dir(ctx: Context) = File(ctx.filesDir, "training")
    private fun labels(ctx: Context) = File(dir(ctx), "labels")

    fun count(ctx: Context): Int = labels(ctx).listFiles { f -> f.name.endsWith(".json") }?.size ?: 0

    /** Photo size after EXIF rotation (the corners are relative to the upright photo, as in the crop screen). */
    private fun uprightSize(path: String): Pair<Int, Int>? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        val rot = runCatching {
            when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_ROTATE_270,
                ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_TRANSVERSE -> true
                else -> false
            }
        }.getOrDefault(false)
        return if (rot) Pair(o.outHeight, o.outWidth) else Pair(o.outWidth, o.outHeight)
    }

    /**
     * Keeps [rawPath] with the user's corners [final] (normalized TL,TR,BR,BL) when they differ from the automatic
     * ones [auto] by at least [MIN_ERR] % of the diagonal, or when automatic detection found nothing (auto = null).
     * Returns true when something was saved.
     */
    fun record(ctx: Context, rawPath: String, auto: FloatArray?, final: FloatArray): Boolean {
        if (final.size != 8 || count(ctx) >= MAX_ITEMS) return false
        val (w, h) = uprightSize(rawPath) ?: return false
        val diag = hypot(w.toFloat(), h.toFloat())
        val err = if (auto == null || auto.size != 8) 100f
        else (0 until 4).maxOf { i -> hypot((auto[2 * i] - final[2 * i]) * w, (auto[2 * i + 1] - final[2 * i + 1]) * h) } / diag * 100f
        if (err < MIN_ERR) return false
        val src = File(rawPath)
        if (!src.isFile) return false
        labels(ctx).mkdirs()
        val name = "app_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + "_" + (100..999).random()
        src.copyTo(File(dir(ctx), "$name.jpg"), overwrite = true)
        fun quad(c: FloatArray) = JSONArray().apply {
            for (i in 0 until 4) put(JSONArray().put((c[2 * i] * w).toDouble()).put((c[2 * i + 1] * h).toDouble()))
        }
        val j = JSONObject()
            .put("quad", quad(final))
            .put("err", err.toDouble())
            .put("source", "campdf")
            .put("saved", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
        if (auto != null && auto.size == 8) j.put("auto", quad(auto))
        File(labels(ctx), "$name.json").writeText(j.toString())
        return true
    }

    /** Writes every kept photo + label into a ZIP at [uri] (photo.jpg, labels/photo.json). Returns the number of photos. */
    fun exportZip(ctx: Context, uri: Uri): Int {
        val jsons = labels(ctx).listFiles { f -> f.name.endsWith(".json") }?.sortedBy { it.name } ?: return 0
        var n = 0
        ctx.contentResolver.openOutputStream(uri)!!.use { os ->
            java.util.zip.ZipOutputStream(os.buffered()).use { z ->
                for (lj in jsons) {
                    val img = File(dir(ctx), lj.nameWithoutExtension + ".jpg")
                    if (!img.isFile) continue
                    z.putNextEntry(java.util.zip.ZipEntry(img.name)); img.inputStream().use { it.copyTo(z) }; z.closeEntry()
                    z.putNextEntry(java.util.zip.ZipEntry("labels/" + lj.name)); lj.inputStream().use { it.copyTo(z) }; z.closeEntry()
                    n++
                }
            }
        }
        return n
    }

    fun clear(ctx: Context) { dir(ctx).deleteRecursively() }
}
