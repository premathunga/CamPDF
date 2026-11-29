// v3.13 folders, pins, recycle bin and ZIP (Library.kt) on the PC:
//   kotlinc app/src/main/java/com/campdf/app/Library.kt tools/jvmtest/LibraryTest.kt -include-runtime -d lib.jar && java -jar lib.jar
import com.campdf.app.Library
import com.campdf.app.Trash
import com.campdf.app.Zipper
import java.io.File

private var fails = 0
private fun check(c: Boolean, what: String) { if (c) println("ok   $what") else { println("FAIL $what"); fails++ } }

fun main() {
    val root = kotlin.io.path.createTempDirectory("lib").toFile()
    val docs = File(root, "docs").apply { mkdirs() }
    fun doc(n: String) = File(docs, "$n.pdf").also { it.writeText("%PDF-$n"); File(docs, "$n.pdf.pages").writeText("2"); File(docs, "$n.pdf.jpg").writeText("j") }
    val a = doc("Letter A"); val b = doc("Bill B"); doc("NIC")

    val libFile = File(docs, ".library")
    var lib = Library(libFile)
    val letters = lib.addFolder("Letters\twith tab", 1, 2)
    val ids = lib.addFolder("ID copies", 5, 3)
    check(letters.name == "Letters with tab", "folder name cleaned")
    lib.setFolder(listOf(a.name, b.name), letters.id)
    lib.setFolder(listOf("NIC.pdf"), ids.id)
    lib.setPinned(listOf(a.name), true)

    lib = Library(libFile) // reload from disk
    check(lib.folders.map { it.name } == listOf("Letters with tab", "ID copies"), "folders survive a reload, in order")
    check(lib.folderOf(a.name) == letters.id && lib.folderOf("NIC.pdf") == ids.id, "document folders survive a reload")
    check(lib.isPinned(a.name) && !lib.isPinned(b.name), "pins survive a reload")

    lib.rename(a.name, "Letter A2.pdf")
    check(lib.folderOf("Letter A2.pdf") == letters.id && lib.isPinned("Letter A2.pdf") && lib.folderOf(a.name) == null, "rename keeps folder and pin")
    lib.editFolder(ids.id, "IDs", 6, 1)
    check(lib.folder(ids.id)?.name == "IDs" && lib.folder(ids.id)?.color == 6, "edit folder")
    lib.deleteFolder(ids.id)
    check(lib.folderOf("NIC.pdf") == null && lib.folders.size == 1, "deleting a folder makes its documents unsorted")
    lib.setFolder(listOf(b.name), null)
    check(lib.folderOf(b.name) == null, "move to Unsorted")

    // recycle bin
    val trash = Trash(File(root, "trash"))
    val (f, p) = lib.forget(b.name)
    check(trash.moveIn(docs, b, letters.id, p), "move to bin")
    check(!b.exists() && !File(docs, b.name + ".pages").exists(), "pdf + sidecars left the documents")
    doc("Bill B")                                 // a new document with the same name
    val b2 = File(docs, "Bill B.pdf")
    check(trash.moveIn(docs, b2, null, false), "second one with the same name")
    val items = trash.list()
    check(items.size == 2 && items.map { it.file.name }.toSet() == setOf("Bill B.pdf", "Bill B (2).pdf"), "bin keeps both with unique names")
    val first = items.first { it.folder == letters.id }
    check(first.pages == 2 && first.thumb != null, "bin item keeps pages and thumbnail")
    doc("Bill B")                                 // restore into a name that is taken again
    val back = trash.restore(first, docs)
    check(back != null && back.name == "Bill B (2).pdf" && File(docs, "Bill B (2).pdf.pages").exists(), "restore picks a free name, sidecars follow")
    lib.restore(back!!.name, first.folder, first.pinned)
    check(lib.folderOf(back.name) == letters.id, "restored document goes back to its folder")
    check(trash.list().size == 1, "one left in the bin")
    val now = System.currentTimeMillis()
    check(trash.daysLeft(trash.list()[0], now) == 30, "30 days left")
    trash.purge(now + 31 * Trash.DAY)
    check(trash.list().isEmpty() && (trash.dir.listFiles()?.isEmpty() == true), "purge after 30 days removes everything")
    lib.prune(docs.listFiles()!!.map { it.name }.toSet())
    check(lib.folderOf("Letter A2.pdf") == null, "prune drops entries of missing files")

    // zip
    val z = File(root, "x.zip")
    Zipper.zip(z, listOf("a.pdf" to a, "a.pdf" to File(docs, "NIC.pdf"), "A.pdf" to back))
    val names = java.util.zip.ZipFile(z).use { zf -> zf.entries().toList().map { it.name } }
    check(names == listOf("a.pdf", "a (2).pdf", "A (3).pdf"), "zip entry names are unique: $names")
    val content = java.util.zip.ZipFile(z).use { zf -> zf.getInputStream(zf.getEntry("a (2).pdf")).readBytes().decodeToString() }
    check(content == "%PDF-NIC", "zip content")

    root.deleteRecursively()
    println(if (fails == 0) "ALL OK" else "$fails FAILED")
}
