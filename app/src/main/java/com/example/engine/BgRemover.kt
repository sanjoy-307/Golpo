package com.example.engine

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max

/**
 * Flood-fill background remover that fixes the HTML prototype's stack-overflow / duplicate-push bug:
 * - Marks `seen` BEFORE pushing to the queue (each pixel is visited at most once)
 * - Uses an iterative IntArray queue instead of recursion
 * - Scales oversized images down to <= maxDimension px to keep memory bounded
 */
object BgRemover {

    fun removeSolidBackground(
        source: Bitmap,
        tolerance: Int = 42,
        maxDimension: Int = 1024
    ): Bitmap {
        val scaled = scaleDownIfNeeded(source, maxDimension)
        val w = scaled.width
        val h = scaled.height
        val result = scaled.copy(Bitmap.Config.ARGB_8888, true)
        if (w < 2 || h < 2) return result

        val pixels = IntArray(w * h)
        result.getPixels(pixels, 0, w, 0, 0, w, h)

        val seen = BooleanArray(w * h)
        val queue = IntArray(w * h)
        val tol = tolerance.coerceIn(5, 160)

        // Seed from the 4 corners using their own colors so slightly graded backdrops work well
        val cornerSeeds = intArrayOf(
            0,
            w - 1,
            (h - 1) * w,
            (h - 1) * w + (w - 1)
        )

        for (seed in cornerSeeds) {
            if (seen[seed]) continue
            val seedColor = pixels[seed]
            if (Color.alpha(seedColor) < 20) continue
            val sr = Color.red(seedColor)
            val sg = Color.green(seedColor)
            val sb = Color.blue(seedColor)

            var head = 0
            var tail = 0
            seen[seed] = true // Mark seen on PUSH
            queue[tail++] = seed

            while (head < tail) {
                val idx = queue[head++]
                val px = pixels[idx]
                val a = Color.alpha(px)
                if (a < 10) continue

                val dr = abs(Color.red(px) - sr)
                val dg = abs(Color.green(px) - sg)
                val db = abs(Color.blue(px) - sb)
                val dist = max(dr, max(dg, db))

                if (dist <= tol) {
                    // Feather alpha slightly near tolerance boundary for smoother edges
                    val newAlpha = if (dist > tol - 12) {
                        ((dist - (tol - 12)) * 21).coerceIn(0, 180)
                    } else 0
                    pixels[idx] = Color.argb(newAlpha, Color.red(px), Color.green(px), Color.blue(px))

                    val x = idx % w
                    val y = idx / w
                    if (x > 0) {
                        val n = idx - 1
                        if (!seen[n]) {
                            seen[n] = true
                            queue[tail++] = n
                        }
                    }
                    if (x + 1 < w) {
                        val n = idx + 1
                        if (!seen[n]) {
                            seen[n] = true
                            queue[tail++] = n
                        }
                    }
                    if (y > 0) {
                        val n = idx - w
                        if (!seen[n]) {
                            seen[n] = true
                            queue[tail++] = n
                        }
                    }
                    if (y + 1 < h) {
                        val n = idx + w
                        if (!seen[n]) {
                            seen[n] = true
                            queue[tail++] = n
                        }
                    }
                }
            }
        }

        result.setPixels(pixels, 0, w, 0, 0, w, h)
        if (scaled !== source && scaled !== result) {
            scaled.recycle()
        }
        return result
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxDim: Int): Bitmap {
        val largest = max(source.width, source.height)
        if (largest <= maxDim) return source
        val scale = maxDim.toFloat() / largest.toFloat()
        val newW = (source.width * scale).toInt().coerceAtLeast(1)
        val newH = (source.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, newW, newH, true)
    }
}
