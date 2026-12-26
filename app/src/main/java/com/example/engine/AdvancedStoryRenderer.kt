package com.example.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.domain.BoardComparison
import com.example.domain.CartoonScene
import com.example.domain.VisualCallout
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Modular visual storytelling & explainer renderer extending Golpokar beyond basic
 * character scenes: new worlds, animated mystery/science props, directional force/flow
 * arrows, in-world Bengali signboards, comparison boards, PIP zoom callouts, and
 * flashback/cliffhanger/mystery cinematic treatments.
 */
object AdvancedStoryRenderer {

    private fun parseColorSafe(hex: String, fallback: Int): Int = try {
        Color.parseColor(hex.trim())
    } catch (_: Exception) {
        fallback
    }

    fun isIndoorWorld(loc: String): Boolean =
        loc == "room" || loc == "office" || loc == "lab" || loc == "classroom" || loc == "portal" || loc == "underground"

    fun drawWorldBackground(
        canvas: Canvas,
        w: Float,
        h: Float,
        loc: String,
        moodId: String,
        horizon: Float,
        t: Float,
        paint: Paint
    ): Boolean {
        val isNight = moodId == "night"
        when (loc) {
            "lab" -> {
                // Bright clean science/solar lab with tiled wall, workbench, and bubbling flasks
                val wallGrad = LinearGradient(0f, 0f, 0f, horizon, Color.parseColor("#E3F2FD"), Color.parseColor("#B8D9EE"), Shader.TileMode.CLAMP)
                paint.shader = wallGrad
                canvas.drawRect(0f, 0f, w, horizon, paint)
                paint.shader = null
                paint.color = Color.argb(38, 25, 95, 140)
                val tileW = w / 10f
                for (i in 0..10) canvas.drawLine(i * tileW, 0f, i * tileW, horizon, paint)
                // Floor
                paint.color = Color.parseColor("#CFD8DC")
                canvas.drawRect(0f, horizon, w, h, paint)
                paint.color = Color.parseColor("#90A4AE")
                canvas.drawRect(0f, horizon - 10f, w, horizon + 6f, paint)
                // Window showing sky + sun
                paint.color = Color.parseColor("#455A64")
                canvas.drawRoundRect(RectF(w * 0.08f, h * 0.14f, w * 0.34f, h * 0.44f), 10f, 10f, paint)
                paint.color = if (isNight) Color.parseColor("#1A237E") else Color.parseColor("#81D4FA")
                canvas.drawRoundRect(RectF(w * 0.095f, h * 0.155f, w * 0.325f, h * 0.425f), 6f, 6f, paint)
                if (!isNight) {
                    paint.color = Color.parseColor("#FFD54F")
                    canvas.drawCircle(w * 0.25f, h * 0.24f, min(w, h) * 0.045f, paint)
                }
                // Science shelf & glowing solar/battery flasks on right
                paint.color = Color.parseColor("#37474F")
                canvas.drawRect(w * 0.60f, h * 0.32f, w * 0.92f, h * 0.34f, paint)
                val flaskColors = intArrayOf(Color.parseColor("#00E676"), Color.parseColor("#29B6F6"), Color.parseColor("#FFB300"))
                flaskColors.forEachIndexed { i, col ->
                    val fx = w * (0.67f + i * 0.09f)
                    val fy = h * 0.32f
                    paint.color = Color.argb(210, 255, 255, 255)
                    canvas.drawRoundRect(RectF(fx - 12f, fy - 42f, fx + 12f, fy), 6f, 6f, paint)
                    paint.color = col
                    val lvl = 16f + (sin(t * 3.0 + i * 1.4).toFloat() + 1f) * 5f
                    canvas.drawRoundRect(RectF(fx - 10f, fy - lvl, fx + 10f, fy - 2f), 4f, 4f, paint)
                }
                // Energy monitor console
                paint.color = Color.parseColor("#263238")
                canvas.drawRoundRect(RectF(w * 0.42f, h * 0.24f, w * 0.56f, h * 0.42f), 8f, 8f, paint)
                paint.color = Color.parseColor("#00E5FF")
                canvas.drawRoundRect(RectF(w * 0.435f, h * 0.26f, w * 0.545f, h * 0.40f), 4f, 4f, paint)
                return true
            }

            "classroom" -> {
                val wallGrad = LinearGradient(0f, 0f, 0f, horizon, Color.parseColor("#FFF8E1"), Color.parseColor("#F0E4C8"), Shader.TileMode.CLAMP)
                paint.shader = wallGrad
                canvas.drawRect(0f, 0f, w, horizon, paint)
                paint.shader = null
                paint.color = Color.parseColor("#D2A679")
                canvas.drawRect(0f, horizon, w, h, paint)
                paint.color = Color.parseColor("#B0855A")
                canvas.drawRect(0f, horizon - 12f, w, horizon + 4f, paint)
                // Big presentation board frame
                paint.color = Color.parseColor("#3E2723")
                canvas.drawRoundRect(RectF(w * 0.12f, h * 0.11f, w * 0.88f, h * 0.50f), 14f, 14f, paint)
                paint.color = Color.parseColor("#1B3B4B")
                canvas.drawRoundRect(RectF(w * 0.14f, h * 0.13f, w * 0.86f, h * 0.48f), 10f, 10f, paint)
                // Subtle overhead projector silhouette
                paint.color = Color.parseColor("#2C3E50")
                canvas.drawRect(w * 0.49f, 0f, w * 0.51f, h * 0.06f, paint)
                canvas.drawRoundRect(RectF(w * 0.44f, h * 0.05f, w * 0.56f, h * 0.095f), 6f, 6f, paint)
                return true
            }

            "portal" -> {
                // Atmospheric twilight chamber with ancient glowing archway portal
                val bgGrad = LinearGradient(0f, 0f, 0f, h, Color.parseColor("#12132B"), Color.parseColor("#271F4F"), Shader.TileMode.CLAMP)
                paint.shader = bgGrad
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
                paint.color = Color.parseColor("#1F1B38")
                canvas.drawRect(0f, horizon, w, h, paint)
                // Stone archway & swirling glowing mystery portal
                val px = w * 0.50f
                val archTop = h * 0.14f
                val archW = min(w, h) * 0.44f
                val pulse = 0.88f + sin(t * 2.8f) * 0.12f
                val glow = RadialGradient(
                    px, horizon - archW * 0.48f, archW * 0.95f * pulse,
                    intArrayOf(Color.argb(190, 64, 224, 255), Color.argb(95, 138, 92, 246), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
                paint.shader = glow
                canvas.drawCircle(px, horizon - archW * 0.48f, archW * 0.95f * pulse, paint)
                paint.shader = null
                paint.color = Color.parseColor("#4A4468")
                canvas.drawRoundRect(RectF(px - archW * 0.58f, archTop, px + archW * 0.58f, horizon + 12f), archW * 0.55f, archW * 0.55f, paint)
                val innerGrad = LinearGradient(px, archTop + 20f, px, horizon, Color.parseColor("#00E5FF"), Color.parseColor("#7C4DFF"), Shader.TileMode.CLAMP)
                paint.shader = innerGrad
                canvas.drawRoundRect(RectF(px - archW * 0.42f, archTop + 22f, px + archW * 0.42f, horizon + 6f), archW * 0.42f, archW * 0.42f, paint)
                paint.shader = null
                // Swirling runes/rings inside portal
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3f
                paint.color = Color.argb(165, 255, 255, 255)
                for (r in 1..3) {
                    val rad = archW * 0.10f * r + sin(t * 3f + r) * 5f
                    canvas.drawCircle(px, horizon - archW * 0.42f, rad, paint)
                }
                paint.style = Paint.Style.FILL
                return true
            }

            "underground" -> {
                val bgGrad = LinearGradient(0f, 0f, 0f, h, Color.parseColor("#1D1B2A"), Color.parseColor("#2E2334"), Shader.TileMode.CLAMP)
                paint.shader = bgGrad
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
                // Cavern ceiling stalactites
                paint.color = Color.parseColor("#3B3142")
                for (i in 0..7) {
                    val sx = w * (0.06f + i * 0.13f)
                    val sh = h * (0.10f + (i % 3) * 0.05f)
                    val tri = Path().apply {
                        moveTo(sx - w * 0.05f, 0f)
                        lineTo(sx + w * 0.05f, 0f)
                        lineTo(sx, sh)
                        close()
                    }
                    canvas.drawPath(tri, paint)
                }
                // Ground
                paint.color = Color.parseColor("#3E323B")
                canvas.drawRect(0f, horizon, w, h, paint)
                // Glowing cyan/emerald crystals
                val crystalXs = floatArrayOf(0.14f, 0.20f, 0.80f, 0.87f)
                crystalXs.forEachIndexed { idx, frac ->
                    val cx = w * frac
                    val ch = h * (0.14f + (idx % 2) * 0.06f)
                    val g = RadialGradient(cx, horizon - ch * 0.5f, ch * 0.9f, Color.argb(120, 0, 229, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                    paint.shader = g
                    canvas.drawCircle(cx, horizon - ch * 0.5f, ch * 0.9f, paint)
                    paint.shader = null
                    paint.color = if (idx % 2 == 0) Color.parseColor("#00E5FF") else Color.parseColor("#69F0AE")
                    val shard = Path().apply {
                        moveTo(cx - 12f, horizon + 6f)
                        lineTo(cx, horizon - ch)
                        lineTo(cx + 12f, horizon + 6f)
                        close()
                    }
                    canvas.drawPath(shard, paint)
                }
                return true
            }

            "rooftop" -> {
                // Distant sunlit/twilight city skyline + solar rooftop terrace
                paint.color = if (isNight) Color.parseColor("#1D2642") else Color.parseColor("#8CA6C1")
                for (i in 0..8) {
                    val bx = i * (w / 8.5f)
                    val bw = w / 10f
                    val bh = h * (0.18f + ((i * 37) % 10) * 0.015f)
                    canvas.drawRect(bx, horizon - bh, bx + bw, horizon, paint)
                    if (isNight) {
                        paint.color = Color.parseColor("#FFE082")
                        canvas.drawRect(bx + 8f, horizon - bh + 12f, bx + 16f, horizon - bh + 22f, paint)
                        paint.color = Color.parseColor("#1D2642")
                    }
                }
                // Parapet wall & terrace floor
                paint.color = Color.parseColor("#F5CBA7")
                canvas.drawRect(0f, horizon - 18f, w, horizon + 6f, paint)
                paint.color = Color.parseColor("#D5C4B2")
                canvas.drawRect(0f, horizon + 6f, w, h, paint)
                // Sleek angled solar panel array on rooftop
                val px = w * 0.52f
                val py = horizon - 4f
                paint.color = Color.parseColor("#37474F")
                canvas.drawRect(px - 68f, py - 4f, px - 58f, py + 26f, paint)
                canvas.drawRect(px + 58f, py - 4f, px + 68f, py + 26f, paint)
                val panelPath = Path().apply {
                    moveTo(px - 96f, py)
                    lineTo(px + 96f, py)
                    lineTo(px + 72f, py - 58f)
                    lineTo(px - 72f, py - 58f)
                    close()
                }
                paint.color = Color.parseColor("#1565C0")
                canvas.drawPath(panelPath, paint)
                paint.color = Color.argb(140, 144, 202, 249)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2.5f
                canvas.drawPath(panelPath, paint)
                for (gx in -2..2) {
                    canvas.drawLine(px + gx * 28f, py, px + gx * 21f, py - 58f, paint)
                }
                paint.style = Paint.Style.FILL
                // Animated solar shimmer
                val shimmerX = px - 55f + ((t * 50f) % 110f)
                paint.color = Color.argb(120, 255, 241, 118)
                canvas.drawCircle(shimmerX, py - 28f, 12f, paint)
                return true
            }

            "observatory" -> {
                // Starry night observatory hills & white dome
                val bgGrad = LinearGradient(0f, 0f, 0f, horizon, Color.parseColor("#0B1026"), Color.parseColor("#1E2C57"), Shader.TileMode.CLAMP)
                paint.shader = bgGrad
                canvas.drawRect(0f, 0f, w, horizon, paint)
                paint.shader = null
                // Twinkling stars
                for (i in 0..32) {
                    val sx = ((i * 113f + 41f) % w)
                    val sy = ((i * 67f + 19f) % (horizon * 0.85f))
                    val alpha = (140 + (sin(t * 2.5f + i) * 90f).toInt()).coerceIn(60, 255)
                    paint.color = Color.argb(alpha, 255, 250, 220)
                    canvas.drawCircle(sx, sy, if (i % 5 == 0) 3.2f else 1.8f, paint)
                }
                // Moon
                paint.color = Color.parseColor("#FFF9C4")
                canvas.drawCircle(w * 0.80f, h * 0.16f, min(w, h) * 0.06f, paint)
                // Hill + observatory dome
                paint.color = Color.parseColor("#1B3B36")
                canvas.drawOval(RectF(-w * 0.15f, horizon - h * 0.08f, w * 1.15f, h * 1.2f), paint)
                val domeCx = w * 0.50f
                val domeR = min(w, h) * 0.19f
                paint.color = Color.parseColor("#ECEFF1")
                canvas.drawArc(RectF(domeCx - domeR, horizon - domeR, domeCx + domeR, horizon + domeR), 180f, 180f, true, paint)
                paint.color = Color.parseColor("#CFD8DC")
                canvas.drawRect(domeCx - domeR, horizon - 4f, domeCx + domeR, horizon + h * 0.08f, paint)
                paint.color = Color.parseColor("#263238")
                canvas.drawRect(domeCx - domeR * 0.16f, horizon - domeR * 0.86f, domeCx + domeR * 0.16f, horizon - domeR * 0.15f, paint)
                return true
            }
        }
        return false
    }

    fun drawStoryProp(
        canvas: Canvas,
        prop: String,
        px: Float,
        py: Float,
        unit: Float,
        t: Float,
        paint: Paint
    ): Boolean {
        when (prop) {
            "door_mystery" -> {
                val glow = 0.7f + sin(t * 3.2f) * 0.3f
                val rg = RadialGradient(px, py - unit * 1.1f, unit * 1.5f, Color.argb((120 * glow).toInt(), 0, 229, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                paint.shader = rg
                canvas.drawCircle(px, py - unit * 1.1f, unit * 1.5f, paint)
                paint.shader = null
                paint.color = Color.parseColor("#4E342E")
                canvas.drawRoundRect(RectF(px - unit * 0.65f, py - unit * 2.1f, px + unit * 0.65f, py), 18f, 18f, paint)
                paint.color = Color.parseColor("#00BCD4")
                canvas.drawRoundRect(RectF(px - unit * 0.50f, py - unit * 1.92f, px + unit * 0.50f, py - 4f), 14f, 14f, paint)
                paint.color = Color.parseColor("#FFD54F")
                canvas.drawCircle(px + unit * 0.30f, py - unit * 0.95f, unit * 0.11f, paint)
                return true
            }
            "key_glow" -> {
                val floatY = py - unit * 1.4f + sin(t * 3.8f) * unit * 0.18f
                val rg = RadialGradient(px, floatY, unit * 0.85f, Color.argb(150, 255, 213, 79), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                paint.shader = rg
                canvas.drawCircle(px, floatY, unit * 0.85f, paint)
                paint.shader = null
                paint.color = Color.parseColor("#FFD54F")
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = max(4f, unit * 0.14f)
                canvas.drawCircle(px - unit * 0.25f, floatY, unit * 0.22f, paint)
                canvas.drawLine(px - unit * 0.03f, floatY, px + unit * 0.45f, floatY, paint)
                canvas.drawLine(px + unit * 0.28f, floatY, px + unit * 0.28f, floatY + unit * 0.18f, paint)
                canvas.drawLine(px + unit * 0.42f, floatY, px + unit * 0.42f, floatY + unit * 0.14f, paint)
                paint.style = Paint.Style.FILL
                return true
            }
            "book_magic" -> {
                val fy = py - unit * 0.7f + sin(t * 2.5f) * unit * 0.08f
                paint.color = Color.parseColor("#6A1B9A")
                canvas.drawRoundRect(RectF(px - unit * 0.55f, fy - unit * 0.35f, px + unit * 0.55f, fy + unit * 0.30f), 8f, 8f, paint)
                paint.color = Color.parseColor("#FFF8E1")
                canvas.drawRect(px - unit * 0.46f, fy - unit * 0.28f, px - 2f, fy + unit * 0.22f, paint)
                canvas.drawRect(px + 2f, fy - unit * 0.28f, px + unit * 0.46f, fy + unit * 0.22f, paint)
                paint.color = Color.parseColor("#FFD54F")
                canvas.drawCircle(px, fy - unit * 0.52f, unit * 0.10f, paint)
                return true
            }
            "telescope" -> {
                paint.color = Color.parseColor("#5D4037")
                paint.strokeWidth = max(4f, unit * 0.10f)
                canvas.drawLine(px, py - unit * 0.9f, px - unit * 0.38f, py, paint)
                canvas.drawLine(px, py - unit * 0.9f, px + unit * 0.38f, py, paint)
                canvas.save()
                canvas.translate(px, py - unit * 0.95f)
                canvas.rotate(-28f)
                paint.color = Color.parseColor("#CFD8DC")
                canvas.drawRoundRect(RectF(-unit * 0.55f, -unit * 0.16f, unit * 0.65f, unit * 0.16f), 6f, 6f, paint)
                paint.color = Color.parseColor("#1976D2")
                canvas.drawRect(unit * 0.55f, -unit * 0.20f, unit * 0.72f, unit * 0.20f, paint)
                canvas.restore()
                return true
            }
            "lantern" -> {
                val sway = sin(t * 2.2f) * unit * 0.08f
                val lx = px + sway
                val ly = py - unit * 1.1f
                val rg = RadialGradient(lx, ly, unit * 1.0f, Color.argb(145, 255, 193, 7), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                paint.shader = rg
                canvas.drawCircle(lx, ly, unit * 1.0f, paint)
                paint.shader = null
                paint.color = Color.parseColor("#3E2723")
                canvas.drawLine(px, py - unit * 1.85f, lx, ly - unit * 0.30f, paint)
                paint.color = Color.parseColor("#FFB300")
                canvas.drawRoundRect(RectF(lx - unit * 0.24f, ly - unit * 0.28f, lx + unit * 0.24f, ly + unit * 0.28f), 8f, 8f, paint)
                paint.color = Color.parseColor("#FFF59D")
                canvas.drawCircle(lx, ly, unit * 0.14f, paint)
                return true
            }
            "compass" -> {
                val cy = py - unit * 0.75f
                paint.color = Color.parseColor("#D4AF37")
                canvas.drawCircle(px, cy, unit * 0.44f, paint)
                paint.color = Color.parseColor("#FAFAFA")
                canvas.drawCircle(px, cy, unit * 0.36f, paint)
                val angle = sin(t * 2.4f) * 35f - 25f
                canvas.save()
                canvas.translate(px, cy)
                canvas.rotate(angle)
                paint.color = Color.parseColor("#E53935")
                val nPath = Path().apply {
                    moveTo(0f, -unit * 0.30f)
                    lineTo(-unit * 0.08f, 0f)
                    lineTo(unit * 0.08f, 0f)
                    close()
                }
                canvas.drawPath(nPath, paint)
                paint.color = Color.parseColor("#1E88E5")
                val sPath = Path().apply {
                    moveTo(0f, unit * 0.30f)
                    lineTo(-unit * 0.08f, 0f)
                    lineTo(unit * 0.08f, 0f)
                    close()
                }
                canvas.drawPath(sPath, paint)
                canvas.restore()
                return true
            }
        }
        return false
    }

    fun drawSignboard(canvas: Canvas, w: Float, h: Float, text: String, typeface: Typeface?) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val scale = min(w, h) / 420f
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFF8E1")
            textSize = (18f * scale).coerceIn(14f, 34f)
            this.typeface = Typeface.create(typeface ?: Typeface.DEFAULT, Typeface.BOLD)
        }
        val tw = tp.measureText(clean)
        val padH = 16f * scale
        val padV = 7f * scale
        val bw = (tw + padH * 2f).coerceAtMost(w * 0.62f)
        val bh = tp.textSize + padV * 2f
        val bx = w * 0.035f
        val by = h * 0.035f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(232, 34, 44, 52) }
        canvas.drawRoundRect(RectF(bx, by, bx + bw, by + bh), 10f * scale, 10f * scale, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f * scale
        p.color = Color.parseColor("#FFD54F")
        canvas.drawRoundRect(RectF(bx, by, bx + bw, by + bh), 10f * scale, 10f * scale, p)
        val baseline = by + padV + tp.textSize * 0.80f
        canvas.drawText(clean, bx + padH, baseline, tp)
    }

    fun drawVisualCallouts(canvas: Canvas, w: Float, h: Float, callouts: List<VisualCallout>, t: Float, typeface: Typeface?) {
        if (callouts.isEmpty()) return
        val scale = min(w, h) / 420f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = (15f * scale).coerceIn(13f, 28f)
            this.typeface = Typeface.create(typeface ?: Typeface.DEFAULT, Typeface.BOLD)
            color = Color.WHITE
            setShadowLayer(3f, 0f, 1.5f, Color.BLACK)
        }
        callouts.forEachIndexed { idx, c ->
            val col = parseColorSafe(c.colorHex, Color.parseColor("#FFD93D"))
            val x1 = w * c.fromX.coerceIn(0.03f, 0.97f)
            val y1 = h * c.fromY.coerceIn(0.05f, 0.92f)
            val x2 = w * c.toX.coerceIn(0.03f, 0.97f)
            val y2 = h * c.toY.coerceIn(0.05f, 0.92f)

            when (c.kind) {
                "pulse" -> {
                    val pulseR = (14f + sin(t * 5f + idx).toFloat() * 7f) * scale
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 4f * scale
                    p.color = col
                    canvas.drawCircle(x1, y1, pulseR, p)
                    p.style = Paint.Style.FILL
                    p.color = Color.argb(120, Color.red(col), Color.green(col), Color.blue(col))
                    canvas.drawCircle(x1, y1, pulseR * 0.48f, p)
                }
                "divider" -> {
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 3f * scale
                    p.color = col
                    p.pathEffect = DashPathEffect(floatArrayOf(12f * scale, 8f * scale), 0f)
                    canvas.drawLine(x1, y1, x2, y2, p)
                    p.pathEffect = null
                    p.style = Paint.Style.FILL
                }
                "arrow" -> {
                    // Animated dashed energy/flow shaft + solid glowing arrowhead
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 5.5f * scale
                    p.strokeCap = Paint.Cap.ROUND
                    p.color = Color.argb(170, 0, 0, 0)
                    canvas.drawLine(x1, y1, x2, y2, p)

                    p.strokeWidth = 3.8f * scale
                    p.color = col
                    if (c.animated) {
                        p.pathEffect = DashPathEffect(floatArrayOf(14f * scale, 9f * scale), -(t * 48f * scale))
                    }
                    canvas.drawLine(x1, y1, x2, y2, p)
                    p.pathEffect = null

                    val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
                    val headLen = 16f * scale
                    val headPath = Path().apply {
                        moveTo(x2, y2)
                        lineTo(x2 - (headLen * cos(angle - 0.52)).toFloat(), y2 - (headLen * sin(angle - 0.52)).toFloat())
                        lineTo(x2 - (headLen * cos(angle + 0.52)).toFloat(), y2 - (headLen * sin(angle + 0.52)).toFloat())
                        close()
                    }
                    p.style = Paint.Style.FILL
                    canvas.drawPath(headPath, p)
                }
            }

            if (c.labelText.isNotBlank()) {
                val mx = if (c.kind == "arrow" || c.kind == "divider") (x1 + x2) / 2f else x1
                val my = (if (c.kind == "arrow" || c.kind == "divider") (y1 + y2) / 2f else y1) - 18f * scale
                val tw = tp.measureText(c.labelText)
                val pad = 8f * scale
                p.style = Paint.Style.FILL
                p.color = Color.argb(215, 20, 24, 38)
                canvas.drawRoundRect(
                    RectF(mx - tw / 2f - pad, my - tp.textSize - pad * 0.4f, mx + tw / 2f + pad, my + pad * 0.5f),
                    8f * scale, 8f * scale, p
                )
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1.8f * scale
                p.color = col
                canvas.drawRoundRect(
                    RectF(mx - tw / 2f - pad, my - tp.textSize - pad * 0.4f, mx + tw / 2f + pad, my + pad * 0.5f),
                    8f * scale, 8f * scale, p
                )
                p.style = Paint.Style.FILL
                canvas.drawText(c.labelText, mx - tw / 2f, my - pad * 0.1f, tp)
            }
        }
    }

    fun drawComparisonBoard(
        canvas: Canvas,
        w: Float,
        h: Float,
        board: BoardComparison,
        t: Float,
        typeface: Typeface?
    ) {
        val scale = min(w, h) / 420f
        val isPortrait = h > w
        val boardW = if (isPortrait) w * 0.90f else w * 0.60f
        val boardH = if (isPortrait) h * 0.34f else h * 0.38f
        val left = (w - boardW) / 2f
        val top = if (isPortrait) h * 0.14f else h * 0.055f

        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(238, 17, 31, 46) }
        canvas.drawRoundRect(RectF(left, top, left + boardW, top + boardH), 14f * scale, 14f * scale, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * scale
        p.color = Color.parseColor("#4FC3F7")
        canvas.drawRoundRect(RectF(left, top, left + boardW, top + boardH), 14f * scale, 14f * scale, p)
        p.style = Paint.Style.FILL

        val boldFace = Typeface.create(typeface ?: Typeface.DEFAULT, Typeface.BOLD)
        val regFace = Typeface.create(typeface ?: Typeface.DEFAULT, Typeface.NORMAL)

        // Title bar (clamped inside board width)
        val titleTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFD54F")
            textSize = ((if (isPortrait) 17f else 15.5f) * scale).coerceIn(14f, 30f)
            this.typeface = boldFace
        }
        val titleLayout = StaticLayout.Builder.obtain(board.title, 0, board.title.length, titleTp, (boardW - 24f * scale).toInt().coerceAtLeast(60))
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(1)
            .build()
        canvas.save()
        canvas.translate(left + 12f * scale, top + 9f * scale)
        titleLayout.draw(canvas)
        canvas.restore()

        val gap = 10f * scale
        val cardTop = top + titleLayout.height + 16f * scale
        val analogyH = if (board.analogyCaption.isNotBlank()) 32f * scale else 10f * scale
        val cardH = (top + boardH - cardTop - analogyH).coerceAtLeast(52f)
        val cardW = (boardW - gap * 3f) / 2f

        fun drawCard(cx: Float, heading: String, detail: String, ok: Boolean, activePulse: Float) {
            val accent = if (ok) Color.parseColor("#00E676") else Color.parseColor("#FF5252")
            p.color = Color.argb(218, if (ok) 14 else 48, if (ok) 46 else 22, if (ok) 36 else 30)
            canvas.drawRoundRect(RectF(cx, cardTop, cx + cardW, cardTop + cardH), 10f * scale, 10f * scale, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = (2f + activePulse * 1.6f) * scale
            p.color = accent
            canvas.drawRoundRect(RectF(cx, cardTop, cx + cardW, cardTop + cardH), 10f * scale, 10f * scale, p)
            p.style = Paint.Style.FILL

            val badge = if (ok) "✓" else "✕"
            val hTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accent
                textSize = ((if (isPortrait) 14.5f else 13.5f) * scale).coerceIn(12f, 26f)
                this.typeface = boldFace
            }
            val headText = "$badge $heading"
            val headLayout = StaticLayout.Builder.obtain(headText, 0, headText.length, hTp, (cardW - 14f * scale).toInt().coerceAtLeast(40))
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(2)
                .build()
            canvas.save()
            canvas.translate(cx + 7f * scale, cardTop + 8f * scale)
            headLayout.draw(canvas)
            canvas.restore()

            val dTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#ECEFF1")
                textSize = ((if (isPortrait) 12.2f else 11.5f) * scale).coerceIn(10.5f, 22f)
                this.typeface = regFace
            }
            val dLayout = StaticLayout.Builder.obtain(detail, 0, detail.length, dTp, (cardW - 14f * scale).toInt().coerceAtLeast(40))
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(4)
                .build()
            canvas.save()
            canvas.translate(cx + 7f * scale, cardTop + headLayout.height + 14f * scale)
            dLayout.draw(canvas)
            canvas.restore()
        }

        val pulseRight = (0.5f + 0.5f * sin(t * 2.5f)).coerceIn(0f, 1f)
        drawCard(left + gap, board.leftTitle, board.leftDetail, board.leftOk, 0f)
        drawCard(left + gap * 2f + cardW, board.rightTitle, board.rightDetail, board.rightOk, pulseRight)

        if (board.analogyCaption.isNotBlank()) {
            val aTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#B3E5FC")
                textSize = ((if (isPortrait) 12f else 11f) * scale).coerceIn(10.5f, 22f)
                this.typeface = boldFace
            }
            val aLayout = StaticLayout.Builder.obtain(board.analogyCaption, 0, board.analogyCaption.length, aTp, (boardW - 22f * scale).toInt().coerceAtLeast(60))
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(1)
                .build()
            canvas.save()
            canvas.translate(left + 11f * scale, top + boardH - aLayout.height - 9f * scale)
            aLayout.draw(canvas)
            canvas.restore()
        }
    }

    fun drawPipZoomInset(
        canvas: Canvas,
        w: Float,
        h: Float,
        label: String,
        target: String,
        t: Float,
        typeface: Typeface?
    ) {
        if (label.isBlank() && target.isBlank()) return
        val scale = min(w, h) / 420f
        val boxW = (min(w, h) * 0.30f).coerceAtLeast(112f)
        val boxH = boxW * 0.80f
        val left = (w - boxW - 16f * scale).coerceAtLeast(12f)
        val top = (h * 0.035f).coerceAtLeast(12f)

        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(238, 16, 22, 42) }
        canvas.drawRoundRect(RectF(left, top, left + boxW, top + boxH), 12f * scale, 12f * scale, p)
        // Render magnified target emblem clipped cleanly inside PIP zoom box
        val savePip = canvas.save()
        canvas.clipRect(left + 4f, top + 4f, left + boxW - 4f, top + boxH - 22f * scale)
        val cx = left + boxW / 2f
        val cy = top + boxH * 0.42f
        val unit = boxH * 0.24f
        val propKey = target.ifBlank { "key_glow" }
        if (!drawStoryProp(canvas, propKey, cx, cy + unit * 1.2f, unit, t, Paint(Paint.ANTI_ALIAS_FLAG))) {
            // Crisp battery / inverter icon when target == "battery", else glowing magnifier
            if (propKey == "battery") {
                val bw = unit * 1.45f
                val bh = unit * 0.92f
                p.color = Color.parseColor("#263238")
                canvas.drawRoundRect(RectF(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f), 6f, 6f, p)
                p.color = Color.parseColor("#00E676")
                val fillFrac = 0.55f + 0.35f * (0.5f + 0.5f * sin(t * 2.5f))
                canvas.drawRoundRect(RectF(cx - bw / 2f + 4f, cy - bh / 2f + 4f, cx - bw / 2f + 4f + (bw - 8f) * fillFrac, cy + bh / 2f - 4f), 4f, 4f, p)
                p.color = Color.parseColor("#FFD54F")
                canvas.drawRect(cx + bw / 2f, cy - bh * 0.22f, cx + bw / 2f + 5f, cy + bh * 0.22f, p)
            } else {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 3f * scale
                p.color = Color.parseColor("#00E5FF")
                canvas.drawCircle(cx, cy, unit * 0.72f, p)
                p.style = Paint.Style.FILL
            }
        }
        canvas.restoreToCount(savePip)

        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * scale
        p.color = Color.parseColor("#00E5FF")
        canvas.drawRoundRect(RectF(left, top, left + boxW, top + boxH), 12f * scale, 12f * scale, p)
        p.style = Paint.Style.FILL

        if (label.isNotBlank()) {
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#80D8FF")
                textSize = (12f * scale).coerceIn(11f, 21f)
                this.typeface = Typeface.create(typeface ?: Typeface.DEFAULT, Typeface.BOLD)
            }
            val lw = tp.measureText(label)
            canvas.drawText(label, (left + (boxW - lw) / 2f).coerceAtLeast(left + 6f), top + boxH - 8f * scale, tp)
        }
    }

