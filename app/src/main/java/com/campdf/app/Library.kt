package com.campdf.app

import java.io.File

/** v3.13 a folder the user made (documents are not moved on disk; the folder is a label kept in [Library]). */
data class Folder(val id: String, val name: String, val color: Int, val icon: Int)

/**
 * v3.13 folders and pins for the documents, kept in one small text file next to them (docs/.library).
 * The PDFs stay where they are, so moving a document to a folder is instant and nothing else (backup, export,
 * share, viewer) has to change. Plain Kotlin, no JSON library: one line per folder / document, tab-separated.
 * Tested on the PC (tools/jvmtest/LibraryTest.kt).
 */
class Library(private val file: File) {

    private class Meta(var folder: String?, var pinned: Boolean)

    private val folderList = ArrayList<Folder>()
    private val meta = HashMap<String, Meta>()

    init { load() }

    val folders: List<Folder> get() = folderList.toList()

    fun folder(id: String?): Folder? = if (id == null) null else folderList.firstOrNull { it.id == id }
    fun folderOf(docFile: String): String? = meta[docFile]?.folder?.takeIf { id -> folderList.any { it.id == id } }
    fun isPinned(docFile: String): Boolean = meta[docFile]?.pinned == true

    @Synchronized
    fun addFolder(name: String, color: Int, icon: Int): Folder {
        val f = Folder(newId(), clean(name), color, icon)
        folderList.add(f)
        save()
        return f
    }

    @Synchronized
    fun editFolder(id: String, name: String, color: Int, icon: Int) {
        val i = folderList.indexOfFirst { it.id == id }
        if (i < 0) return
        folderList[i] = Folder(id, clean(name), color, icon)
        save()
    }

    /** Removes the folder; its documents become "Unsorted" (the caller deletes them first when asked to). */
    @Synchronized
    fun deleteFolder(id: String) {
        folderList.removeAll { it.id == id }
        meta.values.forEach { if (it.folder == id) it.folder = null }
        tidy()
        save()
    }

    @Synchronized
    fun setFolder(docFiles: Collection<String>, id: String?) {
        for (n in docFiles) meta.getOrPut(n) { Meta(null, false) }.folder = id
        tidy()
        save()
    }

    @Synchronized
    fun setPinned(docFiles: Collection<String>, pinned: Boolean) {
        for (n in docFiles) meta.getOrPut(n) { Meta(null, false) }.pinned = pinned
        tidy()
        save()
    }

    /** Keeps the folder / pin when a document file is renamed. */
    @Synchronized
    fun rename(oldName: String, newName: String) {
        if (oldName == newName) return
        val m = meta.remove(oldName) ?: return
        meta[newName] = m
        save()
    }

    /** Forgets a document (deleted / moved to the bin). Returns its folder id and pin, for a later restore. */
    @Synchronized
    fun forget(docFile: String): Pair<String?, Boolean> {
        val m = meta.remove(docFile) ?: return null to false
        save()
        return m.folder to m.pinned
    }

    /** Puts a restored document back with its old folder (if the folder still exists) and pin. */
    @Synchronized
    fun restore(docFile: String, folder: String?, pinned: Boolean) {
        meta[docFile] = Meta(folder?.takeIf { id -> folderList.any { it.id == id } }, pinned)
        tidy()
        save()
    }

    /** Drops entries of files that no longer exist (called with the current document names). */
    @Synchronized
    fun prune(existing: Set<String>) {
        if (meta.keys.removeAll { it !in existing }) save()
    }

    private fun tidy() { meta.values.removeAll { it.folder == null && !it.pinned } }

    private var idSeq = 0
    private fun newId(): String {
        var id: String
        do { id = "f" + java.lang.Long.toString(System.currentTimeMillis(), 36) + (idSeq++) } while (folderList.any { it.id == id })
        return id
    }

    private fun clean(s: String) = s.replace(Regex("[\\t\\r\\n]"), " ").trim().take(30).ifEmpty { "Folder" }

    private fun load() {
        val lines = runCatching { file.readLines(Charsets.UTF_8) }.getOrNull() ?: return
        for (line in lines) {
            val p = line.split('\t')
            when (p.getOrNull(0)) {
                "F" -> if (p.size >= 5) folderList.add(Folder(p[1], p[4], p[2].toIntOrNull() ?: 0, p[3].toIntOrNull() ?: 0))
                "D" -> if (p.size >= 4) meta[p[1]] = Meta(p[2].takeIf { it != "-" }, p[3] == "1")
            }
        }
    }

