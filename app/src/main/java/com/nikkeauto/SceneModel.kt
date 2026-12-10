package com.nikkeauto

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * 大地圖的物件辨識模型（YOLO11n），來自 NIKKEAutoScript 的資源倉庫（作者 megumiss），原樣使用。
 * 認得：部隊箭頭、收集品提示、機關（未踩／已踩）、電梯起點／終點、光幕、光幕立柱、怪的腳圈。
 *
 * 模型原本給電腦版 1776×999 畫面用。手機畫面（短邊 720）縮成 0.62 倍時，物件大小和電腦版接近；
 * 直屏縮完約 446×1012，剛好放進 1792×1024 的輸入；更長的畫面切成幾段左右並排。
 */
object SceneModel {
    private const val IW = 1792
    private const val IH = 1024
    private const val SCALE = 0.62f
    private const val NMS_IOU = 0.45f

    data class Det(val label: String, val conf: Float, val box: RectF) {
        val cx get() = box.centerX()
        val cy get() = box.centerY()
    }

    private var assets: AssetManager? = null
    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var labels: List<String> = emptyList()
    private var thresholds: Map<String, Float> = emptyMap()
    private var failed = false
    /** 載入失敗的原因。 */
    @Volatile var lastError = ""
        private set
    private var input: FloatBuffer? = null
    private val canvasBmp by lazy { Bitmap.createBitmap(IW, IH, Bitmap.Config.ARGB_8888) }
    private val pixels by lazy { IntArray(IW * IH) }

    /** 最近一次辨識的畫面與結果；同一張畫面不重複跑。 */
    private var lastBmp: Bitmap? = null
    private var lastDets: List<Det> = emptyList()

    /** 上一次辨識花的時間（毫秒），寫日誌用。 */
    @Volatile var lastMs = 0L
        private set

    fun init(am: AssetManager) { assets = am }

    @Synchronized
    private fun ensure(): Boolean {
        if (session != null) return true
        if (failed) return false
        val am = assets ?: return false
        return try {
            val meta = JSONObject(am.open("models/campaign/scene.json").bufferedReader().readText())
            val arr = meta.getJSONArray("labels")
            labels = List(arr.length()) { arr.getString(it) }
            val th = meta.getJSONObject("thresholds")
            thresholds = labels.associateWith { th.optDouble(it, 0.5).toFloat() }
            val bytes = am.open("models/campaign/scene.onnx").use { it.readBytes() }
            val e = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) }
            session = e.createSession(bytes, opts)
            env = e
            input = ByteBuffer.allocateDirect(4 * 3 * IW * IH).order(ByteOrder.nativeOrder()).asFloatBuffer()
            true
        } catch (t: Throwable) {
            failed = true
            lastError = t.toString().take(120)
            false
        }
    }

    /** 模型能不能用（第一次會載入，約 1 秒）。 */
    fun available(): Boolean = ensure()

    /** 在「短邊 720」的畫面上辨識，回傳的座標也在這個畫面上。 */
    @Synchronized
    fun detect(bmp: Bitmap): List<Det> {
        if (bmp === lastBmp) return lastDets
        if (!ensure()) return emptyList()
        val t0 = System.currentTimeMillis()
        val sess = session ?: return emptyList()
        val buf = input ?: return emptyList()

        // 1. 縮小、切段、貼到灰底畫布
        val sw = (bmp.width * SCALE).toInt()
        val sh = (bmp.height * SCALE).toInt()
        val c = Canvas(canvasBmp)
        c.drawColor(Color.rgb(114, 114, 114))
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        data class Seg(val x: Int, val y0: Int)
        val segs = ArrayList<Seg>()
        var x = 0; var y0 = 0
        while (y0 < sh && x + min(sw, IW) <= IW) {
            val segH = min(IH, sh - y0)
            val src = Rect(0, (y0 / SCALE).toInt(), bmp.width, ((y0 + segH) / SCALE).toInt().coerceAtMost(bmp.height))
            c.drawBitmap(bmp, src, Rect(x, 0, x + min(sw, IW), segH), paint)
            segs += Seg(x, y0)
            if (y0 + segH >= sh) break
            x += sw; y0 += IH - 100
        }

        // 2. 轉成 RGB /255、NCHW
        canvasBmp.getPixels(pixels, 0, IW, 0, 0, IW, IH)
        buf.rewind()
        val plane = IW * IH
        for (i in 0 until plane) {
            val p = pixels[i]
            buf.put(i, ((p shr 16) and 0xff) / 255f)
            buf.put(plane + i, ((p shr 8) and 0xff) / 255f)
            buf.put(2 * plane + i, (p and 0xff) / 255f)
        }
        buf.rewind()

        // 3. 推論；輸出 [1, 4+類別數, N]，框是輸入畫布上的 cx, cy, w, h
        val raw = ArrayList<Det>()
        OnnxTensor.createTensor(env, buf, longArrayOf(1, 3, IH.toLong(), IW.toLong())).use { tensor ->
            sess.run(mapOf(sess.inputNames.first() to tensor)).use { res ->
                @Suppress("UNCHECKED_CAST")
                val out = (res[0].value as Array<Array<FloatArray>>)[0]
                val n = out[0].size
                val nc = labels.size
                for (i in 0 until n) {
                    var best = 0; var bestS = out[4][i]
                    for (k in 1 until nc) if (out[4 + k][i] > bestS) { bestS = out[4 + k][i]; best = k }
                    val name = labels[best]
                    if (bestS < (thresholds[name] ?: 0.5f)) continue
                    val cx = out[0][i]; val cy = out[1][i]; val w = out[2][i]; val h = out[3][i]
                    val seg = segs.firstOrNull { cx >= it.x && cx < it.x + sw } ?: continue
                    val ox = (cx - seg.x) / SCALE
                    val oy = (cy + seg.y0) / SCALE
                    val hw = w / SCALE / 2; val hh = h / SCALE / 2
                    raw += Det(name, bestS, RectF(ox - hw, oy - hh, ox + hw, oy + hh))
                }
            }
        }

        // 4. 同類別 NMS
        val keep = ArrayList<Det>()
        for (d in raw.sortedByDescending { it.conf }) {
            if (keep.none { it.label == d.label && iou(it.box, d.box) > NMS_IOU }) keep += d
        }
        lastBmp = bmp
        lastDets = keep
        lastMs = System.currentTimeMillis() - t0
        return keep
    }

    private fun iou(a: RectF, b: RectF): Float {
        val ix = max(0f, min(a.right, b.right) - max(a.left, b.left))
        val iy = max(0f, min(a.bottom, b.bottom) - max(a.top, b.top))
        val inter = ix * iy
        val u = a.width() * a.height() + b.width() * b.height() - inter
        return if (u <= 0f) 0f else inter / u
    }
}
