import com.campdf.app.*
import javax.imageio.ImageIO
import java.io.File
// Detect + crop each photo like the app does, save the crop and print the auto filter.
// usage: java -Dmodel=pagenet.bin -jar c.jar outDir photo1.jpg ...
fun main(args: Array<String>) {
    System.getProperty("model")?.let { PageNet.load(File(it).readBytes()) }
    val out = args[0]
    for (path in args.drop(1)) {
        val c = Imaging.detectCornersOrNull(path) ?: Imaging.detectCorners(path)
        val src = Imaging.loadOriented(path, 2000)!!
        val w = Imaging.warp(src, c, 1400)
        val name = File(path).nameWithoutExtension
        ImageIO.write(w.toImage(), "jpg", File("$out/$name.jpg"))
        println("$name ${Imaging.autoFilter(w)} ${w.width}x${w.height}")
    }
}
