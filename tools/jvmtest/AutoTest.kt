import com.campdf.app.*
import java.io.File
// Auto filter + auto size of already cropped pages. usage: java -jar a.jar crop1.jpg ...
fun main(args: Array<String>) {
    for (path in args) {
        val bm = Imaging.loadOriented(path, 1400) ?: continue
        val s = Imaging.colourStats(bm)
        println("${File(path).nameWithoutExtension} ${Imaging.autoFilter(bm)} ${Imaging.autoSizeMm(bm)} warm=${s[0]} sat=${s[1]} tint=${s[2]} photo=${s[3]}")
    }
}
