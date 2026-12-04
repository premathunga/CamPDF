package com.campdf.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Pure-Kotlin image pipeline: no network, no external SDKs.
 * v2.6.6: CamScanner-style clean blue/red ink.
 * - Stronger colour-halo suppression (grey under blue pen eliminated)
 * - Wider neighbour-aware ultra-low sharpen on coloured ink
 * - Looser blue/red detection + higher sat boost for vivid pens
 * - Paper forced closer to pure white, black text deeper
 * - Faint Sinhala/Tamil headings still protected
 */
object Imaging {

    // ---------- loading ----------

    fun loadOriented(path: String, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bm = BitmapFactory.decodeFile(path, opts) ?: return null
        val m = exifMatrix(path)
        if (m != null) {
            val r = Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, m, true)
            if (r !== bm) bm.recycle()
            bm = r
        }
        val longest = max(bm.width, bm.height)
        if (longest > maxDim) {
            val s = maxDim.toFloat() / longest
            val r = Bitmap.createScaledBitmap(
                bm,
                (bm.width * s).roundToInt().coerceAtLeast(1),
                (bm.height * s).roundToInt().coerceAtLeast(1),
                true
            )
            if (r !== bm) bm.recycle()
            bm = r
        }
        return bm
    }

    private fun exifMatrix(path: String): Matrix? {
        val o = try {
            ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val m = Matrix()
        when (o) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return null
        }
        return m
    }

    fun rotate(bm: Bitmap, quarterTurns: Int): Bitmap {
        val q = ((quarterTurns % 4) + 4) % 4
        if (q == 0) return bm
        val m = Matrix().apply { postRotate(q * 90f) }
        val r = Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, m, true)
        if (r !== bm) bm.recycle()
        return r
    }

    // ---------- detection / perspective ----------

    fun detectCorners(path: String): FloatArray = DocDetect.detect(path)

    /** null when no page could be found with confidence (UI then shows a hint). */
    fun detectCornersOrNull(path: String): FloatArray? = DocDetect.detectOrNull(path)

    private fun cross3(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0]
    )

    private fun dot3(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    /**
     * Real width/height ratio of a rectangle seen in perspective (Zhang & He, whiteboard scanning).
     * p = TL, TR, BR, BL in pixels. Returns null when there is no usable perspective.
     */
    private fun estimateAspect(p: FloatArray, imgW: Int, imgH: Int): Double? {
        val m1 = doubleArrayOf(p[0].toDouble(), p[1].toDouble(), 1.0) // TL
        val m2 = doubleArrayOf(p[2].toDouble(), p[3].toDouble(), 1.0) // TR
        val m3 = doubleArrayOf(p[6].toDouble(), p[7].toDouble(), 1.0) // BL
        val m4 = doubleArrayOf(p[4].toDouble(), p[5].toDouble(), 1.0) // BR
        val k2d = dot3(cross3(m2, m4), m3)
        val k3d = dot3(cross3(m3, m4), m2)
        if (abs(k2d) < 1e-9 || abs(k3d) < 1e-9) return null
        val c14 = cross3(m1, m4)
        val k2 = dot3(c14, m3) / k2d
        val k3 = dot3(c14, m2) / k3d
        val n2 = doubleArrayOf(k2 * m2[0] - m1[0], k2 * m2[1] - m1[1], k2 * m2[2] - m1[2])
        val n3 = doubleArrayOf(k3 * m3[0] - m1[0], k3 * m3[1] - m1[1], k3 * m3[2] - m1[2])
        val u0 = imgW / 2.0
        val v0 = imgH / 2.0
        val denom = n2[2] * n3[2]
        if (abs(denom) < 1e-6) return null
        val f2 = -1.0 / denom * (
            (n2[0] * n3[0] - (n2[0] * n3[2] + n2[2] * n3[0]) * u0 + n2[2] * n3[2] * u0 * u0) +
                (n2[1] * n3[1] - (n2[1] * n3[2] + n2[2] * n3[1]) * v0 + n2[2] * n3[2] * v0 * v0)
            )
        if (f2.isNaN() || f2 <= 0.0) return null
        val f = sqrt(f2)
        fun norm2(n: DoubleArray): Double {
            val a = (n[0] - u0 * n[2]) / f
            val b = (n[1] - v0 * n[2]) / f
            return a * a + b * b + n[2] * n[2]
        }
        val d3 = norm2(n3)
        if (d3 <= 0.0) return null
        val r = sqrt(norm2(n2) / d3)
        return if (r.isFinite() && r in 0.25..4.0) r else null
    }

    /** corners: normalized TL,TR,BR,BL. Returns an upright, de-skewed bitmap with the true page proportions. */
    /**
     * Perspective-correct a document quadrilateral. Corner coordinates are normalized TL,TR,BR,BL.
     * Reject malformed/degenerate input before asking Android's Matrix for a homography; this
     * avoids tiny/zero sized output bitmaps and unstable transforms from accidental corner crossing.
     */
    @Volatile var snapA4 = true

    fun warp(src: Bitmap, corners: FloatArray, maxOut: Int): Bitmap {
        require(maxOut >= 256) { "Output resolution is too small" }
        val fallback = floatArrayOf(0.02f, 0.02f, 0.98f, 0.02f, 0.98f, 0.98f, 0.02f, 0.98f)
        val c = if (corners.size == 8 && corners.all { it.isFinite() }) corners else fallback
        val normalized = FloatArray(8) { c[it].coerceIn(0f, 1f) }
        val pts = FloatArray(8) {
            if (it % 2 == 0) normalized[it] * (src.width - 1) else normalized[it] * (src.height - 1)
        }

        fun cross(i: Int, j: Int, k: Int): Float {
            val ax = pts[2 * j] - pts[2 * i]
            val ay = pts[2 * j + 1] - pts[2 * i + 1]
            val bx = pts[2 * k] - pts[2 * j]
            val by = pts[2 * k + 1] - pts[2 * j + 1]
            return ax * by - ay * bx
        }
        val turns = (0..3).map { cross(it, (it + 1) % 4, (it + 2) % 4) }
        val convex = turns.all { it > 0f } || turns.all { it < 0f }
        val area = abs(
            (0..3).sumOf { i ->
                val j = (i + 1) % 4
                (pts[2 * i] * pts[2 * j + 1] - pts[2 * j] * pts[2 * i + 1]).toDouble()
            }
        ) / 2.0
        val safePts = if (convex && area >= src.width.toDouble() * src.height * 0.025) pts else
            FloatArray(8) { if (it % 2 == 0) fallback[it] * (src.width - 1) else fallback[it] * (src.height - 1) }

        fun d(i: Int, j: Int) = hypot(safePts[2 * i] - safePts[2 * j], safePts[2 * i + 1] - safePts[2 * j + 1])
        var w = ((d(0, 1) + d(3, 2)) / 2f).coerceAtLeast(8f)
        var h = ((d(0, 3) + d(1, 2)) / 2f).coerceAtLeast(8f)
        val a = estimateAspect(safePts, src.width, src.height)
        if (a != null && a in 0.20..5.0) {
            val hEst = (w / a).toFloat()
            if (hEst in (h * 0.75f)..(h * 1.33f)) h = hEst
        }
        // v3.2: office paper is A4. A page whose measured proportions are within ~7% of A4 is rendered at exactly
        // 1 : 1.4142 (portrait or landscape), so the PDF page is a true A4 sheet instead of a slightly short or
        // long one caused by a few pixels of corner error. Receipts, cards and other formats are left alone.
        if (snapA4) {
            val a4 = 1.41421f
            val r = h / w
            if (r in 1.30f..1.53f) h = w * a4 else if (1f / r in 1.30f..1.53f) w = h * a4
        }
        val scale = min(1f, maxOut.toFloat() / max(w, h))
        val ow = (w * scale).roundToInt().coerceAtLeast(1)
        val oh = (h * scale).roundToInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
        out.eraseColor(android.graphics.Color.WHITE)
        val dst = floatArrayOf(0f, 0f, ow.toFloat(), 0f, ow.toFloat(), oh.toFloat(), 0f, oh.toFloat())
        val m = Matrix()
        if (!m.setPolyToPoly(safePts, 0, dst, 0, 4)) {
            out.recycle()
            return Bitmap.createScaledBitmap(src, ow, oh, true)
        }
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return trimBorders(straighten(out))
    }

    /**
     * v2.7.0: post-warp straightening. A corner quad is never exact, so text lines come out slightly rotated,
     * and by a different amount at the top and the bottom of the page (keystone). The slope of the ink rows
     * is measured in horizontal bands (projection-profile search on a small copy, no per-pixel rotation), a
     * line is fitted through the band angles and one homography levels the lines over the whole page.
     * When the measurement is unsure (too little text, angles at the search limit) the bitmap is returned unchanged.
     */
    private fun straighten(bm: Bitmap): Bitmap {
        val w = bm.width
        val h = bm.height
        if (w < 300 || h < 300) return bm
        val f = max(1, max(w, h) / 500)
        val sw = w / f
        val sh = h / f
        val small = Bitmap.createScaledBitmap(bm, sw, sh, true)
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        if (small !== bm) small.recycle()
        val lum = FloatArray(px.size) { luma(px[it]) }
        val rr = max(4, sw / 25)
        val bgm = boxBlurSeparable(boxBlurSeparable(lum, sw, sh, rr), sw, sh, rr)
        val nb = 6
        val bh = sh / nb
        val xa = (sw * 0.1f).toInt()
        val xb = (sw * 0.9f).toInt()
        val ys = ArrayList<Float>()
        val angs = ArrayList<Float>()
        val wts = ArrayList<Float>()
        val bins = IntArray(sh + 2 * sw + 8)
        for (i in 0 until nb) {
            val y0 = i * bh
            val y1 = min(sh, y0 + bh + bh / 2)
            if (y1 <= y0 || xb <= xa) continue
            val cap = (y1 - y0) * (xb - xa)
            val ix = IntArray(cap)
            val iy = IntArray(cap)
            var n = 0
            for (y in y0 until y1) {
                val row = y * sw
                for (x in xa until xb) {
                    val b = bgm[row + x]
                    if (b > 60f && lum[row + x] < b * 0.78f) {
                        ix[n] = x - sw / 2
                        iy[n] = y
                        n++
                    }
                }
            }
            if (n < 200) continue
            // sharpness of the row histogram when the ink is projected along a line of slope `deg`
            fun score(deg: Float): Double {
                val rad = Math.toRadians(deg.toDouble())
                val cs = kotlin.math.cos(rad).toFloat()
                val sn = kotlin.math.sin(rad).toFloat()
                java.util.Arrays.fill(bins, 0)
                for (k in 0 until n) {
                    val r = iy[k] * cs - ix[k] * sn
                    bins[(r + sw).toInt()]++
                }
                var s = 0.0
                for (k in 1 until bins.size) {
                    val d = (bins[k] - bins[k - 1]).toDouble()
                    s += d * d
                }
                return s
            }
            var best = 0f
            var bestS = -1.0
            var a = -6f
            while (a <= 6.001f) {
                val sc = score(a)
                if (sc > bestS) { bestS = sc; best = a }
                a += 0.25f
            }
            if (abs(best) > 5.8f) continue // at the search limit: not a real text-line direction
            val c0 = best
            a = c0 - 0.25f
            while (a <= c0 + 0.25f) {
                val sc = score(a)
                if (sc > bestS) { bestS = sc; best = a }
                a += 0.05f
            }
            ys.add((y0 + y1) / 2f * f)
            angs.add(best)
            wts.add(n.toFloat())
        }
        if (ys.size < 2) return bm
        // robust weighted line fit: angle(y) = a0 + a1 * y
        var idx = ys.indices.toList()
        var a0 = 0f
        var a1 = 0f
        for (iter in 0 until 3) {
            var sumW = 0.0
            var sx = 0.0
            var sy = 0.0
            var sxx = 0.0
            var sxy = 0.0
            for (k in idx) {
                val wt = wts[k].toDouble()
                sumW += wt
                sx += wt * ys[k]
                sy += wt * angs[k]
                sxx += wt * ys[k] * ys[k]
                sxy += wt * ys[k] * angs[k]
            }
            val den = sumW * sxx - sx * sx
            if (abs(den) < 1e-6) {
                a1 = 0f
                a0 = (sy / sumW).toFloat()
            } else {
                a1 = ((sumW * sxy - sx * sy) / den).toFloat()
                a0 = ((sy - a1 * sx) / sumW).toFloat()
            }
            val res = idx.map { abs(angs[it] - (a0 + a1 * ys[it])) }.sorted()
            val lim = max(0.6f, 2f * res[res.size / 2])
            val keep = idx.filter { abs(angs[it] - (a0 + a1 * ys[it])) < lim }
            if (keep.size < 2 || keep.size == idx.size) break
            idx = keep
        }
        val at = a0
        val ab = a0 + a1 * h
        if (abs(at) < 0.15f && abs(ab) < 0.15f) return bm
        if (abs(at) > 7f || abs(ab) > 7f) return bm
        val tt = Math.tan(Math.toRadians(at.toDouble())).toFloat()
        val tb = Math.tan(Math.toRadians(ab.toDouble())).toFloat()
        // the page as it is: top line has slope tt, bottom line slope tb, sides stay vertical
        val sy4 = floatArrayOf(0f, w * tt, h + w * tb, h.toFloat())
        val shift = (sy4[0] + sy4[1] + sy4[2] + sy4[3]) / 4f - h / 2f
        val src = floatArrayOf(
            0f, sy4[0] - shift, w.toFloat(), sy4[1] - shift,
            w.toFloat(), sy4[2] - shift, 0f, sy4[3] - shift
        )
        val dst = floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat())
        val m = Matrix()
        if (!m.setPolyToPoly(src, 0, dst, 0, 4)) return bm
        // v3.3: the correction moves the page content a little; the output canvas is enlarged to hold ALL of it.
        // (Before, it kept the old size and anything pushed past an edge was lost - e.g. a total written along the
        // bottom edge of a receipt came out cut in half.) The extra margin is white and is removed by trimBorders.
        val corners = floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat())
        m.mapPoints(corners)
        var minX = 0f; var minY = 0f; var maxX = w.toFloat(); var maxY = h.toFloat()
        for (i in 0 until 4) {
            minX = min(minX, corners[2 * i]); maxX = max(maxX, corners[2 * i])
            minY = min(minY, corners[2 * i + 1]); maxY = max(maxY, corners[2 * i + 1])
        }
        val ow = (maxX - minX).roundToInt()
        val oh = (maxY - minY).roundToInt()
        if (ow > w * 1.08f || oh > h * 1.08f) return bm
        m.postTranslate(-minX, -minY)
        val out = Bitmap.createBitmap(max(1, ow), max(1, oh), Bitmap.Config.ARGB_8888)
        out.eraseColor(android.graphics.Color.WHITE)
        Canvas(out).drawBitmap(bm, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        bm.recycle()
        return out
    }

    /**
     * Removes thin strips of background (table / cloth) that remain along the borders after the crop,
     * e.g. from torn or folded page edges. Trims at most 8% per side and only when the page itself is light.
     */
    private fun trimBorders(bm: Bitmap): Bitmap {
        val w = bm.width
        val h = bm.height
        if (w < 300 || h < 300) return bm
        val f = max(1, max(w, h) / 600)
        val sw = w / f
        val sh = h / f
        val small = Bitmap.createScaledBitmap(bm, sw, sh, true)
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        if (small !== bm) small.recycle()
        val lum = IntArray(px.size) { luma(px[it]).toInt() }
        val hist = IntArray(256)
        var cnt = 0
        for (y in sh / 4 until sh * 3 / 4) {
            for (x in sw / 4 until sw * 3 / 4) {
                hist[lum[y * sw + x].coerceIn(0, 255)]++
                cnt++
            }
        }
        var acc = 0
        var ref = 255
        for (i in 0..255) {
            acc += hist[i]
            if (acc >= cnt * 0.7f) { ref = i; break }
        }
        if (ref < 110) return bm
        // v3.1: only a clearly dark strip is background. A shadow lying on the page (about half the paper
        // brightness) is not - trimming it cut the bottom of pages photographed with the phone's shadow on them.
        val thr = ref * 0.42f
        // v2.7.0: a strip is also background when it is clearly coloured compared with the page (pink folder, cloth)
        fun chromaOf(p: Int): Int {
            val r = (p shr 16) and 255
            val g = (p shr 8) and 255
            val b = p and 255
            return max(r, max(g, b)) - min(r, min(g, b))
        }
        var chromaSum = 0L
        var chromaCnt = 0
        for (y in sh / 4 until sh * 3 / 4) {
            for (x in sw / 4 until sw * 3 / 4) {
                chromaSum += chromaOf(px[y * sw + x])
                chromaCnt++
            }
        }
        val chromaLim = (if (chromaCnt > 0) (chromaSum / chromaCnt).toInt() else 0) + 30
        val bad = BooleanArray(px.size) { lum[it] < thr || chromaOf(px[it]) > chromaLim }
        // v3.1: a leftover background strip fills most of a border row; handwriting in coloured pen near the
        // edge (a red reference number at the top of a form) covers only part of it and must not be trimmed.
        val need = 0.45f
        val maxT = max(2, (min(sw, sh) * 0.08f).toInt())
        fun rowFrac(y: Int): Float {
            var n = 0
            for (x in 0 until sw) if (bad[y * sw + x]) n++
            return n.toFloat() / sw
        }
        fun colFrac(x: Int): Float {
            var n = 0
            for (y in 0 until sh) if (bad[y * sw + x]) n++
            return n.toFloat() / sh
        }
        var top = 0
        while (top < maxT && rowFrac(top) > need) top++
        var bottom = 0
        while (bottom < maxT && rowFrac(sh - 1 - bottom) > need) bottom++
        var left = 0
        while (left < maxT && colFrac(left) > need) left++
        var right = 0
        while (right < maxT && colFrac(sw - 1 - right) > need) right++
        if (top + bottom + left + right == 0) return bm
        if (top > 0) top++
        if (bottom > 0) bottom++
        if (left > 0) left++
        if (right > 0) right++
        val l = left * f
        val t = top * f
        val nw = w - l - right * f
        val nh = h - t - bottom * f
        if (nw < w / 2 || nh < h / 2) return bm
        val out = Bitmap.createBitmap(bm, l, t, nw, nh)
        if (out !== bm) bm.recycle()
        return out
    }

    // ---------- multi-core ----------

    /** Worker threads for the filters (v3.3). 0 = one per CPU core (at most 8). 1 = old single-thread behaviour. */
    @Volatile var threads = 0

    private val nCores: Int get() = if (threads > 0) threads else Runtime.getRuntime().availableProcessors().coerceIn(1, 8)

    private val pool: java.util.concurrent.ExecutorService by lazy {
        java.util.concurrent.Executors.newFixedThreadPool(8) { r -> Thread(r, "CamPDF-filter").apply { isDaemon = true } }
    }

    /** Runs [worker] on nCores threads at once and waits for all of them; the first exception is re-thrown. */
    private fun runParallel(worker: () -> Unit) {
        val n = nCores
        if (n <= 1) { worker(); return }
        val futures = (0 until n).map { pool.submit(java.util.concurrent.Callable { worker() }) }
        var err: Throwable? = null
        for (f in futures) {
            try { f.get() } catch (e: java.util.concurrent.ExecutionException) { if (err == null) err = e.cause ?: e }
        }
        err?.let { throw it }
    }

    /** Splits 0 until total into chunks and runs body(from, until) for each chunk in parallel. */
    private fun parallelRange(total: Int, chunk: Int, body: (Int, Int) -> Unit) {
        val next = java.util.concurrent.atomic.AtomicInteger(0)
        runParallel {
            while (true) {
                val a = next.getAndAdd(chunk)
                if (a >= total) break
                body(a, min(total, a + chunk))
            }
        }
    }

    // ---------- filters ----------

    /**
     * v3.10 Auto filter: which filter fits this (cropped) page.
     * Pages with large coloured areas - ID cards, bank books, coloured certificates, photos - get LIGHTEN (plain,
     * colour-true): Magic re-balances the light and turned a laminated NIC's security print strong orange.
     * Documents (white paper, dark / coloured ink, stamps, shadows) get MAGIC, which keeps coloured ink and seals.
     * Measure: share of clearly coloured pixels after white balance (paper = 90th percentile per channel).
     * Real pages: documents 0 - 9 %, NIC cards 37 - 48 %; the line is drawn at 20 %.
     */
    /**
     * v3.10 Book pages bend near the spine, so their text lines curve ("smile"). This straightens them:
     *  1. the page is cut into 16 vertical strips; for each strip the vertical shift of its text-row profile
     *     against the middle strip is measured (best correlation), separately for the upper and the lower half;
     *  2. a smooth curve (degree 3) is fitted through each half's shifts;
     *  3. every column is moved up / down by its shift (blended between the two halves).
     * A flat page (shifts below 0.4 % of the height, or an unsure fit) is returned unchanged.
     */
    fun dewarpLines(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 200 || h < 200) return src
        val s = minOf(1f, 800f / maxOf(w, h))
        val sw = maxOf(1, (w * s).toInt())
        val sh = maxOf(1, (h * s).toInt())
        val sm = if (s < 1f) Bitmap.createScaledBitmap(src, sw, sh, true) else src
        val px = IntArray(sw * sh)
        sm.getPixels(px, 0, sw, 0, 0, sw, sh)
        if (sm !== src) sm.recycle()
        val g = FloatArray(sw * sh) { val p = px[it]; ((p shr 16) and 255) * 0.299f + ((p shr 8) and 255) * 0.587f + (p and 255) * 0.114f }
        val strips = 16
        val maxShift = (sh * 0.012f).toInt().coerceAtLeast(2) // between NEIGHBOUR strips: less than half a line
        // row ink profile (darkness) of strip k between rows y0..y1
        fun profile(k: Int, y0: Int, y1: Int): FloatArray {
            val x0 = k * sw / strips
            val x1 = (k + 1) * sw / strips
            return FloatArray(y1 - y0) { r ->
                var t = 0f
                val row = (y0 + r) * sw
                for (x in x0 until x1) t += 255f - g[row + x]
                t / (x1 - x0)
            }
        }
        fun bestShift(a: FloatArray, b: FloatArray): Pair<Int, Float> {
            val ma = a.average().toFloat()
            val mb = b.average().toFloat()
            var best = 0
            var bestC = -1f
            for (d in -maxShift..maxShift) {
                var c = 0f; var na = 0f; var nb = 0f
                for (i in a.indices) {
                    val j = i + d
                    if (j < 0 || j >= b.size) continue
                    val x = a[i] - ma; val y = b[j] - mb
                    c += x * y; na += x * x; nb += y * y
                }
                val cc = if (na > 0f && nb > 0f) c / kotlin.math.sqrt(na * nb) else -1f
                if (cc > bestC) { bestC = cc; best = d }
            }
            return best to bestC
        }
        // Shifts are tracked from the middle strip outwards, each strip against its neighbour (text rows repeat,
        // so comparing far-apart strips could lock onto the wrong line). Then a cubic is fitted (one round of
        // outlier rejection). Null when the text rows cannot be followed or the curve does not fit.
        fun fit(top: Boolean): FloatArray? {
            val y0 = if (top) (sh * 0.05f).toInt() else sh / 2
            val y1 = if (top) sh / 2 else (sh * 0.95f).toInt()
            val prof = Array(strips) { profile(it, y0, y1) }
            val c = strips / 2
            val acc = HashMap<Int, Float>()
            acc[c] = 0f
            for (dir in listOf(1, -1)) {
                var k = c + dir
                while (k in 1 until strips - 1) {
                    val (d, cc) = bestShift(prof[k - dir], prof[k])
                    if (cc < 0.6f) break // lost the text rows (picture, margin): stop on this side
                    acc[k] = acc[k - dir]!! + d
                    k += dir
                }
            }
            if (acc.size < 9) return null
            var keys = acc.keys.toList()
            var coef = FloatArray(4)
            for (round in 0 until 2) {
                val m = Array(4) { DoubleArray(5) }
                for (k in keys) {
                    val t = (k + 0.5) / strips * 2 - 1
                    val v = DoubleArray(4) { e -> Math.pow(t, e.toDouble()) }
                    for (r in 0 until 4) { for (cc in 0 until 4) m[r][cc] += v[r] * v[cc]; m[r][4] += v[r] * acc[k]!! }
                }
                for (col in 0 until 4) { // Gauss-Jordan
                    val piv = (col until 4).maxByOrNull { abs(m[it][col]) }!!
                    val tmp = m[col]; m[col] = m[piv]; m[piv] = tmp
                    if (abs(m[col][col]) < 1e-9) return null
                    for (r in 0 until 4) if (r != col) {
                        val f = m[r][col] / m[col][col]
                        for (cc in col until 5) m[r][cc] -= f * m[col][cc]
                    }
                }
                coef = FloatArray(4) { (m[it][4] / m[it][it]).toFloat() }
                fun res(k: Int): Float {
                    val t = ((k + 0.5) / strips * 2 - 1).toFloat()
                    return abs(coef[0] + coef[1] * t + coef[2] * t * t + coef[3] * t * t * t - acc[k]!!)
                }
                if (round == 0) {
                    val kept = keys.filter { res(it) <= 3f }
                    if (kept.size < 8) return null
                    keys = kept
                } else {
                    if (keys.map { res(it) }.average() > 1.5) return null
                }
            }
            return coef
        }
        val top = fit(true) ?: return src
        val bot = fit(false) ?: return src
        fun shiftAt(c: FloatArray, t: Float) = c[0] + c[1] * t + c[2] * t * t + c[3] * t * t * t
        var maxAbs = 0f
        for (k in 0..20) {
            val t = k / 10f - 1f
            maxAbs = max(maxAbs, max(abs(shiftAt(top, t) - top[0]), abs(shiftAt(bot, t) - bot[0])))
        }
        if (maxAbs < sh * 0.004f) return src // flat enough
        // remap at full size: column x moves by its shift (scaled up), blended from the top curve to the bottom one
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val col = IntArray(h)
        val res = IntArray(h)
        val inv = 1f / s
        for (x in 0 until w) {
            val t = (x + 0.5f) / w * 2f - 1f
            val dt = (shiftAt(top, t) - shiftAt(top, 0f)) * inv
            val db = (shiftAt(bot, t) - shiftAt(bot, 0f)) * inv
            src.getPixels(col, 0, 1, x, 0, 1, h)
            for (y in 0 until h) {
                val f = (y.toFloat() / h - 0.25f) / 0.5f
                val d = dt + (db - dt) * f.coerceIn(0f, 1f)
                val sy = (y + d).roundToInt().coerceIn(0, h - 1)
                res[y] = col[sy]
            }
            out.setPixels(res, 0, 1, x, 0, 1, h)
        }
        return out
    }

    /**
     * v3.10 Book mode: where to split a photographed two-page spread (fraction of the width, 0.3 - 0.7).
     * The spine shows as the darkest column band (gutter shadow) and / or the widest band without writing between
     * the two text blocks; both are scored on a small copy and the best column near the middle wins.
     * Without a clear spine the middle (0.5) is used.
     */
    fun findSpine(page: Bitmap): Float {
        val s = minOf(1f, 500f / page.width)
        val sm = if (s < 1f) Bitmap.createScaledBitmap(page, maxOf(1, (page.width * s).toInt()), maxOf(1, (page.height * s).toInt()), true) else page
        val w = sm.width
        val h = sm.height
        val px = IntArray(w * h)
        sm.getPixels(px, 0, w, 0, 0, w, h)
        if (sm !== page) sm.recycle()
        if (w < 50 || h < 50) return 0.5f
        val lum = DoubleArray(w)
        val ink = DoubleArray(w)
        val y0 = (h * 0.1).toInt()
        val y1 = (h * 0.9).toInt()
        for (x in 0 until w) {
            var sl = 0.0
            var si = 0.0
            var prev = -1
            for (y in y0 until y1) {
                val p = px[y * w + x]
                val l = ((p shr 16) and 255) * 0.299 + ((p shr 8) and 255) * 0.587 + (p and 255) * 0.114
                sl += l
                if (prev >= 0 && abs(l - prev) > 40) si++ // edges = writing
                prev = l.toInt()
            }
            lum[x] = sl / (y1 - y0)
            ink[x] = si / (y1 - y0)
        }
        fun smooth(a: DoubleArray, r: Int) = DoubleArray(a.size) { i ->
            var t = 0.0; var n = 0
            for (k in maxOf(0, i - r)..minOf(a.size - 1, i + r)) { t += a[k]; n++ }
            t / n
        }
        val sl = smooth(lum, 3)
        val si = smooth(ink, 6)
        val lo = (w * 0.3).toInt()
        val hi = (w * 0.7).toInt()
        val lumMed = sl.slice(lo until hi).sorted()[(hi - lo) / 2]
        val inkMax = (lo until hi).maxOf { si[it] }.coerceAtLeast(1e-6)
        var best = -1
        var bestScore = 0.0
        for (x in lo until hi) {
            val shadow = ((lumMed - sl[x]) / 40.0).coerceIn(0.0, 1.0)          // darker than usual
            val gap = 1.0 - si[x] / inkMax                                         // no writing here
            val centre = 1.0 - abs(x - w / 2.0) / (w * 0.2) * 0.3                  // slight preference for the middle
            val score = (0.6 * shadow + 0.4 * gap) * centre
            if (score > bestScore) { bestScore = score; best = x }
        }
        return if (best < 0 || bestScore < 0.35) 0.5f else (best + 0.5f) / w
    }

    /**
     * v3.10: true when the text lines of a (cropped) page run up-down - the page is lying sideways and needs a
     * quarter turn. Tuned to never cry wolf: on 63 real pages none upright was flagged, 41 of the same pages turned
     * sideways were recognised (pages with little or scattered writing are left alone). Which way to turn (left or right) cannot be told reliably from the layout alone (forms and
     * handwriting defeat every cue we measured), so the app only tells the user; it does not rotate by itself.
     */
    fun looksSideways(page: Bitmap): Boolean {
        val s = minOf(1f, 600f / maxOf(page.width, page.height))
        val sm = if (s < 1f) Bitmap.createScaledBitmap(page, maxOf(1, (page.width * s).toInt()), maxOf(1, (page.height * s).toInt()), true) else page
        val w = sm.width
        val h = sm.height
        val px = IntArray(w * h)
        sm.getPixels(px, 0, w, 0, 0, w, h)
        if (sm !== page) sm.recycle()
        if (w < 60 || h < 60) return false
        val g = FloatArray(w * h) { val p = px[it]; ((p shr 16) and 255) * 0.299f + ((p shr 8) and 255) * 0.587f + (p and 255) * 0.114f }
        // ink = darker than the local mean (15 px box, integral image), inside a 4 % margin
        val ii = DoubleArray((w + 1) * (h + 1))
        for (y in 0 until h) { var r = 0.0; for (x in 0 until w) { r += g[y * w + x]; ii[(y + 1) * (w + 1) + x + 1] = ii[y * (w + 1) + x + 1] + r } }
        val rad = 15
        val mx = (w * 0.04f).toInt()
        val my = (h * 0.04f).toInt()
        val rows = DoubleArray(h)
        val cols = DoubleArray(w)
        var total = 0.0
        for (y in my until h - my) for (x in mx until w - mx) {
            val x0 = maxOf(0, x - rad); val y0 = maxOf(0, y - rad); val x1 = minOf(w, x + rad + 1); val y1 = minOf(h, y + rad + 1)
            val mean = (ii[y1 * (w + 1) + x1] - ii[y0 * (w + 1) + x1] - ii[y1 * (w + 1) + x0] + ii[y0 * (w + 1) + x0]) / ((x1 - x0) * (y1 - y0))
            if (g[y * w + x] < mean - 25) { rows[y]++; cols[x]++; total++ }
        }
        if (total < w * h * 0.01) return false // hardly any writing: nothing to judge
        fun relVar(a: DoubleArray, from: Int, to: Int): Double {
            var m = 0.0; for (i in from until to) m += a[i]; m /= (to - from)
            if (m <= 0.0) return 0.0
            var v = 0.0; for (i in from until to) v += (a[i] - m) * (a[i] - m); v /= (to - from)
            return v / (m * m)
        }
        val vr = relVar(rows, my, h - my)
        val vc = relVar(cols, mx, w - mx)
        return vc > vr * 2.5 && vc > 0.8
    }

    /**
     * v3.19 Auto filter: does this (cropped) page have to stay in colour? Tickets, tags, photos, coloured / cream
     * certificates, receipts with red print, pages with colour logos or seals get LIGHTEN (plain, colour-true);
     * black-and-white documents - also with blue / purple pen and stamps - get MAGIC.
     * Measured after balancing on the page's own paper colour (median of the brightest 40 %):
     *  - warm: pixels clearly coloured (chroma > 40) that are not blue / purple (ink, stamps) - logos, seals, print
     *  - sat: mean chroma; tint: how coloured the paper itself is; photo: saturated mid-tones (pictures)
     * Tuned on 81 labelled photos + 161 document pages (tools/ml lab, "Colour" flag): 36 of 51 colour items found, no
     * document turned colour. Missed: faint pink / blue-logo pages, which look like white paper to the camera.
     */
    fun autoFilter(page: Bitmap): FilterMode = if (needsColour(page)) FilterMode.LIGHTEN else FilterMode.MAGIC

    /** v3.19: the measurements behind [autoFilter] (warm %, sat, tint %, photo %). */
    fun colourStats(page: Bitmap): FloatArray {
        val s = minOf(1f, 300f / maxOf(page.width, page.height))
        val sm = if (s < 1f) Bitmap.createScaledBitmap(page, maxOf(1, (page.width * s).toInt()), maxOf(1, (page.height * s).toInt()), true) else page
        val w = sm.width; val h = sm.height
        val all = IntArray(w * h)
        sm.getPixels(all, 0, w, 0, 0, w, h)
        if (sm !== page) sm.recycle()
        val m = (minOf(w, h) * 0.05f).toInt()   // crop borders carry background
        val n = (w - 2 * m) * (h - 2 * m)
        if (n < 16) return floatArrayOf(0f, 0f, 0f, 0f)
        val px = IntArray(n)
        var k = 0
        for (y in m until h - m) for (x in m until w - m) px[k++] = all[y * w + x]
        val lum = FloatArray(n) { val p = px[it]; ((p shr 16) and 255) * 0.299f + ((p shr 8) and 255) * 0.587f + (p and 255) * 0.114f }
        val hist = IntArray(256)
        for (v in lum) hist[v.toInt().coerceIn(0, 255)]++
        var acc = 0; var thr = 255
        for (v in 0 until 256) { acc += hist[v]; if (acc >= n * 0.6f) { thr = v; break } }
        // paper colour: per-channel median of the brightest 40 %
        val hr = IntArray(256); val hg = IntArray(256); val hb = IntArray(256)
        var cnt = 0
        for (i in 0 until n) if (lum[i] >= thr) {
            val p = px[i]; hr[(p shr 16) and 255]++; hg[(p shr 8) and 255]++; hb[p and 255]++; cnt++
        }
        fun med(hh: IntArray): Float { var a = 0; for (v in 0 until 256) { a += hh[v]; if (a * 2 >= cnt) return v.toFloat() }; return 255f }
        val pr = med(hr).coerceAtLeast(1f); val pg = med(hg).coerceAtLeast(1f); val pb = med(hb).coerceAtLeast(1f)
        val pL = (pr * 0.299f + pg * 0.587f + pb * 0.114f).coerceAtLeast(1f)
        val tint = (maxOf(pr, maxOf(pg, pb)) - minOf(pr, minOf(pg, pb))) / pL * 100f
        var warm = 0; var photo = 0; var satSum = 0.0
        val sq3 = sqrt(3f)
        for (i in 0 until n) {
            val p = px[i]
            val r = ((p shr 16) and 255) * pL / pr; val g = ((p shr 8) and 255) * pL / pg; val b = (p and 255) * pL / pb
            val ch = (maxOf(r, maxOf(g, b)) - minOf(r, minOf(g, b))) / pL * 255f
            satSum += ch
            var hue = Math.toDegrees(kotlin.math.atan2((sq3 * (g - b)).toDouble(), (2 * r - g - b).toDouble())).toFloat()
            if (hue < 0) hue += 360f
            if (ch > 40f && !(hue > 190f && hue < 290f)) warm++
            val ln = lum[i] / pL
            if (ln > 0.15f && ln < 0.75f && ch > 18f) photo++
        }
        return floatArrayOf(warm * 100f / n, (satSum / n).toFloat(), tint, photo * 100f / n)
    }

    /** v3.19: colour item (see [autoFilter]). */
    fun needsColour(page: Bitmap): Boolean {
        val (warm, sat, tint, photo) = colourStats(page)
        return warm >= 2f || sat >= 16f || tint >= 14f || photo >= 25f
    }

    /**
     * v3.19: does this crop look like a small item rather than a sheet of paper? Returns the long side in mm to place
     * it on an A4 page with (0 = a normal page that fills the PDF page).
     *  - narrow shapes (long / short >= 2.1): tickets, receipts, tags (1.8 also caught long computer print-outs) - the short side is taken as ~76 mm (lottery
     *    and bus tickets, thermal receipts are 57 - 80 mm wide), the long side follows, at most 270 mm;
     *  - printed photos: mostly saturated mid-tones with dark areas (people, trees) - 6 x 4 in (152 mm).
     * Everything else (letters, forms, certificates, ID copies) stays a full page. The guess can be wrong (a photo
     * shows no real size), so the user can change it in Review.
     */
    fun autoSizeMm(page: Bitmap): Float {
        val w = page.width; val h = page.height
        if (w < 8 || h < 8) return 0f
        val aspect = maxOf(w, h).toFloat() / minOf(w, h)
        if (aspect >= 2.1f) return minOf(270f, 76f * aspect)
        val s = minOf(1f, 300f / maxOf(w, h))
        val sm = if (s < 1f) Bitmap.createScaledBitmap(page, maxOf(1, (w * s).toInt()), maxOf(1, (h * s).toInt()), true) else page
        val sw = sm.width; val sh = sm.height
        val px = IntArray(sw * sh)
        sm.getPixels(px, 0, sw, 0, 0, sw, sh)
        if (sm !== page) sm.recycle()
        val m = (minOf(sw, sh) * 0.04f).toInt()
        val lum = ArrayList<Float>(px.size)
        for (y in m until sh - m) for (x in m until sw - m) {
            val p = px[y * sw + x]
            lum.add(((p shr 16) and 255) * 0.299f + ((p shr 8) and 255) * 0.587f + (p and 255) * 0.114f)
        }
        if (lum.isEmpty()) return 0f
        val sorted = lum.sorted()
        val paperL = sorted[(sorted.size * 0.8f).toInt().coerceAtMost(sorted.size - 1)].coerceAtLeast(30f)
        var photo = 0; var dark = 0; var n = 0
        for (y in m until sh - m) for (x in m until sw - m) {
            val p = px[y * sw + x]
            val r = (p shr 16) and 255; val g = (p shr 8) and 255; val b = p and 255
            val l = (r * 0.299f + g * 0.587f + b * 0.114f) / paperL
            val ch = (maxOf(r, maxOf(g, b)) - minOf(r, minOf(g, b))) * 255f / paperL
            if (l > 0.15f && l < 0.75f && ch > 18f) photo++
            if (l < 0.35f) dark++
            n++
        }
        return if (photo >= n * 0.40f && dark >= n * 0.25f) 152f else 0f
    }

    /** [magicLevel] (v3.16): the Magic strength slider, -2 (lighter, cleaner paper) .. 0 (auto) .. +2 (stronger ink). */
    fun applyFilter(src: Bitmap, mode: FilterMode, magicLevel: Int = 0): Bitmap = when (mode) {
        FilterMode.ORIGINAL -> src
        FilterMode.LIGHTEN -> lighten(src)
        FilterMode.BW -> {
            val d = denoise(src, noiseGrid(src))
            if (d !== src) src.recycle()
            cleanBorders(processBW(d).also { d.recycle() })
        }
        FilterMode.MAGIC -> {
            val ng = noiseGrid(src)
            val d = denoise(src, ng)
            if (d !== src) src.recycle()
            cleanBorders(process(d, mode, magicLevel.coerceIn(-2, 2), ng).also { d.recycle() })
        }
        FilterMode.NO_SHADOW -> {
            val ng = noiseGrid(src)
            val d = denoise(src, ng)
            if (d !== src) src.recycle()
            process(d, mode, 0, ng).also { d.recycle() }
        }
        else -> process(src, mode).also { src.recycle() }
    }

    @Volatile var cleanEdges = true

    /**
     * v3.2: removes the marks a crop leaves along the page border. A non-white blob that touches the border is erased
     *  - when it lies completely inside a 1.5% band along the border (the dark line of the page edge, a sliver of
     *    the table or of the sheets underneath), or
     *  - when it lies inside a 7% band and is a soft, colourless smudge (what is left of a shadow), or a
     *    colourless streak no deeper than 3.5%.
     * Anything darker / coloured that reaches further in - text, a pen number near the edge, a stamp, a binding
     * thread - is left untouched. Works on a ~900 px mask, then whitens the full-size pixels with a soft edge.
     */
    private fun cleanBorders(bm: Bitmap): Bitmap {
        if (!cleanEdges) return bm
        val w = bm.width
        val h = bm.height
        if (w < 300 || h < 300) return bm
        val f = max(1, min(w, h) / 900)
        val sw = w / f
        val sh = h / f
        val n = sw * sh
        val minL = ByteArray(n)
        val chro = BooleanArray(n)
        java.util.Arrays.fill(minL, 255.toByte())
        val st = max(1, f / 2)
        parallelRange(sh, 32) { gFrom, gTo ->
          val row = IntArray(w)
          for (gy in gFrom until gTo) {
            var k = 0
            while (k < f) {
                bm.getPixels(row, 0, w, 0, min(h - 1, gy * f + k), w, 1)
                for (gx in 0 until sw) {
                    var x = gx * f
                    val xe = min(w, x + f)
                    val i = gy * sw + gx
                    var m = minL[i].toInt() and 255
                    while (x < xe) {
                        val p = row[x]
                        val r = (p shr 16) and 255
                        val g = (p shr 8) and 255
                        val b = p and 255
                        val l = (r * 77 + g * 150 + b * 29) shr 8
                        if (l < m) m = l
                        if (max(r, max(g, b)) - min(r, min(g, b)) > 40) chro[i] = true
                        x += st
                    }
                    minL[i] = m.toByte()
                }
                k += st
            }
          }
        }
        val dark = BooleanArray(n) { (minL[it].toInt() and 255) < 225 }
        val b1 = max(3, (min(sw, sh) * 0.015f).toInt())
        val b2 = max(6, (min(sw, sh) * 0.07f).toInt())
        val seen = BooleanArray(n)
        val erase = BooleanArray(n)
        val queue = IntArray(n)
        var any = false
        fun flood(s0: Int) {
            if (!dark[s0] || seen[s0]) return
            var head = 0
            var tail = 0
            queue[tail++] = s0
            seen[s0] = true
            var in1 = true
            var in2 = true
            var hard = 0
            var col = 0
            var maxD = 0
            var contact = 0
            while (head < tail) {
                val i = queue[head++]
                val x = i % sw
                val y = i / sw
                val d = min(min(x, sw - 1 - x), min(y, sh - 1 - y))
                if (d >= b1) in1 = false
                if (d >= b2) in2 = false
                if (d > maxD) maxD = d
                if (d == 0) contact++
                if (chro[i]) col++
                if ((minL[i].toInt() and 255) < 110 || chro[i]) hard++
                if (x > 0) { val q = i - 1; if (dark[q] && !seen[q]) { seen[q] = true; queue[tail++] = q } }
                if (x < sw - 1) { val q = i + 1; if (dark[q] && !seen[q]) { seen[q] = true; queue[tail++] = q } }
                if (y > 0) { val q = i - sw; if (dark[q] && !seen[q]) { seen[q] = true; queue[tail++] = q } }
                if (y < sh - 1) { val q = i + sw; if (dark[q] && !seen[q]) { seen[q] = true; queue[tail++] = q } }
            }
            // soft smudge, or a thin colourless streak hugging the border (the edge of a shadow / of the sheet below)
            val thin = maxD < b2 / 2 && col <= 2
            // v3.3: a sliver of table / cloth left by the crop: it runs ALONG the border (long contact) and stays
            // shallow. Ink that touches the edge (a digit, a signature stroke) touches it only briefly.
            val sliver = maxD < (b2 * 0.6f).toInt() && contact >= min(sw, sh) * 0.10f
            if (in1 || (in2 && (hard < tail * 0.05f || thin || sliver))) { for (k in 0 until tail) erase[queue[k]] = true; any = true }
        }
        for (x in 0 until sw) { flood(x); flood((sh - 1) * sw + x) }
        for (y in 0 until sh) { flood(y * sw); flood(y * sw + sw - 1) }
        if (!any) return bm
        var alpha = FloatArray(n) { if (erase[it]) 1f else 0f }
        alpha = boxBlurSeparable(dilateF(alpha, sw, sh, 1), sw, sh, 1)
        val out = if (bm.isMutable) bm else bm.copy(Bitmap.Config.ARGB_8888, true).also { bm.recycle() }
        parallelRange(h, 64) { yFrom, yTo ->
          val row = IntArray(w)
          for (y in yFrom until yTo) {
            val gy = min(sh - 1, y / f)
            var rowHas = false
            for (gx in 0 until sw) if (alpha[gy * sw + gx] > 0.02f) { rowHas = true; break }
            if (!rowHas) continue
            out.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val a = (alpha[gy * sw + min(sw - 1, x / f)] * 1.6f).coerceAtMost(1f)
                if (a <= 0.02f) continue
                val p = row[x]
                val r = (p shr 16) and 255
                val g = (p shr 8) and 255
                val b = p and 255
                row[x] = (0xFF shl 24) or ((r + ((255 - r) * a).toInt()) shl 16) or ((g + ((255 - g) * a).toInt()) shl 8) or (b + ((255 - b) * a).toInt())
            }
            out.setPixels(row, 0, w, 0, y, w, 1)
          }
        }
        return out
    }

    private fun lighten(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val cm = ColorMatrix(
            floatArrayOf(
                1.12f, 0f, 0f, 0f, 22f,
                0f, 1.12f, 0f, 0f, 22f,
                0f, 0f, 1.12f, 0f, 22f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val p = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
        Canvas(out).drawBitmap(src, 0f, 0f, p)
        src.recycle()
        return out
    }

    private fun luma(p: Int): Float =
        ((p shr 16) and 255) * 0.299f + ((p shr 8) and 255) * 0.587f + (p and 255) * 0.114f

    private fun dilateF(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val out = FloatArray(a.size)
        for (y in 0 until h) {
            val yMin = max(0, y - r)
            val yMax = min(h - 1, y + r)
            for (x in 0 until w) {
                val xMin = max(0, x - r)
                val xMax = min(w - 1, x + r)
                var m = 0f
                for (yy in yMin..yMax) {
                    val row = yy * w
                    for (xx in xMin..xMax) {
                        val v = a[row + xx]
                        if (v > m) m = v
                    }
                }
                out[y * w + x] = m
            }
        }
        return out
    }

    private fun boxBlurSeparable(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(a.size)
        val out = FloatArray(a.size)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val xMin = max(0, x - r)
                val xMax = min(w - 1, x + r)
                var sum = 0f
                var cnt = 0
                for (xx in xMin..xMax) {
                    sum += a[row + xx]
                    cnt++
                }
                tmp[row + x] = sum / cnt
            }
        }
        for (x in 0 until w) {
            for (y in 0 until h) {
                val yMin = max(0, y - r)
                val yMax = min(h - 1, y + r)
                var sum = 0f
                var cnt = 0
                for (yy in yMin..yMax) {
                    sum += tmp[yy * w + x]
                    cnt++
                }
                out[y * w + x] = sum / cnt
            }
        }
        return out
    }

    private class BgMap(val r: FloatArray, val g: FloatArray, val b: FloatArray, val sw: Int, val sh: Int)

    /**
     * Estimates the paper surface color (R, G, B) across the document.
     * Dividing by this 3-channel illumination surface removes phone shadows, color casts,
     * and fold creases cleanly while turning paper into pure neutral white (255, 255, 255).
     */
    /** Illumination-map resolution (long side) and closing radius; tuned on real photos (tools/jvmtest). */
    @Volatile var bgDim = 400
    @Volatile var bgDil = 2
    @Volatile var bgBlur1 = 3
    @Volatile var bgBlur2 = 2

    @Volatile var bgMode = 1
    @Volatile var inkGainMax = 2.4f
    @Volatile var gainLo = 30f
    @Volatile var gainSpan = 40f

    /**
     * v2.9.0 local ink level. Light correction makes the PAPER even, but the INK is not: under a lamp or
     * in direct light the print is washed out (grey), inside a shadow the camera records it weak too.
     * Here the typical darkness of the ink around every point is measured (15th percentile of the darkest pixel
     * per cell, over a 9x9-cell window, on the light-corrected image) and a gain is returned that stretches
     * that local ink level back to near-black. Places without ink (darkest pixels close to the paper) get no
     * gain, so paper grain is never amplified. Grid = the paper map grid.
     */
    private fun inkGainMap(src: Bitmap, bg: BgMap, paper: FloatArray, paperL: Float, fadedBoost: Boolean = false, level: Int = 0): FloatArray {
        val sw = bg.sw
        val sh = bg.sh
        val w2 = sw * 2
        val h2 = sh * 2
        var cur = src
        while (cur.width / 2 >= w2 * 2 && cur.height / 2 >= h2 * 2) {
            val next = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
            if (cur !== src) cur.recycle()
            cur = next
        }
        val small = Bitmap.createScaledBitmap(cur, w2, h2, true)
        if (cur !== src && cur !== small) cur.recycle()
        val px = IntArray(w2 * h2)
        small.getPixels(px, 0, w2, 0, 0, w2, h2)
        if (small !== src) small.recycle()
        val cellMin = FloatArray(sw * sh) { 255f }
        for (y in 0 until h2) {
            val by = min(sh - 1, y / 2)
            for (x in 0 until w2) {
                val idx = by * sw + min(sw - 1, x / 2)
                val bL = bg.r[idx] * 0.299f + bg.g[idx] * 0.587f + bg.b[idx] * 0.114f
                val wt = smooth01((abs(bL / paperL - 1f) - 0.04f) / 0.08f)
                val e = (paperL + (bL - paperL) * wt).coerceAtLeast(30f)
                val l = min(255f, luma(px[y * w2 + x]) / e * 255f)
                if (l < cellMin[idx]) cellMin[idx] = l
            }
        }
        val lvl = boxBlurSeparable(percentile2D(cellMin, sw, sh, 4, 0.15f), sw, sh, 2)
        // no gain along shadow borders: what is left of a sharp shadow edge after the light correction is a soft
        // grey line, and stretching it would print the outline of the shadow
        val bl = FloatArray(sw * sh) { (bg.r[it] * 0.299f + bg.g[it] * 0.587f + bg.b[it] * 0.114f) / paperL }
        val edge = FloatArray(sw * sh)
        for (y in 0 until sh) for (x in 0 until sw) {
            val i = y * sw + x
            val gx = bl[y * sw + min(sw - 1, x + 2)] - bl[y * sw + max(0, x - 2)]
            val gy = bl[min(sh - 1, y + 2) * sw + x] - bl[max(0, y - 2) * sw + x]
            edge[i] = sqrt(gx * gx + gy * gy)
        }
        val edgeW = dilateF(edge, sw, sh, 3)
        // v3.15: a FADED page (old photocopy, fax, light print, overexposed photo) has no dark ink anywhere, so
        // all of its text sits in the "faint feature" range below and was left grey - and the MAGIC tone curve
        // then turned it white with the paper. The darkest ink of the whole page decides: when even the
        // strongest text is weak, the faint-feature limit is lowered and the stretch allowed to go further.
        // Pages with normal dark print keep exactly the old behaviour (faded = 0). MAGIC only: its tone curve
        // turns the paper around the stretched text white again. NO_SHADOW keeps the paper's own tone (grey
        // blotches around the words) and BW's threshold made blurred faded text too bold, so both are unchanged.
        val pageInk = pageInkContrast(lvl)
        val fadedAuto = if (!fadedBoost) 0f else smooth01((FADED_START_AT - pageInk) / (FADED_START_AT - FADED_FULL_AT).coerceAtLeast(1f))
        // v3.16 Magic strength (-2..+2): "lighter" uses less of the faded-page stretch. "Stronger" does not force
        // it on a normal page (that printed grey boxes around the lines); it darkens the ink in the tone curve.
        val faded = if (!fadedBoost || level >= 0) fadedAuto else (fadedAuto * (1f + LEVEL_FADED_STEP * level)).coerceIn(0f, 1f)
        lastPageInk = pageInk; lastFaded = faded
        val lo = gainLo + (FADED_GAIN_LO - gainLo) * faded
        val span = gainSpan + (FADED_GAIN_SPAN - gainSpan) * faded
        val gMax = inkGainMax + (FADED_GAIN_MAX - inkGainMax) * faded
        return FloatArray(sw * sh) {
            val contrast = 255f - lvl[it]
            // faint features (ruled lines, pencil grid, paper grain: contrast < ~60) are left alone; washed-out
            // print and ink in shadows (contrast ~90-150) is stretched towards black
            if (contrast < lo) 1f else {
                val g = (GAIN_TARGET / contrast).coerceIn(1f, gMax)
                val keep = 1f - smooth01((edgeW[it] - 0.04f) / 0.08f)
                1f + (g - 1f) * smooth01((contrast - lo) / span) * keep
            }
        }
    }

    /** Ink contrast of the page's darkest text (95th percentile of the per-cell ink contrast). */
    private fun pageInkContrast(lvl: FloatArray): Float {
        val hist = IntArray(256)
        for (v in lvl) hist[(255f - v).toInt().coerceIn(0, 255)]++
        var acc = 0
        val target = (lvl.size * PAGE_INK_PCT).toInt()
        for (c in 0 until 256) { acc += hist[c]; if (acc > target) return c.toFloat() }
        return 255f
    }
    @Volatile var PAGE_INK_PCT = 0.95f
    @Volatile var FADED_START_AT = 112f   // page ink contrast above this: a normal page
    @Volatile var FADED_FULL_AT = 80f     // ...at or below this: fully "faded" handling
    @Volatile var FADED_GAIN_LO = 12f
    @Volatile var FADED_GAIN_SPAN = 25f
    @Volatile var FADED_GAIN_MAX = 3.0f   // v3.22: was 4.5 - stretched paper blotches and made blurred text bold
    @Volatile var lastPageInk = 0f        // last measurement (tests / debugging only)
    @Volatile var lastFaded = 0f
    // v3.16 Magic strength steps (per slider step)
    @Volatile var LEVEL_FADED_STEP = 0.25f   // lighter: share of the faded stretch removed per step
    @Volatile var LEVEL_WHITE_UP = 0.015f    // stronger: white point up (faint strokes survive)
    @Volatile var LEVEL_WHITE_DOWN = 0.04f   // lighter: white point down (stains / show-through go white)
    @Volatile var LEVEL_BLACK_UP = 0.07f     // stronger: black point up (ink darker, thin strokes bolder)
    @Volatile var LEVEL_BLACK_DOWN = 0.03f
    @Volatile var bgMed = 7

    // ---------------------------------------------------------------------------------------------------------
    // v3.22 camera noise. A photo taken in a dim office (high ISO on a small phone sensor) is grainy, and the
    // light correction multiplies that grain by the same factor it brightens the paper: inside a hand / phone
    // shadow the paper is lifted 2-3x, and the ink gain and the steep MAGIC tone curve then turned the grain into
    // black speckles and green / purple blotches, and made every letter rough and bold. Now the grain is
    // measured per cell, removed with an edge-keeping filter before the filter runs, and what is left of it
    // decides how far the tone curve and the colour boost may go there. A clean photo is left untouched.
    // ---------------------------------------------------------------------------------------------------------

    /** Per-cell camera noise: [s] = sigma in raw 0..255 luma units, [pl] = the cell's paper luma. */
    class NoiseGrid(val s: FloatArray, val pl: FloatArray, val gw: Int, val gh: Int, val w: Int, val h: Int, val level: Float) {
        /** Relative noise (sigma / paper) at pixel x, y - after the light correction this is the grain on white paper. */
        fun rel(x: Int, y: Int): Float {
            val i = min(gh - 1, y * gh / h) * gw + min(gw - 1, x * gw / w)
            return s[i] / pl[i].coerceAtLeast(20f)
        }
        fun raw(x: Int, y: Int): Float = s[min(gh - 1, y * gh / h) * gw + min(gw - 1, x * gw / w)]
    }

    @Volatile var denoise = true
    @Volatile var NOISE_MIN = 0.008f     // median relative noise below this: clean photo, no denoising at all
    @Volatile var DN_K = 2.6f            // neighbours within DN_K sigma of the centre pixel are averaged
    @Volatile var DN_RESID = 0.45f       // share of the measured grain still there after denoising
    @Volatile var NW_K = 4.5f            // tone curve: paper within NW_K residual sigma of white -> white
    @Volatile var NC_K = 3.5f            // colour boost: chroma below NC_K residual sigma is grain, not ink
    @Volatile var lastNoise = 0f         // tests / debugging
    @Volatile var NOISE_SCALE = 2.5f     // block measurement -> grain of single pixels
    @Volatile var CHROMA_GAIN_MAX = 1.5f  // colour dead-zone follows the ink gain up to this
    @Volatile var GN_MAX = 0.05f         // ink gain is limited so the remaining grain stays below this
    private fun noiseBlock(w: Int, h: Int) = max(1, (max(w, h) + 600) / 1200)

    /**
     * Noise per cell (about 1/48 of the long side), estimated from the 3x3 Laplacian (Immerkaer) on every second
     * pixel: its 40th percentile is robust against the text in a cell (text edges are the large values).
     */
    fun noiseGrid(src: Bitmap): NoiseGrid {
        val w = src.width
        val h = src.height
        val cell = max(16, max(w, h) / 48)
        val gw = (w + cell - 1) / cell
        val gh = (h + cell - 1) / cell
        // phone noise reduction + JPEG leave the grain as soft blotches a few pixels wide, which a pixel-level
        // Laplacian does not see: it is measured on blocks of bs x bs pixels (bs = 2 for a page of ~2400 px)
        val bs = noiseBlock(w, h)
        val bw = w / bs
        val bh = h / bs
        val lap = IntArray(gw * gh * 128)
        val lum = IntArray(gw * gh * 64)
        val next = java.util.concurrent.atomic.AtomicInteger(1)
        val lock = Any()
        runParallel {
            val rows = IntArray(w * 3 * bs)
            val l = FloatArray(bw * 3)
            val myLap = IntArray(lap.size)
            val myLum = IntArray(lum.size)
            val inv = 1f / (bs * bs)
            while (true) {
                val by = next.getAndIncrement()
                if (by >= bh - 1) break
                src.getPixels(rows, 0, w, 0, (by - 1) * bs, w, 3 * bs)
                java.util.Arrays.fill(l, 0f)
                for (r in 0 until 3 * bs) {
                    val o = (r / bs) * bw
                    for (x in 0 until bw * bs) l[o + x / bs] += luma(rows[r * w + x]) * inv
                }
                val gy = min(gh - 1, by * bs / cell) * gw
                for (x in 1 until bw - 1) {
                    val a = l[x - 1] - 2f * l[x] + l[x + 1]
                    val b = -2f * l[bw + x - 1] + 4f * l[bw + x] - 2f * l[bw + x + 1]
                    val c = l[2 * bw + x - 1] - 2f * l[2 * bw + x] + l[2 * bw + x + 1]
                    val ci = gy + min(gw - 1, x * bs / cell)
                    myLap[ci * 128 + min(127, (abs(a + b + c) * 2f).toInt())]++
                    myLum[ci * 64 + (l[bw + x].toInt() shr 2).coerceIn(0, 63)]++
                }
            }
            synchronized(lock) {
                for (i in lap.indices) lap[i] += myLap[i]
                for (i in lum.indices) lum[i] += myLum[i]
            }
        }
        val s = FloatArray(gw * gh)
        val pl = FloatArray(gw * gh)
        for (ci in 0 until gw * gh) {
            var n = 0
            for (v in 0 until 128) n += lap[ci * 128 + v]
            if (n == 0) { s[ci] = 0f; pl[ci] = 255f; continue }
            var acc = 0
            var q = 127
            for (v in 0 until 128) { acc += lap[ci * 128 + v]; if (acc >= n * 0.4f) { q = v; break } }
            // |N(0, 6 sigma)|: 40th percentile = 0.5244 * 6 sigma (bins are half levels)
            s[ci] = (q + 0.5f) * 0.5f / (0.5244f * 6f) * NOISE_SCALE
            acc = 0
            var p = 63
            for (v in 0 until 64) { acc += lum[ci * 64 + v]; if (acc >= n * 0.9f) { p = v; break } }
            pl[ci] = p * 4f + 2f
        }
        // median of 3x3 cells (cells full of text read too high); x20 because the median works on whole numbers
        val sm = median2D(FloatArray(s.size) { min(255f, s[it] * 20f) }, gw, gh, 1).also { for (i in it.indices) it[i] /= 20f }
        val rel = FloatArray(gw * gh) { sm[it] / pl[it].coerceAtLeast(20f) }.sorted()
        val level = rel[rel.size / 2]
        lastNoise = level
        return NoiseGrid(sm, pl, gw, gh, w, h, level)
    }

    /**
     * Edge-keeping "sigma" filter (Lee): every pixel becomes the mean colour of the 5x5 neighbours whose brightness
     * is within DN_K sigma of its own - the grain on the paper and inside the strokes is averaged away, the
     * stroke edges (far more than the grain apart) are not blurred. Returns [src] itself for a clean photo.
     */
    fun denoise(src: Bitmap, ng: NoiseGrid): Bitmap {
        if (!denoise || ng.level < NOISE_MIN) return src
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rows = 32
        val bs = noiseBlock(w, h)
        val r = 2 * bs               // 5 x 5 taps, bs pixels apart (the grain is bs pixels wide)
        val nBlocks = (h + rows - 1) / rows
        val nextBlock = java.util.concurrent.atomic.AtomicInteger(0)
        runParallel {
            val inBuf = IntArray(w * (rows + 2 * r))
            val lb = FloatArray(w * (rows + 2 * r))
            val outBuf = IntArray(w * rows)
            while (true) {
                val bi = nextBlock.getAndIncrement()
                if (bi >= nBlocks) break
                val y = bi * rows
                val n = min(rows, h - y)
                for (j in 0 until n + 2 * r) {
                    val ry = (y - r + j).coerceIn(0, h - 1)
                    src.getPixels(inBuf, j * w, w, 0, ry, w, 1)
                }
                for (i in 0 until w * (n + 2 * r)) lb[i] = luma(inBuf[i])
                for (j in 0 until n) {
                    val cy = y + j
                    for (x in 0 until w) {
                        val ci = (j + r) * w + x
                        val t = DN_K * ng.raw(x, cy)
                        val lc = lb[ci]
                        var sr = 0; var sg = 0; var sb = 0; var cnt = 0
                        for (dy in -r..r step bs) {
                            val row = (j + r + dy) * w
                            for (dx in -r..r step bs) {
                                val xx = (x + dx).coerceIn(0, w - 1)
                                if (abs(lb[row + xx] - lc) <= t) {
                                    val p = inBuf[row + xx]
                                    sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255; cnt++
                                }
                            }
                        }
                        outBuf[j * w + x] = (0xFF shl 24) or ((sr / cnt) shl 16) or ((sg / cnt) shl 8) or (sb / cnt)
                    }
                }
                out.setPixels(outBuf, 0, w, 0, y, w, n)
            }
        }
        return out
    }

    private fun median2D(a: FloatArray, w: Int, h: Int, r: Int): FloatArray = percentile2D(a, w, h, r, 0.5f)

    /** 2-D percentile over a (2r+1)^2 window, sliding 256-bin histogram (values 0..255). */
    private fun percentile2D(a: FloatArray, w: Int, h: Int, r: Int, pct: Float): FloatArray {
        val out = FloatArray(a.size)
        val q = IntArray(a.size) { a[it].toInt().coerceIn(0, 255) }
        val hist = IntArray(256)
        for (y in 0 until h) {
            java.util.Arrays.fill(hist, 0)
            val y0 = max(0, y - r)
            val y1 = min(h - 1, y + r)
            var cnt = 0
            for (yy in y0..y1) for (xx in 0..min(w - 1, r)) { hist[q[yy * w + xx]]++; cnt++ }
            for (x in 0 until w) {
                if (x > 0) {
                    val xr = x + r
                    val xl = x - r - 1
                    if (xr < w) for (yy in y0..y1) { hist[q[yy * w + xr]]++; cnt++ }
                    if (xl >= 0) for (yy in y0..y1) { hist[q[yy * w + xl]]--; cnt-- }
                }
                var acc = 0
                val half = max(1, (cnt * pct).roundToInt())
                var v = 0
                while (v < 255) {
                    acc += hist[v]
                    if (acc >= half) break
                    v++
                }
                out[y * w + x] = v.toFloat()
            }
        }
        return out
    }

    private fun backgroundMap(src: Bitmap): BgMap {
        val maxDim = bgDim
        val longest = max(src.width, src.height)
        val scale = if (longest > maxDim) maxDim.toFloat() / longest else 1f
        val sw = (src.width * scale).roundToInt().coerceAtLeast(16)
        val sh = (src.height * scale).roundToInt().coerceAtLeast(16)
        var cur = src
        while (cur.width / 2 >= sw * 2 && cur.height / 2 >= sh * 2) {
            val next = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
            if (cur !== src) cur.recycle()
            cur = next
        }
        val small = Bitmap.createScaledBitmap(cur, sw, sh, true)
        if (cur !== src && cur !== small) cur.recycle()
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        if (small !== src) small.recycle()

        var bgR = FloatArray(sw * sh) { ((px[it] shr 16) and 255).toFloat() }
        var bgG = FloatArray(sw * sh) { ((px[it] shr 8) and 255).toFloat() }
        var bgB = FloatArray(sw * sh) { (px[it] and 255).toFloat() }

        if (bgMode == 1) {
            // v2.9.0: edge-preserving paper map. A small dilation removes the text strokes, then a 2-D MEDIAN
            // removes what is left of words / thin bars while keeping SHARP shadow edges sharp (a median keeps a
            // step, a box blur smears it into a halo: the old map left a ghost of every hand / phone shadow).
            bgR = boxBlurSeparable(median2D(dilateF(bgR, sw, sh, bgDil), sw, sh, bgMed), sw, sh, 1)
            bgG = boxBlurSeparable(median2D(dilateF(bgG, sw, sh, bgDil), sw, sh, bgMed), sw, sh, 1)
            bgB = boxBlurSeparable(median2D(dilateF(bgB, sw, sh, bgDil), sw, sh, bgMed), sw, sh, 1)
            return BgMap(bgR, bgG, bgB, sw, sh)
        }
        // Morphological closing + box blur works better than a single coarse blur; it preserves
        // the paper tone while suppressing dark text and folds.
        bgR = boxBlurSeparable(dilateF(bgR, sw, sh, bgDil), sw, sh, bgBlur1)
        bgG = boxBlurSeparable(dilateF(bgG, sw, sh, bgDil), sw, sh, bgBlur1)
        bgB = boxBlurSeparable(dilateF(bgB, sw, sh, bgDil), sw, sh, bgBlur1)

        // A second light pass keeps the paper white without making the whole scan too flat.
        bgR = boxBlurSeparable(bgR, sw, sh, bgBlur2)
        bgG = boxBlurSeparable(bgG, sw, sh, bgBlur2)
        bgB = boxBlurSeparable(bgB, sw, sh, bgBlur2)

        return BgMap(bgR, bgG, bgB, sw, sh)
    }

    /** Black / white levels for auto-contrast (ignores extreme outliers). */
    private fun levels(src: Bitmap): Pair<Float, Float> {
        val sc = 300f / max(src.width, src.height)
        val small = if (sc < 1f) {
            Bitmap.createScaledBitmap(
                src,
                (src.width * sc).roundToInt().coerceAtLeast(1),
                (src.height * sc).roundToInt().coerceAtLeast(1),
                true
            )
        } else src
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        if (small !== src) small.recycle()
        val hist = IntArray(256)
        for (p in px) hist[luma(p).toInt().coerceIn(0, 255)]++
        val total = px.size
        fun pct(f: Float): Float {
            var acc = 0
            val target = (total * f).toInt()
            for (i in 0..255) {
                acc += hist[i]
                if (acc >= target) return i.toFloat()
            }
            return 255f
        }
        return Pair(pct(0.005f), pct(0.97f))
    }

    // v2.7.0 MAGIC tone curve / colour (tuned in tools/prototype/v2_7)
    @Volatile var MAGIC_BLACK = 0.25f
    @Volatile var MAGIC_WHITE = 0.82f
    @Volatile var MAGIC_CHROMA = 1.7f
    @Volatile var MAGIC_CDARK = 1.6f
    @Volatile var MAGIC_RED = 2.0f
    @Volatile var MAGIC_GAMMA = 0.95f
    @Volatile var MAGIC_SHARP = 0.55f
    @Volatile var GAIN_TARGET = 175f

    private val CONTRAST_LUT = FloatArray(256) { i ->
        if (i < 200) (200f * (i / 200f).pow(1.30f)).coerceIn(0f, 255f) else i.toFloat()
    }

    private fun sharpenCh(c: Int, u: Int, d: Int, l: Int, r: Int, shift: Int, amt: Float): Int {
        val cc = (c shr shift) and 255
        val avg = (4 * cc + ((u shr shift) and 255) + ((d shr shift) and 255) +
            ((l shr shift) and 255) + ((r shr shift) and 255)) / 8f
        return (cc + amt * (cc - avg)).toInt().coerceIn(0, 255)
    }

    // ---------- adaptive shadow strength ----------

    private fun smooth01(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private fun percentileOf(a: FloatArray, f: Float): Float {
        val c = a.copyOf()
        c.sort()
        return c[(c.size * f).toInt().coerceIn(0, c.size - 1)]
    }

    /** Paper colour (R, G, B) = 90th percentile of the illumination map. */
    private fun paperLevel(bg: BgMap): FloatArray =
        floatArrayOf(percentileOf(bg.r, 0.90f), percentileOf(bg.g, 0.90f), percentileOf(bg.b, 0.90f))

    /**
     * 0..1: how deep and how wide the shadows / uneven light on the page are, measured on the
     * illumination map (page interior only). 0 = even light, 1 = strong shadow.
     */
    private fun shadowStrength(bg: BgMap): Float {
        val n = bg.sw * bg.sh
        val lum = FloatArray(n) { bg.r[it] * 0.299f + bg.g[it] * 0.587f + bg.b[it] * 0.114f }
        val ref = percentileOf(lum, 0.90f).coerceAtLeast(30f)
        val mx = (bg.sw * 0.06f).toInt()
        val my = (bg.sh * 0.06f).toInt()
        val vals = ArrayList<Float>()
        for (yy in my until bg.sh - my) {
            for (xx in mx until bg.sw - mx) vals.add(lum[yy * bg.sw + xx] / ref)
        }
        if (vals.size < 20) return 0f
        val arr = vals.toFloatArray()
        arr.sort()
        val p10 = arr[(arr.size * 0.10f).toInt()]
        val p1 = arr[(arr.size * 0.01f).toInt()]
        val sev = 1f - (0.6f * p10 + 0.4f * p1)
        return smooth01((sev - 0.05f) / 0.20f)
    }

    // ---------- finger removal ----------

    /** Settings switch: whiten fingers that hold the page. */
    @Volatile
    var removeFingers: Boolean = true

    private class FingerMask(val a: FloatArray, val mw: Int, val mh: Int) {
        /** Bilinear alpha (0..1) at pixel (x, y) of a w x h page. */
        fun alphaAt(x: Int, y: Int, w: Int, h: Int): Float {
            val gx = ((x + 0.5f) * mw / w - 0.5f).coerceIn(0f, mw - 1.001f)
            val gy = ((y + 0.5f) * mh / h - 0.5f).coerceIn(0f, mh - 1.001f)
            val x0 = gx.toInt()
            val y0 = gy.toInt()
            val fx = gx - x0
            val fy = gy - y0
            val i = y0 * mw + x0
            val top = a[i] * (1f - fx) + a[i + 1] * fx
            val bot = a[i + mw] * (1f - fx) + a[i + mw + 1] * fx
            return top * (1f - fy) + bot * fy
        }
    }

    /** Warm hue (red..orange or pink), moderate saturation, not too dark or bright: skin of any tone. */
    private fun isSkin(p: Int): Boolean {
        val r = (p shr 16) and 255
        val g = (p shr 8) and 255
        val b = p and 255
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        if (mx < 64 || mx > 247) return false
        val d = (mx - mn).toFloat()
        val sat = d / mx
        if (sat < 0.18f || sat > 0.72f) return false
        var hue = when (mx) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        if (hue < 0f) hue += 360f
        return hue <= 40f || hue >= 335f
    }

    private fun morph3(m: BooleanArray, w: Int, h: Int, erode: Boolean): BooleanArray {
        val out = BooleanArray(m.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var all = true
                var any = false
                for (yy in max(0, y - 1)..min(h - 1, y + 1)) {
                    for (xx in max(0, x - 1)..min(w - 1, x + 1)) {
                        if (m[yy * w + xx]) any = true else all = false
                    }
                }
                out[y * w + x] = if (erode) all else any
            }
        }
        return out
    }

    /**
     * Finds skin-coloured blobs that touch the page border (thumbs / fingers holding the sheet).
     * Thin red or brown ink (removed by the opening), stamps inside the page, and yellowed or brown
     * paper (too much skin-like area overall) are left alone.
     */
    private fun detectFingers(src: Bitmap): FingerMask? {
        val longSide = max(src.width, src.height)
        if (longSide < 64) return null
        val sc = 200f / longSide
        val mw = (src.width * sc).roundToInt().coerceAtLeast(8)
        val mh = (src.height * sc).roundToInt().coerceAtLeast(8)
        var cur = src
        while (cur.width / 2 >= mw * 2 && cur.height / 2 >= mh * 2) {
            val next = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
            if (cur !== src) cur.recycle()
            cur = next
        }
        val small = Bitmap.createScaledBitmap(cur, mw, mh, true)
        if (cur !== src && cur !== small) cur.recycle()
        val px = IntArray(mw * mh)
        small.getPixels(px, 0, mw, 0, 0, mw, mh)
        if (small !== src) small.recycle()

        val total = mw * mh
        val skin = BooleanArray(total)
        var cnt = 0
        for (i in 0 until total) {
            val p = px[i]
            val r = (p shr 16) and 255
            val g = (p shr 8) and 255
            val b = p and 255
            val lum = r * 0.299f + g * 0.587f + b * 0.114f
            // Skin tone OR dark edge clamp/thumb obstruction (< 55 brightness)
            // skin, or a dark warm blob (a thumb in shadow). Dark neutral / bluish things - binding thread, clips,
            // punch holes - are part of the document and stay (v3.1: half of a thread used to be whitened).
            if (isSkin(p) || (lum < 55f && r >= b + 6)) {
                skin[i] = true
                cnt++
            }
        }
        val frac = cnt.toFloat() / total
        if (frac < 0.002f || frac > 0.30f) return null

        val opened = morph3(morph3(skin, mw, mh, true), mw, mh, false)
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        val keep = BooleanArray(total)
        var any = false
        val band = max(2, (0.03f * min(mw, mh)).toInt())
        for (s0 in 0 until total) {
            if (!opened[s0] || visited[s0]) continue
            var head = 0
            var tail = 0
            queue[tail++] = s0
            visited[s0] = true
            var minX = mw
            var maxX = 0
            var minY = mh
            var maxY = 0
            while (head < tail) {
                val i = queue[head++]
                val x = i % mw
                val y = i / mw
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                if (x > 0) { val n = i - 1; if (opened[n] && !visited[n]) { visited[n] = true; queue[tail++] = n } }
                if (x < mw - 1) { val n = i + 1; if (opened[n] && !visited[n]) { visited[n] = true; queue[tail++] = n } }
                if (y > 0) { val n = i - mw; if (opened[n] && !visited[n]) { visited[n] = true; queue[tail++] = n } }
                if (y < mh - 1) { val n = i + mw; if (opened[n] && !visited[n]) { visited[n] = true; queue[tail++] = n } }
            }
            val areaFrac = tail.toFloat() / total
            if (areaFrac < 0.002f || areaFrac > 0.12f) continue
            val touches = minX <= band || minY <= band || maxX >= mw - 1 - band || maxY >= mh - 1 - band
            if (!touches) continue
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            if (tail.toFloat() / (bw * bh) < 0.40f) continue
            for (k in 0 until tail) keep[queue[k]] = true
            any = true
        }
        if (!any) return null
        var grown = keep
        for (n in 0 until 3) grown = morph3(grown, mw, mh, false)
        var alpha = FloatArray(total) { if (grown[it]) 1f else 0f }
        alpha = boxBlurSeparable(alpha, mw, mh, 1)
        alpha = boxBlurSeparable(alpha, mw, mh, 1)
        return FingerMask(alpha, mw, mh)
    }


    // ---------- B&W (v2.8.0) ----------

    // v3.10: 0.14 -> 0.22 - thinner strokes, small loops of Sinhala handwriting stay open (no faint strokes lost)
    @Volatile var bwK = 0.22f
    @Volatile var bwWin = 22f   // window = short side / bwWin

    /**
     * v2.8.0 B&W: light correction (the same paper map as the colour filters), then a LOCAL adaptive
     * threshold (Sauvola: T = m * (1 + k * (s / R - 1)) over a window of ~1/22 of the page), then a soft
     * 1-2 px edge so strokes are crisp but not jagged.
     * The old version thresholded every pixel against one global curve, so tinted table cells,
     * highlighted areas and wrinkled / shaded paper became solid black patches. With a local threshold a
     * flat tinted area has no local contrast and turns white, while the text inside it stays black.
     * Coloured pens and stamps: the ink value is pulled towards the darkest channel, so light blue
     * ballpoint and red seals still come out black.
     */
    private fun processBW(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val bg = backgroundMap(src)
        val paper = paperLevel(bg)
        val paperL = (paper[0] * 0.299f + paper[1] * 0.587f + paper[2] * 0.114f).coerceAtLeast(30f)
        val gain = inkGainMap(src, bg, paper, paperL)
        val fingers = if (removeFingers) detectFingers(src) else null
        val sw = bg.sw
        val sh = bg.sh
        val x0 = IntArray(w)
        val fx = FloatArray(w)
        for (x in 0 until w) {
            val gx = ((x + 0.5f) * sw / w - 0.5f).coerceIn(0f, sw - 1.001f)
            x0[x] = gx.toInt()
            fx[x] = gx - x0[x]
        }
        // 1) light-corrected ink value, 0..255 (paper = 255), stored as bytes to keep memory low
        val v = ByteArray(w * h)
        parallelRange(h, 64) { yFrom, yTo ->
          val row = IntArray(w)
          for (y in yFrom until yTo) {
            src.getPixels(row, 0, w, 0, y, w, 1)
            val gy = ((y + 0.5f) * sh / h - 0.5f).coerceIn(0f, sh - 1.001f)
            val y0 = gy.toInt()
            val fy = gy - y0
            val rowA = y0 * sw
            val rowB = (y0 + 1) * sw
            for (x in 0 until w) {
                val xi = x0[x]
                val fxx = fx[x]
                fun bil(a: FloatArray): Float {
                    val t = a[rowA + xi] * (1 - fxx) + a[rowA + xi + 1] * fxx
                    val b = a[rowB + xi] * (1 - fxx) + a[rowB + xi + 1] * fxx
                    return t * (1 - fy) + b * fy
                }
                val bR = bil(bg.r)
                val bG = bil(bg.g)
                val bB = bil(bg.b)
                val bL = bR * 0.299f + bG * 0.587f + bB * 0.114f
                val wt = smooth01((abs(bL / paperL - 1f) - 0.04f) / 0.08f)
                val p = row[x]
                val nr = min(255f, ((p shr 16) and 255) / (paper[0] + (bR - paper[0]) * wt).coerceAtLeast(30f) * 255f)
                val ng = min(255f, ((p shr 8) and 255) / (paper[1] + (bG - paper[1]) * wt).coerceAtLeast(30f) * 255f)
                val nb = min(255f, (p and 255) / (paper[2] + (bB - paper[2]) * wt).coerceAtLeast(30f) * 255f)
                var l = nr * 0.299f + ng * 0.587f + nb * 0.114f
                var mn = min(nr, min(ng, nb))
                val sg = bil(gain)
                if (sg > 1.01f) {
                    l = (255f - (255f - l) * sg).coerceAtLeast(0f)
                    mn = (255f - (255f - mn) * sg).coerceAtLeast(0f)
                }
                var ink = min(l, 0.6f * l + 0.4f * mn)
                if (fingers != null) {
                    val fa = fingers.alphaAt(x, y, w, h)
                    if (fa > 0.01f) ink += (255f - ink) * fa
                }
                v[y * w + x] = ink.toInt().coerceIn(0, 255).toByte()
            }
          }
        }
        // 2) local mean / std on a 1/f grid (box filter), bilinear back to full size
        val f = max(1, min(w, h) / 600)
        val gw = (w + f - 1) / f
        val gh = (h + f - 1) / f
        val m1 = FloatArray(gw * gh)
        val m2 = FloatArray(gw * gh)
        parallelRange(gh, 16) { gFrom, gTo -> for (gy in gFrom until gTo) {
            for (gx in 0 until gw) {
                var s1 = 0f
                var s2 = 0f
                var n = 0
                for (yy in gy * f until min(h, gy * f + f)) {
                    for (xx in gx * f until min(w, gx * f + f)) {
                        val q = (v[yy * w + xx].toInt() and 255).toFloat()
                        s1 += q
                        s2 += q * q
                        n++
                    }
                }
                m1[gy * gw + gx] = s1 / n
                m2[gy * gw + gx] = s2 / n
            }
        } }
        val rad = max(2, ((min(w, h) / bwWin) / (2f * f)).roundToInt())
        val mean = boxBlurSeparable(m1, gw, gh, rad)
        val sq = boxBlurSeparable(m2, gw, gh, rad)
        val dev = FloatArray(gw * gh) { sqrt(max(0f, sq[it] - mean[it] * mean[it])) }
        // 3) Sauvola threshold with a soft edge
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val gx0 = IntArray(w)
        val gfx = FloatArray(w)
        for (x in 0 until w) {
            val gx = ((x + 0.5f) / f - 0.5f).coerceIn(0f, max(0f, gw - 1.001f))
            gx0[x] = gx.toInt()
            gfx[x] = gx - gx0[x]
        }
        val k = bwK
        parallelRange(h, 64) { yFrom, yTo ->
          val row = IntArray(w)
          for (y in yFrom until yTo) {
            val gy = ((y + 0.5f) / f - 0.5f).coerceIn(0f, max(0f, gh - 1.001f))
            val ya = gy.toInt()
            val yb = min(gh - 1, ya + 1)
            val fy = gy - ya
            for (x in 0 until w) {
                val xa = gx0[x]
                val xb = min(gw - 1, xa + 1)
                val fxx = gfx[x]
                val m = (mean[ya * gw + xa] * (1 - fxx) + mean[ya * gw + xb] * fxx) * (1 - fy) +
                    (mean[yb * gw + xa] * (1 - fxx) + mean[yb * gw + xb] * fxx) * fy
                val sd = (dev[ya * gw + xa] * (1 - fxx) + dev[ya * gw + xb] * fxx) * (1 - fy) +
                    (dev[yb * gw + xa] * (1 - fxx) + dev[yb * gw + xb] * fxx) * fy
                val q = (v[y * w + x].toInt() and 255).toFloat()
                var t = m * (1f + k * (sd / 128f - 1f))
                // flat areas (no local contrast): only clearly dark pixels are ink
                if (sd < 8f) t = min(t, 150f)
                // never call near-paper pixels ink, always call very dark pixels ink (solid areas)
                t = t.coerceIn(70f, 235f)
                val e = ((q - t) / 14f + 0.5f).coerceIn(0f, 1f)
                val o = (255f * e * e * (3f - 2f * e)).toInt()
                row[x] = (0xFF shl 24) or (o shl 16) or (o shl 8) or o
            }
            out.setPixels(row, 0, w, 0, y, w, 1)
          }
        }
        return out
    }

    /**
     * ENHANCE   : auto-levels (contrast stretch) + light sharpening, keeps colour
     * NO_SHADOW : shadow removal by dividing by the estimated paper brightness, whitens the page, keeps colour
     * MAGIC     : shadow removal + paper -> white, ink -> black (CamScanner "Magic Color")
     * BW        : shadow removal + sharpening + adaptive black/white (crisp text for printing / filing)
     */
    private fun process(src: Bitmap, mode: FilterMode, level: Int = 0, noise: NoiseGrid? = null): Bitmap {
        val w = src.width
        val h = src.height
        val useBg = true
        // v3.22: grain left after denoising (relative to the paper); null / clean photo = no noise handling
        val resid = if (noise == null || noise.level < NOISE_MIN) 0f else DN_RESID
        // Illumination map for every mode: it also tells how strong the shadows really are.
        val bg: BgMap = backgroundMap(src)
        val paper0 = paperLevel(bg)
        val gain = if (mode == FilterMode.MAGIC || mode == FilterMode.NO_SHADOW) inkGainMap(
            src, bg, paper0, (paper0[0] * 0.299f + paper0[1] * 0.587f + paper0[2] * 0.114f).coerceAtLeast(30f),
            fadedBoost = mode == FilterMode.MAGIC, level = level
        ) else null
        // v3.16 Magic strength: the tone curve's white point decides what turns into paper. Higher = faint
        // strokes survive (stronger), lower = more of the light grey (stains, show-through, shadow rests) goes white.
        val mWhite = MAGIC_WHITE + (if (level > 0) LEVEL_WHITE_UP else LEVEL_WHITE_DOWN) * level
        val mBlack = MAGIC_BLACK + (if (level > 0) LEVEL_BLACK_UP else LEVEL_BLACK_DOWN) * level
        val paper = paperLevel(bg)
        val paperL = (paper[0] * 0.299f + paper[1] * 0.587f + paper[2] * 0.114f).coerceAtLeast(30f)
        val strength = shadowStrength(bg)
        val fingers = if (removeFingers) detectFingers(src) else null
        var lo = 0f
        var hi = 255f
        var bwThreshold = 157.5f
        if (mode == FilterMode.ENHANCE || mode == FilterMode.BW) {
            val p = levels(src)
            lo = p.first
            hi = p.second
            if (mode == FilterMode.BW) {
                // binarisation is done per pixel from the local paper level (see BW branch);
                // the post-sharpen pass only re-smooths around mid-grey
                bwThreshold = 128f
            }
        }
        // ENHANCE works on the light-corrected image (paper = 255), so its black level is rescaled.
        val enhLo = (lo * 255f / paperL).coerceIn(0f, 160f)
        val levelScale = if (mode == FilterMode.ENHANCE) {
            255f / (255f - enhLo).coerceAtLeast(40f)
        } else {
            255f / (hi - lo).coerceAtLeast(40f)
        }
        val sw = bg.sw
        val sh = bg.sh
        val x0 = IntArray(w)
        val fx = FloatArray(w)
        if (useBg) {
            for (x in 0 until w) {
                val gx = ((x + 0.5f) * sw / w - 0.5f).coerceIn(0f, sw - 1.001f)
                x0[x] = gx.toInt()
                fx[x] = gx - x0[x]
            }
        }
        val baseSharp = when (mode) {
            FilterMode.BW -> 0.9f
            FilterMode.MAGIC -> MAGIC_SHARP // v2.7.0: luminance-only sharpen (see post pass), chroma is never sharpened
            FilterMode.ENHANCE -> 0.6f
            else -> 0.5f
        }
        // deeper shadows lose more edge contrast, so sharpen a little more (not for BW)
        val sharp = if (mode == FilterMode.BW) baseSharp else baseSharp * (0.8f + 0.4f * strength)

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rows = 32
        // v3.3: blocks of 32 rows are independent (each reads one extra row above and below), so they are spread
        // over all CPU cores. Every worker has its own buffers; the result is identical to the single-thread run.
        val nBlocks = (h + rows - 1) / rows
        val nextBlock = java.util.concurrent.atomic.AtomicInteger(0)
        runParallel {
          val inBuf = IntArray(w * (rows + 2))
          val tm = IntArray(w * (rows + 2))
          val outBuf = IntArray(w * rows)
          while (true) {
            val bi = nextBlock.getAndIncrement()
            if (bi >= nBlocks) break
            val y = bi * rows
            val n = min(rows, h - y)
            for (j in 0 until n + 2) {
                val ry = (y - 1 + j).coerceIn(0, h - 1)
                src.getPixels(inBuf, j * w, w, 0, ry, w, 1)
            }
            for (j in 0 until n + 2) {
                val ry = (y - 1 + j).coerceIn(0, h - 1)
                var y0 = 0
                var fy = 0f
                if (useBg) {
                    val gy = ((ry + 0.5f) * sh / h - 0.5f).coerceIn(0f, sh - 1.001f)
                    y0 = gy.toInt()
                    fy = gy - y0
                }
                val rowA = y0 * sw
                val rowB = (y0 + 1) * sw
                for (x in 0 until w) {
                    val i = j * w + x
                    val p = inBuf[i]
                    val r = (p shr 16) and 255
                    val g = (p shr 8) and 255
                    val b = p and 255

                    var normR = r.toFloat()
                    var normG = g.toFloat()
                    var normB = b.toFloat()
                    var lumScale = 1f
                    var sgUsed = 1f

                    if (useBg) {
                        val xi = x0[x]
                        val fxx = fx[x]

                        val topR = bg.r[rowA + xi] * (1 - fxx) + bg.r[rowA + xi + 1] * fxx
                        val botR = bg.r[rowB + xi] * (1 - fxx) + bg.r[rowB + xi + 1] * fxx
                        val bValR = (topR * (1 - fy) + botR * fy).coerceAtLeast(30f)

                        val topG = bg.g[rowA + xi] * (1 - fxx) + bg.g[rowA + xi + 1] * fxx
                        val botG = bg.g[rowB + xi] * (1 - fxx) + bg.g[rowB + xi + 1] * fxx
                        val bValG = (topG * (1 - fy) + botG * fy).coerceAtLeast(30f)

                        val topB = bg.b[rowA + xi] * (1 - fxx) + bg.b[rowA + xi + 1] * fxx
                        val botB = bg.b[rowB + xi] * (1 - fxx) + bg.b[rowB + xi + 1] * fxx
                        val bValB = (topB * (1 - fy) + botB * fy).coerceAtLeast(30f)

                        // Auto strength: a lighting variation below ~4% is ignored (the page is divided by one
                        // constant paper level, no halos); from ~12% it is corrected fully; in between it fades in.
                        val bL = bValR * 0.299f + bValG * 0.587f + bValB * 0.114f
                        val wt = smooth01((abs(bL / paperL - 1f) - 0.04f) / 0.08f)
                        // v2.9.0: shadows and uneven light change brightness but hardly the colour. Where the paper map
                        // is clearly COLOURED compared with the paper (a tinted table cell, a coloured box), it is
                        // content: only its brightness is corrected, its colour is kept.
                        val bLs = bL.coerceAtLeast(30f)
                        val cDist = max(abs(bValR / bLs - paper[0] / paperL), max(abs(bValG / bLs - paper[1] / paperL), abs(bValB / bLs - paper[2] / paperL)))
                        // v3.3.3: ...but a clearly DARKER area is a shadow, and shadows are often tinted (warm room
                        // light, light reflected from a coloured cloth). Keeping that tint turned shadowed paper into
                        // a yellow-green patch; a shadow gets its colour corrected like any other light falloff.
                        val shade = smooth01((0.90f - bL / paperL) / 0.12f)
                        val cw = max(1f - smooth01((cDist - 0.07f) / 0.08f), shade)
                        val lEff = (paperL + (bL - paperL) * wt) / paperL
                        val eR = ((paper[0] + (bValR - paper[0]) * wt) * cw + paper[0] * lEff * (1f - cw)).coerceAtLeast(30f)
                        val eG = ((paper[1] + (bValG - paper[1]) * wt) * cw + paper[1] * lEff * (1f - cw)).coerceAtLeast(30f)
                        val eB = ((paper[2] + (bValB - paper[2]) * wt) * cw + paper[2] * lEff * (1f - cw)).coerceAtLeast(30f)
                        normR = min(255f, (r / eR) * 255f)
                        normG = min(255f, (g / eG) * 255f)
                        normB = min(255f, (b / eB) * 255f)
                        lumScale = 255f / (paperL + (bL - paperL) * wt).coerceAtLeast(30f)
                        // v2.9.0: local ink level (washed-out print, ink inside shadows) stretched back to dark
                        var sg = if (gain == null) 1f else {
                            val tg = gain[rowA + xi] * (1 - fxx) + gain[rowA + xi + 1] * fxx
                            val bg2 = gain[rowB + xi] * (1 - fxx) + gain[rowB + xi + 1] * fxx
                            tg * (1 - fy) + bg2 * fy
                        }
                        // v3.22: the ink gain multiplies the grain too - limited so that it cannot print it as dots
                        if (noise != null && resid > 0f && sg > 1f) {
                            val g0 = resid * noise.raw(x, ry) * lumScale / 255f
                            if (g0 > 0f) sg = min(sg, max(1f, GN_MAX / g0))
                        }
                        sgUsed = max(1f, sg)
                        if (sg > 1.01f) {
                            normR = (255f - (255f - normR) * sg).coerceAtLeast(0f)
                            normG = (255f - (255f - normG) * sg).coerceAtLeast(0f)
                            normB = (255f - (255f - normB) * sg).coerceAtLeast(0f)
                        }
                    }

                    val normL = normR * 0.299f + normG * 0.587f + normB * 0.114f
                    // v3.22: the grain as it is now (after light correction and ink gain), 0..1 of white
                    val grain = if (resid == 0f || noise == null) 0f else resid * noise.raw(x, ry) * lumScale / 255f * sgUsed

                    var rr: Int
                    var gg: Int
                    var bb: Int
                    when (mode) {
                        FilterMode.NO_SHADOW -> {
                            var whiteGain = 0f
                            if (normL >= 195f) {
                                val t = ((normL - 195f) / 50f).coerceIn(0f, 1f)
                                whiteGain = t * t * (3f - 2f * t)
                            }
                            var finalR = normR + (255f - normR) * whiteGain
                            var finalG = normG + (255f - normG) * whiteGain
                            var finalB = normB + (255f - normB) * whiteGain

                            if (normL < 200f) {
                                val darkL = CONTRAST_LUT[normL.toInt().coerceIn(0, 255)]
                                val gain = darkL / max(normL, 1f)
                                finalR *= gain
                                finalG *= gain
                                finalB *= gain
                            }

                            val softGamma = if (normL < 160f) 1.18f else 1.04f
                            finalR = ((finalR / 255f).pow(softGamma) * 255f).coerceIn(0f, 255f)
                            finalG = ((finalG / 255f).pow(softGamma) * 255f).coerceIn(0f, 255f)
                            finalB = ((finalB / 255f).pow(softGamma) * 255f).coerceIn(0f, 255f)

                            rr = finalR.toInt().coerceIn(0, 255)
                            gg = finalG.toInt().coerceIn(0, 255)
                            bb = finalB.toInt().coerceIn(0, 255)
                        }
                        FilterMode.BW -> {
                            // v2.6.6: looser blue/red so light ballpoint & stamps stay solid black
                            val isBlue = (normB - normR > 3f) && (normB - normG > 1.5f)
                            val isRed  = (normR - normG > 7f) && (normR - normB > 7f)
                            val inkVal = when {
                                isBlue -> min(normL, normR * 0.68f + normL * 0.32f)
                                isRed  -> min(normL, normG * 0.62f + normB * 0.38f)
                                else   -> normL
                            }
                            // Soft sigmoid keeps faint headings & thin lines
                            val tt = ((inkVal - 155f) / 75f).coerceIn(0f, 1f)
                            val v = (255f * tt * tt * (3f - 2f * tt)).toInt()
                            rr = v; gg = v; bb = v
                        }
                        FilterMode.MAGIC -> {
                            // v2.7.0: soft, continuous, colour-preserving. No hard ink / halo / paper branches:
                            // the old branches cut the anti-aliased edge of every pen stroke, which gave
                            // thick, ragged, posterised handwriting.
                            //  - luminance goes through one smooth tone curve (paper -> 1, ink deepened)
                            //  - colour = the pixel's own chroma (value - luminance), boosted, and faded
                            //    to zero towards paper, so the paper is exactly white and the ink keeps its hue
                            val l0 = normL / 255f
                            val cr = (normR - normL) / 255f
                            val cg = (normG - normL) / 255f
                            val cb = (normB - normL) / 255f
                            // v3.1: coloured ink is light in brightness (a red pen, a faded purple stamp, light blue
                            // ballpoint) and used to be washed out with the paper. Its tone is now taken darker in
                            // proportion to how coloured the pixel is, so pale coloured writing survives and blue
                            // ink comes out as dark as in a real scan.
                            val cm0 = max(abs(cr), max(abs(cg), abs(cb)))
                            // red ink (reference numbers, corrections, seals) is the palest of all in brightness
                            val redW = smooth01((min(normR - normG, normR - normB) / 255f - 0.03f) / 0.05f)
                            val l = (l0 - (MAGIC_CDARK + MAGIC_RED * redW) * max(0f, cm0 - 0.03f)).coerceAtLeast(0f)
                            // v3.22: grainy paper (dim light, shadows) is whitened down to NW_K x the grain
                            val wEff = min(mWhite, max(mBlack + 0.3f, 1f - NW_K * grain))
                            val t = ((l - mBlack) / (wEff - mBlack)).coerceIn(0f, 1f)
                            val lOut = if (l >= wEff) 1f else t.pow(MAGIC_GAMMA)
                            // v2.8.0: chroma dead-zone. A weak colour cast on black print (warm light, cheap
                            // toner) is not ink colour: below ~4% it is dropped, so printed text is neutral
                            // black; real pen / stamp colours (usually > 10%) keep the full boost.
                            val cMag = max(abs(cr), max(abs(cg), abs(cb)))
                            // v3.3.3: the dead-zone grows inside shadows: the light correction amplifies camera colour
                            // noise there by the same factor it brightens the paper (speckled yellow-green shadows)
                            val amp = (lumScale * paperL / 255f).coerceIn(1f, 3f)
                            // v3.22: ...and colour weaker than the remaining grain is grain (green / purple blotches)
                            // ...and the ink gain stretches a weak paper tint (fluorescent light) just like the ink
                            val dz = max(0.035f * amp * min(sgUsed, CHROMA_GAIN_MAX), NC_K * grain)
                            val k = MAGIC_CHROMA * smooth01((0.93f - l) / 0.25f) * smooth01((cMag - dz) / (dz * 1.43f))
                            rr = ((lOut + cr * k) * 255f).toInt().coerceIn(0, 255)
                            gg = ((lOut + cg * k) * 255f).toInt().coerceIn(0, 255)
                            bb = ((lOut + cb * k) * 255f).toInt().coerceIn(0, 255)
                            if (lOut > 0.985f && k < 0.05f) { rr = 255; gg = 255; bb = 255 }
                        }
                        FilterMode.ENHANCE -> {
                            // colour-preserving: all three channels get the same light correction
                            val re = ((min(255f, r * lumScale) - enhLo) * levelScale).coerceIn(0f, 255f)
                            val ge = ((min(255f, g * lumScale) - enhLo) * levelScale).coerceIn(0f, 255f)
                            val be = ((min(255f, b * lumScale) - enhLo) * levelScale).coerceIn(0f, 255f)
                            val le = re * 0.299f + ge * 0.587f + be * 0.114f

                            // stronger text deepening when the capture had stronger shadows
                            val boost = if (le < 130f) 1.18f + 0.14f * strength else if (le > 210f) 0.96f else 1.08f
                            val rrF = ((re / 255f).pow(boost) * 255f).coerceIn(0f, 255f)
                            val ggF = ((ge / 255f).pow(boost) * 255f).coerceIn(0f, 255f)
                            val bbF = ((be / 255f).pow(boost) * 255f).coerceIn(0f, 255f)

                            if (le < 200f) {
                                val darkL = CONTRAST_LUT[le.toInt().coerceIn(0, 255)]
                                val gain = darkL / max(le, 1f)
                                rr = (rrF * gain).toInt().coerceIn(0, 255)
                                gg = (ggF * gain).toInt().coerceIn(0, 255)
                                bb = (bbF * gain).toInt().coerceIn(0, 255)
                            } else {
                                rr = rrF.toInt().coerceIn(0, 255)
                                gg = ggF.toInt().coerceIn(0, 255)
                                bb = bbF.toInt().coerceIn(0, 255)
                            }
                        }
                        else -> { rr = r; gg = g; bb = b }
                    }
                    if (fingers != null) {
                        val fa = fingers.alphaAt(x, ry, w, h)
                        if (fa > 0.01f) {
                            rr = (rr + (255 - rr) * fa).toInt().coerceIn(0, 255)
                            gg = (gg + (255 - gg) * fa).toInt().coerceIn(0, 255)
                            bb = (bb + (255 - bb) * fa).toInt().coerceIn(0, 255)
                        }
                    }
                    tm[i] = (rr shl 16) or (gg shl 8) or bb
                }
            }
            for (j in 1..n) {
                for (x in 0 until w) {
                    val c = tm[j * w + x]
                    val up = tm[(j - 1) * w + x]
                    val dn = tm[(j + 1) * w + x]
                    val lf = tm[j * w + max(x - 1, 0)]
                    val rt = tm[j * w + min(x + 1, w - 1)]
                    // v2.6.6: ultra-low sharpen on coloured ink + 4-neighbours
                    // to completely kill grey fringe under blue/red pen strokes.
                    val cr = (c shr 16) and 255
                    val cg = (c shr 8) and 255
                    val cb = c and 255
                    val cmax = max(cr, max(cg, cb))
                    val cmin = min(cr, min(cg, cb))
                    val cSat = if (cmax > 8) (cmax - cmin).toFloat() / cmax else 0f

                    fun isColouredPx(p: Int): Boolean {
                        val pr = (p shr 16) and 255
                        val pg = (p shr 8) and 255
                        val pb = p and 255
                        val pmx = max(pr, max(pg, pb))
                        val pmn = min(pr, min(pg, pb))
                        val d = pmx - pmn
                        // Looser so light-blue halo pixels also suppress sharpen
                        return pmx > 8 && d > 18 && (d.toFloat() / pmx > 0.12f)
                    }

                    val isColouredPixel = (cSat > 0.12f && (cmax - cmin) > 18) ||
                        isColouredPx(up) || isColouredPx(dn) ||
                        isColouredPx(lf) || isColouredPx(rt)

                    // 0.10x for coloured / halo neighbourhood (was 0.20)
                    // Black text and clean paper keep full sharpen
                    val amtForPixel = if (isColouredPixel) sharp * 0.10f else sharp

                    val o = (j - 1) * w + x
                    if (mode == FilterMode.MAGIC) {
                        // v2.7.0: sharpen luminance only, the same delta on R, G and B, so colour edges never get
                        // a grey fringe; the result may not overshoot the 4-neighbourhood by more than 4 levels
                        val lc = luma(c)
                        val lu = luma(up)
                        val ld = luma(dn)
                        val ll = luma(lf)
                        val lr = luma(rt)
                        val avgL = (4f * lc + lu + ld + ll + lr) / 8f
                        val hiL = max(max(lu, ld), max(max(ll, lr), lc)) + 4f
                        val loL = min(min(lu, ld), min(min(ll, lr), lc)) - 4f
                        val d = (lc + sharp * (lc - avgL)).coerceIn(loL, hiL) - lc
                        val mr = (cr + d).toInt().coerceIn(0, 255)
                        val mg = (cg + d).toInt().coerceIn(0, 255)
                        val mb = (cb + d).toInt().coerceIn(0, 255)
                        outBuf[o] = (0xFF shl 24) or (mr shl 16) or (mg shl 8) or mb
                        continue
                    }
                    val r2 = sharpenCh(c, up, dn, lf, rt, 16, amtForPixel)
                    if (mode == FilterMode.BW) {
                        val t = ((r2 - (bwThreshold - 36f)) / 72f).coerceIn(0f, 1f)
                        val v = (255f * t * t * (3f - 2f * t)).toInt()
                        outBuf[o] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                    } else {
                        val g2 = sharpenCh(c, up, dn, lf, rt, 8, amtForPixel)
                        val b2 = sharpenCh(c, up, dn, lf, rt, 0, amtForPixel)
                        outBuf[o] = (0xFF shl 24) or (r2 shl 16) or (g2 shl 8) or b2
                    }
                }
            }
            out.setPixels(outBuf, 0, w, 0, y, w, n)
          }
        }
        return out
    }

    // ---------- pages ----------

    /**
     * v2.8.0: the page as it will appear in the PDF. Order: manual rotation -> filter -> signature stamps.
     * No content-based auto-rotation any more: the v2.6.x detector turned correctly oriented pages
     * (forms, receipts) sideways or upside-down. Camera captures are now oriented from the phone's
     * orientation sensor at capture time (CameraScreen), which is reliable.
     * Stamps are drawn after the filter so B&W / Magic never alter the signature and finger
     * removal can never whiten it.
     */
    fun pageBitmap(page: PageItem, maxDim: Int, withFilter: Boolean = true, withStamps: Boolean = true): Bitmap? {
        var bm = loadOriented(page.basePath, maxDim) ?: return null
        bm = rotate(bm, page.rotation)
        if (withFilter) bm = applyFilter(bm, page.filter, page.magicLevel)
        if (withStamps && page.stamps.isNotEmpty()) {
            if (!bm.isMutable) {
                val c = bm.copy(Bitmap.Config.ARGB_8888, true)
                bm.recycle()
                bm = c
            }
            for (s in page.stamps) {
                val sig = BitmapFactory.decodeFile(s.sigPath) ?: continue
                drawStamp(bm, sig, s.fx, s.fy, s.fw)
                sig.recycle()
            }
        }
        return bm
    }

    /** Draws a signature centred at (fx, fy) (fractions of the page), fw = width as a fraction of the page width. */
    private fun drawStamp(out: Bitmap, sig: Bitmap, fx: Float, fy: Float, fw: Float) {
        val tw = fw * out.width
        val th = tw * sig.height / sig.width
        val cx = fx * out.width
        val cy = fy * out.height
        val dst = RectF(cx - tw / 2, cy - th / 2, cx + tw / 2, cy + th / 2)
        Canvas(out).drawBitmap(sig, null, dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }

    fun toJpeg(bm: Bitmap, quality: Int): ByteArray {
        val o = ByteArrayOutputStream(512 * 1024)
        bm.compress(Bitmap.CompressFormat.JPEG, quality, o)
        return o.toByteArray()
    }

    fun saveJpeg(bm: Bitmap, file: File, quality: Int) {
        FileOutputStream(file).use { bm.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    }
}
