package com.keiichi.medguidelines.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.keiichi.medguidelines.data.HandwritingRegion
import java.nio.FloatBuffer
import kotlin.math.roundToInt

/**
 * 手書きの数字を読む。ML Kit は手書きの数字をほとんど読めないので、値の書かれる場所だけを切り出し、
 * PP-OCRv5 の文字認識（数字と小数点だけに絞ったもの、assets/handwriting）で何通りかに読む。
 */
object HandwrittenNumberReader {
    /** 項目名の字がこの高さになるように縮尺をそろえる（下の画素数はこの大きさでの値） */
    private const val LABEL_HEIGHT = 56f
    private const val INPUT_HEIGHT = 48
    private const val INPUT_MIN_WIDTH = 320
    private const val CHARACTERS = "0123456789."

    private var session: OrtSession? = null

    @Synchronized
    private fun session(context: Context): OrtSession = session ?: OrtEnvironment.getEnvironment().createSession(
        context.assets.open("handwriting/digits.onnx").use { it.readBytes() },
        OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) },
    ).also { session = it }

    /** 何通りかの読み。何も書かれていなければ空 */
    fun read(context: Context, photo: Bitmap, region: HandwritingRegion): List<String> {
        val session = session(context)
        return variants(crop(photo, region)).map { recognize(session, it) }
    }

    /** 傾きを直して切り出す */
    private fun crop(photo: Bitmap, region: HandwritingRegion): NumberImage {
        val scale = LABEL_HEIGHT / region.textHeight
        val width = ((region.right - region.left) * scale).roundToInt().coerceIn(1, 2000)
        val height = ((region.bottom - region.top) * scale).roundToInt().coerceIn(1, 400)
        fun y(x: Float) = region.centerY + region.slope * (x - region.centerX)
        val (l, r) = region.left to region.right
        val matrix = Matrix().apply {
            setPolyToPoly(
                floatArrayOf(l, y(l) + region.top, r, y(r) + region.top, l, y(l) + region.bottom), 0,
                floatArrayOf(0f, 0f, width.toFloat(), 0f, 0f, height.toFloat()), 0, 3
            )
        }
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(out).apply { drawColor(android.graphics.Color.WHITE) }.drawBitmap(photo, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        val pixels = IntArray(width * height)
        out.getPixels(pixels, 0, width, 0, 0, width, height)
        out.recycle()
        return NumberImage(width, height, pixels)
    }

    private fun variants(raw: NumberImage): List<NumberImage> {
        val ink = raw.inkOnly()
        val b = ink.inkBounds() ?: return emptyList()
        fun NumberImage.around(padding: Float): NumberImage {
            val pad = ((b.bottom - b.top) * padding).toInt()
            return crop(b.left - 2 * pad, b.top - pad, b.right + 2 * pad, b.bottom + pad)
        }
        return listOf(
            raw, ink, raw.around(0.12f), ink.around(0.12f), raw.around(0.3f), ink.around(0.3f), ink.around(0.3f).sheared(0.25f),
        )
    }

    private fun recognize(session: OrtSession, image: NumberImage): String {
        val width = (image.width * INPUT_HEIGHT / image.height).coerceAtLeast(8)
        val small = image.resized(width, INPUT_HEIGHT)
        val padded = maxOf(width, INPUT_MIN_WIDTH)
        val plane = padded * INPUT_HEIGHT
        val input = FloatArray(3 * plane) // 余白は 0（中間の灰色）
        for (y in 0 until INPUT_HEIGHT) for (x in 0 until width) {
            val p = small.pixels[y * width + x]
            // モデルの色の順は B, G, R
            for (c in 0..2) input[c * plane + y * padded + x] = ((p shr (8 * c)) and 0xff) / 127.5f - 1f
        }
        val shape = longArrayOf(1, 3, INPUT_HEIGHT.toLong(), padded.toLong())
        return OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), FloatBuffer.wrap(input), shape).use { tensor ->
            session.run(mapOf(session.inputNames.first() to tensor)).use { result ->
                @Suppress("UNCHECKED_CAST")
                decode((result[0].value as Array<Array<FloatArray>>)[0])
            }
        }
    }

    /** CTC: 続く同じ文字は 1 つにまとめ、0（空白）を除く */
    private fun decode(steps: Array<FloatArray>): String = buildString {
        var previous = 0
        for (step in steps) {
            val best = step.indices.maxBy { step[it] }
            if (best != 0 && best != previous) append(CHARACTERS[best - 1])
            previous = best
        }
    }
}
