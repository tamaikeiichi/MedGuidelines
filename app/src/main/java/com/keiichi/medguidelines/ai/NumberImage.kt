package com.keiichi.medguidelines.ai

import kotlin.math.ceil
import kotlin.math.floor

/** 手書きの数字を切り出した小さな画像（ARGB）と、読みやすくする処理 */
class NumberImage(val width: Int, val height: Int, val pixels: IntArray) {
    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private fun darkest(p: Int) = minOf((p shr 16) and 0xff, (p shr 8) and 0xff, p and 0xff)

    /** 紙の明るさのむらを消し、字だけを白地に残す。青いインクも黒くなるよう、最も暗い色成分を使う */
    fun inkOnly(): NumberImage {
        // 紙の明るさは、縮小した画像でまわりの中央値をとって求める
        val w = ceil(width / 4f).toInt()
        val h = ceil(height / 4f).toInt()
        val small = IntArray(w * h) { i ->
            var sum = 0
            var n = 0
            for (y in (i / w * 4) until minOf(height, i / w * 4 + 4)) for (x in (i % w * 4) until minOf(width, i % w * 4 + 4)) {
                sum += darkest(pixels[y * width + x]); n++
            }
            sum / n
        }
        val paper = IntArray(w * h)
        val histogram = IntArray(256)
        for (y in 0 until h) for (x in 0 until w) {
            histogram.fill(0)
            for (dy in -PAPER_RADIUS..PAPER_RADIUS) for (dx in -PAPER_RADIUS..PAPER_RADIUS) {
                histogram[small[(y + dy).coerceIn(0, h - 1) * w + (x + dx).coerceIn(0, w - 1)]]++
            }
            var left = (2 * PAPER_RADIUS + 1) * (2 * PAPER_RADIUS + 1) / 2
            var v = 0
            while (left >= histogram[v]) left -= histogram[v++]
            paper[y * w + x] = v
        }
        return NumberImage(width, height, IntArray(pixels.size) { i ->
            val background = paper[i / width / 4 * w + i % width / 4]
            val v = (255 - (background - darkest(pixels[i])) * 255 / 110).coerceIn(0, 255)
            (0xff shl 24) or (v shl 16) or (v shl 8) or v
        })
    }

    /** 字のある範囲（[inkOnly] のあとで使う）。記入欄の下線・上下の枠線と、小さなごみは除く。何も無ければ null */
    fun inkBounds(): Bounds? {
        val ink = BooleanArray(pixels.size) { (pixels[it] and 0xff) < 140 }
        removeRules(ink)
        val seen = BooleanArray(ink.size)
        val stack = IntArray(ink.size)
        var bounds: Bounds? = null
        for (start in ink.indices) {
            if (!ink[start] || seen[start]) continue
            var size = 1
            var count = 0
            var l = width; var t = height; var r = 0; var b = 0
            stack[0] = start
            seen[start] = true
            while (size > 0) {
                val p = stack[--size]
                val x = p % width
                val y = p / width
                count++
                l = minOf(l, x); t = minOf(t, y); r = maxOf(r, x + 1); b = maxOf(b, y + 1)
                for (ny in maxOf(0, y - 1)..minOf(height - 1, y + 1)) for (nx in maxOf(0, x - 1)..minOf(width - 1, x + 1)) {
                    val q = ny * width + nx
                    if (ink[q] && !seen[q]) { seen[q] = true; stack[size++] = q }
                }
            }
            if (b - t <= MIN_STROKE_HEIGHT || count <= MIN_STROKE_PIXELS) continue
            bounds = bounds?.let { Bounds(minOf(it.left, l), minOf(it.top, t), maxOf(it.right, r), maxOf(it.bottom, b)) }
                ?: Bounds(l, t, r, b)
        }
        return bounds
    }

    /** 横に長く続く線を消す（上下 2 画素のにじみも） */
    private fun removeRules(ink: BooleanArray) {
        val original = ink.copyOf()
        for (y in 0 until height) {
            var x = 0
            while (x < width) {
                val from = x
                while (x < width && original[y * width + x]) x++
                if (x - from >= RULE_LENGTH) {
                    for (ny in maxOf(0, y - 2)..minOf(height - 1, y + 2)) ink.fill(false, ny * width + from, ny * width + x)
                }
                x++
            }
        }
    }

    fun crop(left: Int, top: Int, right: Int, bottom: Int): NumberImage {
        val l = left.coerceIn(0, width - 1)
        val t = top.coerceIn(0, height - 1)
        val w = right.coerceIn(l + 1, width) - l
        val h = bottom.coerceIn(t + 1, height) - t
        return NumberImage(w, h, IntArray(w * h) { pixels[(t + it / w) * width + l + it % w] })
    }

    /** 右に傾いた字を起こす（下の行ほど右にずらす） */
    fun sheared(amount: Float): NumberImage {
        val w = width + (height * amount).toInt()
        return NumberImage(w, height, IntArray(w * height) { i ->
            val y = i / w
            val x = i % w - (y * amount).toInt()
            if (x in 0 until width) pixels[y * width + x] else -1
        })
    }

    /** 縮小は面積の平均で行う（画素を飛ばすと細い線が消える） */
    fun resized(newWidth: Int, newHeight: Int): NumberImage {
        val sx = width.toFloat() / newWidth
        val sy = height.toFloat() / newHeight
        return NumberImage(newWidth, newHeight, IntArray(newWidth * newHeight) { i ->
            val x0 = i % newWidth * sx
            val y0 = i / newWidth * sy
            val x1 = x0 + maxOf(sx, 1f)
            val y1 = y0 + maxOf(sy, 1f)
            var r = 0f; var g = 0f; var b = 0f; var total = 0f
            for (y in floor(y0).toInt() until minOf(height, ceil(y1).toInt())) {
                val wy = minOf(y + 1f, y1) - maxOf(y.toFloat(), y0)
                for (x in floor(x0).toInt() until minOf(width, ceil(x1).toInt())) {
                    val weight = wy * (minOf(x + 1f, x1) - maxOf(x.toFloat(), x0))
                    val p = pixels[y * width + x]
                    r += weight * ((p shr 16) and 0xff); g += weight * ((p shr 8) and 0xff); b += weight * (p and 0xff)
                    total += weight
                }
            }
            (0xff shl 24) or ((r / total).toInt() shl 16) or ((g / total).toInt() shl 8) or (b / total).toInt()
        })
    }

    private companion object {
        const val PAPER_RADIUS = 15
        const val RULE_LENGTH = 120
        const val MIN_STROKE_HEIGHT = 20
        const val MIN_STROKE_PIXELS = 60
    }
}
