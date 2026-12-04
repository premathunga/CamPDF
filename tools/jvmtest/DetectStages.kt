import com.campdf.app.*
import java.io.File
// Corner quads of every DocDetect stage, for tuning the fusion against labelled photos (tools/ml/lab labels).
// usage: java -Dmodel=pagenet.bin -jar s.jar photo1.jpg ...   -> "name stage x0,y0,...,x3,y3" lines
fun main(args: Array<String>) {
    System.getProperty("model")?.let { PageNet.load(File(it).readBytes()) }
    System.getProperty("snap")?.let { DocDetect.SNAP_BEFORE_HIRES = it == "1" }
    System.getProperty("nms")?.let { DocDetect.NET_MIN_S = it.toFloat() }
    System.getProperty("ma")?.let { DocDetect.MIN_AREA = it.toFloat() }
    System.getProperty("hm")?.let { DocDetect.HIRES_MAX = it.toFloat() }
    System.getProperty("ti")?.let { DocDetect.TRUST_IOU = it.toFloat() }
    System.getProperty("fs")?.let { DocDetect.FUSE_S = it.toDouble() }; System.getProperty("fi")?.let { DocDetect.FUSE_IOU = it.toDouble() }
    for (path in args) {
        val d = HashMap<String, FloatArray>()
        DocDetect.debug = d
        val c = Imaging.detectCornersOrNull(path)
        DocDetect.debug = null
        c?.let { d["final"] = it }
        val name = File(path).nameWithoutExtension
        for ((k, v) in d) println("$name $k ${v.joinToString(",")}")
    }
}