    private fun save() {
        val sb = StringBuilder("CamPDF-library\t1\n")
        for (f in folderList) sb.append("F\t").append(f.id).append('\t').append(f.color).append('\t').append(f.icon).append('\t').append(f.name).append('\n')
        for ((n, m) in meta) sb.append("D\t").append(n).append('\t').append(m.folder ?: "-").append('\t').append(if (m.pinned) "1" else "0").append('\n')
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(sb.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }
}

/** A document in the recycle bin. */
data class TrashItem(
    val file: File,
    val name: String,
    val pages: Int,
    val size: Long,
    val deletedAt: Long,
    val folder: String?,
    val pinned: Boolean,
    val thumb: File?
)

/**
 * v3.13 recycle bin: deleted documents (PDF + its .pages / .jpg sidecars) are moved to [dir] and kept for
 * [KEEP_DAYS] days, so a document deleted by mistake can be brought back. A small "<name>.pdf.deleted" file
 * remembers when it was deleted and its folder. Plain Kotlin (tools/jvmtest/LibraryTest.kt).
 */
class Trash(val dir: File) {

    init { dir.mkdirs() }

    fun moveIn(docsDir: File, doc: File, folder: String?, pinned: Boolean, now: Long = System.currentTimeMillis()): Boolean {
        if (!doc.exists()) return false
        val dest = unique(dir, doc.name)
        if (!doc.renameTo(dest)) return false
        File(docsDir, doc.name + ".pages").renameTo(File(dir, dest.name + ".pages"))
        File(docsDir, doc.name + ".jpg").renameTo(File(dir, dest.name + ".jpg"))
        File(dir, dest.name + ".deleted").writeText("$now\t${folder ?: "-"}\t${if (pinned) 1 else 0}")
        return true
    }

    fun list(): List<TrashItem> {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".pdf") } ?: return emptyList()
        return files.map { f ->
            val info = File(dir, f.name + ".deleted").takeIf { it.exists() }?.readText()?.split('\t')
            TrashItem(
                f, f.nameWithoutExtension,
                File(dir, f.name + ".pages").takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: 0,
                f.length(),
                info?.getOrNull(0)?.toLongOrNull() ?: f.lastModified(),
                info?.getOrNull(1)?.takeIf { it != "-" },
                info?.getOrNull(2) == "1",
                File(dir, f.name + ".jpg").takeIf { it.exists() }
            )
        }.sortedByDescending { it.deletedAt }
    }

    /** Moves the document back into [docsDir] (a new name if one with that name exists); returns the file. */
    fun restore(item: TrashItem, docsDir: File): File? {
        val dest = unique(docsDir, item.file.name)
        if (!item.file.renameTo(dest)) return null
        File(dir, item.file.name + ".pages").renameTo(File(docsDir, dest.name + ".pages"))
        File(dir, item.file.name + ".jpg").renameTo(File(docsDir, dest.name + ".jpg"))
        File(dir, item.file.name + ".deleted").delete()
        return dest
    }

    fun deleteForever(item: TrashItem) {
        for (s in listOf("", ".pages", ".jpg", ".deleted")) File(dir, item.file.name + s).delete()
    }

    fun empty() = list().forEach { deleteForever(it) }

    /** Deletes what has been in the bin longer than [KEEP_DAYS]. */
    fun purge(now: Long = System.currentTimeMillis()) {
        val limit = now - KEEP_DAYS * DAY
        list().filter { it.deletedAt < limit }.forEach { deleteForever(it) }
    }

    fun daysLeft(item: TrashItem, now: Long = System.currentTimeMillis()): Int =
        (KEEP_DAYS - ((now - item.deletedAt) / DAY).toInt()).coerceIn(0, KEEP_DAYS)

    companion object {
        const val KEEP_DAYS = 30
        const val DAY = 24L * 60 * 60 * 1000

        /** "<name>.pdf", or "<name> (2).pdf", "<name> (3).pdf"... whichever is free in [dir]. */
        fun unique(dir: File, fileName: String): File {
            var f = File(dir, fileName)
            if (!f.exists()) return f
            val base = fileName.removeSuffix(".pdf")
            var i = 2
            while (f.exists()) { f = File(dir, "$base ($i).pdf"); i++ }
            return f
        }
    }
}

/** v3.13 a ZIP of several PDFs (java.util.zip, no library). PDFs are already compressed, so they are stored. */
object Zipper {
    /** [entries] = (name inside the ZIP, file); equal names get " (2)", " (3)"... */
    fun zip(out: File, entries: List<Pair<String, File>>) {
        val used = HashSet<String>()
        java.util.zip.ZipOutputStream(out.outputStream().buffered()).use { z ->
            z.setLevel(java.util.zip.Deflater.BEST_SPEED)
            for ((name0, f) in entries) {
                var name = name0
                val base = name0.removeSuffix(".pdf")
                var i = 2
                while (!used.add(name.lowercase())) { name = "$base ($i).pdf"; i++ }
                z.putNextEntry(java.util.zip.ZipEntry(name).apply { time = f.lastModified() })
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
    }
}
