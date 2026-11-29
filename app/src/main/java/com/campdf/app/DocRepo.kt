package com.campdf.app

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Documents live in the app's private storage: filesDir/docs/<name>.pdf (+ .pages and .jpg sidecars). */
class DocRepo(private val ctx: Context) {
    val dir: File = File(ctx.filesDir, "docs").apply { mkdirs() }
    val signatureFile = File(ctx.filesDir, "signature.png")
    /** v3.13 folders + pins (docs/.library) and the 30-day recycle bin (filesDir/trash). */
    val library = Library(File(dir, ".library"))
    val trash = Trash(File(ctx.filesDir, "trash"))

    fun list(): List<DocItem> {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".pdf") } ?: return emptyList()
        return files.map { f ->
            val pages = File(dir, f.name + ".pages").takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: 0
            val thumb = File(dir, f.name + ".jpg").takeIf { it.exists() }
            DocItem(f, f.nameWithoutExtension, pages, f.length(), f.lastModified(), thumb,
                library.folderOf(f.name), library.isPinned(f.name))
        }.sortedByDescending { it.modified }
    }

    fun sanitize(name: String): String {
        val s = name.replace(Regex("[\\\\/:*?\"<>|]"), "").trim().take(80)
        return if (s.isEmpty()) "Scan" else s
    }

    /**
     * v3.13.1 default name "CamPDF 2026-11-29 14.05" (or "CamPDF NIC 2026-11-29 14.05"): the app's name tells the
     * person who receives the file where it was made; year-month-day keeps files in date order when sorted by name.
     * (':' is not allowed in file names, so the time uses '.')
     */
    fun defaultName(kind: String? = null): String =
        "CamPDF " + (if (kind != null) "$kind " else "") + SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date())

    fun newFile(name: String): File {
        val base = sanitize(name)
        var f = File(dir, "$base.pdf")
        var i = 2
        while (f.exists()) {
            f = File(dir, "$base ($i).pdf")
            i++
        }
        return f
    }

    fun writeMeta(file: File, pages: Int, thumb: Bitmap?) {
        File(dir, file.name + ".pages").writeText(pages.toString())
        if (thumb != null) {
            Imaging.saveJpeg(thumb, File(dir, file.name + ".jpg"), 80)
            thumb.recycle()
        }
    }

    fun rename(file: File, newName: String): File {
        val s = sanitize(newName)
        val target = File(dir, "$s.pdf")
        if (target.absolutePath == file.absolutePath) return file
        val dest = if (target.exists()) newFile(s) else target
        if (!file.renameTo(dest)) return file
        File(dir, file.name + ".pages").renameTo(File(dir, dest.name + ".pages"))
        File(dir, file.name + ".jpg").renameTo(File(dir, dest.name + ".jpg"))
        library.rename(file.name, dest.name)
        return dest
    }

    /** Deletes for good (no recycle bin). */
    fun delete(file: File) {
        file.delete()
        File(dir, file.name + ".pages").delete()
        File(dir, file.name + ".jpg").delete()
        library.forget(file.name)
    }

    /** v3.13: "Delete" from the lists moves the document to the recycle bin (kept 30 days). */
    fun moveToBin(file: File) {
        val (folder, pinned) = library.forget(file.name)
        if (!trash.moveIn(dir, file, folder, pinned)) delete(file)
    }

    fun restore(item: TrashItem): File? {
        val f = trash.restore(item, dir) ?: return null
        library.restore(f.name, item.folder, item.pinned)
        return f
    }

    fun uri(file: File): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)
}