    fun drawSceneRoleTreatment(
        canvas: Canvas,
        w: Float,
        h: Float,
        scene: CartoonScene,
        t: Float,
        typeface: Typeface?
    ) {
        val scale = min(w, h) / 420f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (scene.sceneRole) {
            "flashback" -> {
                canvas.drawColor(Color.argb(46, 176, 130, 72))
                p.style = Paint.Style.STROKE
                p.strokeWidth = 18f * scale
                p.color = Color.argb(120, 46, 30, 14)
                canvas.drawRect(0f, 0f, w, h, p)
                p.style = Paint.Style.FILL
            }
            "cliffhanger" -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 22f * scale
                p.color = Color.argb(165, 10, 10, 22)
                canvas.drawRect(0f, 0f, w, h, p)
                p.style = Paint.Style.FILL
            }
            "mystery_clue" -> {
                val rg = RadialGradient(
                    w * 0.5f, h * 0.50f, max(w, h) * 0.58f,
                    Color.TRANSPARENT, Color.argb(115, 10, 12, 26),
                    Shader.TileMode.CLAMP
                )
                p.shader = rg
                canvas.drawRect(0f, 0f, w, h, p)
                p.shader = null
            }
        }

        val badge = scene.overlayBadgeText.ifBlank {
            when (scene.sceneRole) {
                "flashback" -> "ফ্ল্যাশব্যাক"
                "cliffhanger" -> "চলবে... পরের পর্ব"
                "mystery_clue" -> "গুরুত্বপূর্ণ সূত্র"
                else -> ""
            }
        }
        if (badge.isNotBlank()) {
            val isCliff = scene.sceneRole == "cliffhanger"
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isCliff) Color.parseColor("#FFD54F") else Color.WHITE
                textSize = ((if (isCliff) 17f else 13.5f) * scale).coerceIn(12f, 32f)
                this.typeface = Typeface.create(typeface ?: Typeface.DEFAULT, Typeface.BOLD)
            }
            val tw = tp.measureText(badge)
            val padH = 14f * scale
            val padV = 6f * scale
            val bw = tw + padH * 2f
            val bh = tp.textSize + padV * 2f
            val bx = if (isCliff) (w - bw) / 2f else w * 0.035f
            val by = when {
                isCliff -> h * 0.085f
                scene.signboardText.isNotBlank() -> h * 0.095f
                else -> h * 0.035f
            }
            val alpha = if (isCliff) (200 + (sin(t * 4f) * 40f).toInt()).coerceIn(150, 245) else 225
            p.color = Color.argb(alpha, if (isCliff) 98 else 40, if (isCliff) 20 else 36, if (isCliff) 68 else 64)
            canvas.drawRoundRect(RectF(bx, by, bx + bw, by + bh), bh / 2f, bh / 2f, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2f * scale
            p.color = if (isCliff) Color.parseColor("#FFD54F") else Color.parseColor("#80D8FF")
            canvas.drawRoundRect(RectF(bx, by, bx + bw, by + bh), bh / 2f, bh / 2f, p)
            canvas.drawText(badge, bx + padH, by + padV + tp.textSize * 0.80f, tp)
        }
    }
}
