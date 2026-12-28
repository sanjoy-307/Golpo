package com.example.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Extended animated vehicle renderers covering all 14 campaign vehicle classes:
 * motorcycle, bus, truck, train, launch/steamer, ship, speedboat, airplane, and helicopter.
 * Every vehicle features real continuous motion (spinning wheels/rotors/propellers, exhaust/steam,
 * water wakes, headlight beams, banking/bobbing, visible driver & passengers).
 */
object ExtendedVehicleRenderer {

    val extendedVehicleActions: Set<String> = setOf(
        "ride_motorcycle", "ride_bus", "ride_truck", "ride_train",
        "ride_launch", "ride_ship", "ride_speedboat",
        "fly_airplane", "fly_helicopter"
    )

    val airVehicleActions: Set<String> = setOf("fly_airplane", "fly_helicopter")
    val waterVehicleActions: Set<String> = setOf("ride_boat", "ride_launch", "ride_ship", "ride_speedboat")

    fun drawExtendedVehicle(
        canvas: Canvas,
        action: String,
        s: Float,
        t: Float,
        shirtColor: Int,
        skinColor: Int,
        hairColor: Int,
        isSpeaking: Boolean,
        mouthOpenness: Float
    ): Boolean {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (action) {
            "ride_motorcycle" -> drawMotorcycle(canvas, s, t, shirtColor, skinColor, hairColor, isSpeaking, mouthOpenness, p)
            "ride_bus" -> drawBus(canvas, s, t, shirtColor, skinColor, hairColor, isSpeaking, mouthOpenness, p)
            "ride_truck" -> drawTruck(canvas, s, t, shirtColor, skinColor, hairColor, p)
            "ride_train" -> drawTrain(canvas, s, t, shirtColor, skinColor, p)
            "ride_launch" -> drawLaunch(canvas, s, t, shirtColor, skinColor, hairColor, p)
            "ride_ship" -> drawShip(canvas, s, t, p)
            "ride_speedboat" -> drawSpeedboat(canvas, s, t, shirtColor, skinColor, hairColor, isSpeaking, mouthOpenness, p)
            "fly_airplane" -> drawAirplane(canvas, s, t, p)
            "fly_helicopter" -> drawHelicopter(canvas, s, t, shirtColor, skinColor, p)
            else -> return false
        }
        return true
    }

    private fun wheel(canvas: Canvas, wx: Float, wy: Float, r: Float, rot: Float, s: Float, p: Paint) {
        p.style = Paint.Style.FILL
        p.color = Color.parseColor("#37474F")
        canvas.drawCircle(wx, wy, r, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = (r * 0.28f).coerceAtLeast(3.5f * s)
        p.color = Color.parseColor("#1B2028")
        canvas.drawCircle(wx, wy, r, p)
        p.strokeWidth = 2f * s
        p.color = Color.parseColor("#CFD8DC")
        for (k in 0..3) {
            val a = rot + k * (PI / 4.0).toFloat()
            canvas.drawLine(
                wx + cos(a) * r * 0.8f, wy + sin(a) * r * 0.8f,
                wx - cos(a) * r * 0.8f, wy - sin(a) * r * 0.8f,
                p
            )
        }
        p.style = Paint.Style.FILL
        p.color = Color.parseColor("#ECEFF1")
        canvas.drawCircle(wx, wy, r * 0.24f, p)
    }

    private fun drawExhaust(canvas: Canvas, startX: Float, y: Float, s: Float, t: Float, p: Paint, speed: Float = 62f) {
        p.style = Paint.Style.FILL
        for (i in 0..2) {
            val drift = ((t * speed + i * 24f) % 66f) * s
            val alpha = ((1f - drift / (66f * s)) * 115f).toInt().coerceIn(0, 115)
            p.color = Color.argb(alpha, 232, 236, 240)
            canvas.drawCircle(startX - drift, y - sin(t * 7f + i) * 5f * s, (6f + i * 3.2f) * s, p)
        }
    }

    private fun drawHeadlight(canvas: Canvas, x: Float, y: Float, len: Float, s: Float, p: Paint) {
        val beam = Path().apply {
            moveTo(x, y)
            lineTo(x + len * s, y - 28f * s)
            lineTo(x + len * s, y + 26f * s)
            close()
        }
        p.shader = LinearGradient(x, y, x + len * s, y, Color.argb(120, 255, 248, 165), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawPath(beam, p)
        p.shader = null
    }

    private fun drawMotorcycle(
        canvas: Canvas, s: Float, t: Float, shirtColor: Int, skinColor: Int, hairColor: Int,
        isSpeaking: Boolean, mouthOpenness: Float, p: Paint
    ) {
        val bounce = sin(t * 20f) * 2.2f * s
        val rot = t * 14f
        p.color = Color.argb(65, 0, 0, 0)
        canvas.drawOval(RectF(-76f * s, -5f * s, 76f * s, 9f * s), p)
        drawExhaust(canvas, -66f * s, -18f * s, s, t, p, 84f)
        drawHeadlight(canvas, 58f * s, -52f * s + bounce, 75f, s, p)

        wheel(canvas, -42f * s, -22f * s, 22f * s, rot, s, p)
        wheel(canvas, 44f * s, -22f * s, 22f * s, rot, s, p)

        canvas.save()
        canvas.translate(0f, bounce)
        // Chassis & exhaust pipe
        p.color = Color.parseColor("#37474F")
        p.strokeWidth = 6f * s
        p.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(-64f * s, -20f * s, -12f * s, -26f * s, p)
        canvas.drawLine(-42f * s, -22f * s, 24f * s, -54f * s, p)
        canvas.drawLine(24f * s, -54f * s, 44f * s, -22f * s, p)
        // Fuel tank & sporty fairing
        p.style = Paint.Style.FILL
        p.color = Color.parseColor("#D32F2F")
        canvas.drawRoundRect(RectF(-34f * s, -52f * s, 32f * s, -32f * s), 10f * s, 10f * s, p)
        p.color = Color.parseColor("#212121")
        canvas.drawRoundRect(RectF(-44f * s, -54f * s, -8f * s, -44f * s), 5f * s, 5f * s, p)
        // Rider leaning forward gripping handlebars
        p.color = shirtColor
        canvas.drawRoundRect(RectF(-28f * s, -86f * s, 2f * s, -48f * s), 8f * s, 8f * s, p)
        p.color = Color.parseColor("#263238")
        p.strokeWidth = 8f * s
        canvas.drawLine(-10f * s, -48f * s, 6f * s, -28f * s, p)
        p.color = skinColor
        p.strokeWidth = 6.5f * s
        canvas.drawLine(-4f * s, -74f * s, 28f * s, -58f * s, p)
        // Head + helmet visor
        p.style = Paint.Style.FILL
        p.color = skinColor
        canvas.drawCircle(-4f * s, -98f * s, 13f * s, p)
        p.color = hairColor
        canvas.drawArc(RectF(-17f * s, -112f * s, 10f * s, -90f * s), 170f, 195f, true, p)
        p.color = Color.parseColor("#1976D2")
        canvas.drawArc(RectF(-18f * s, -113f * s, 11f * s, -94f * s), 180f, 180f, true, p)
        if (isSpeaking || mouthOpenness > 0.08f) {
            p.color = Color.parseColor("#9B2226")
            canvas.drawOval(RectF(2f * s, -95f * s, 8f * s, -90f * s), p)
        }
        p.color = Color.parseColor("#FFF59D")
        canvas.drawOval(RectF(36f * s, -58f * s, 52f * s, -46f * s), p)
        canvas.restore()
    }

    private fun drawBus(
        canvas: Canvas, s: Float, t: Float, shirtColor: Int, skinColor: Int, hairColor: Int,
        isSpeaking: Boolean, mouthOpenness: Float, p: Paint
    ) {
        val bounce = sin(t * 13f) * 2.2f * s
        val rot = t * 9.5f
        p.color = Color.argb(72, 0, 0, 0)
        canvas.drawOval(RectF(-132f * s, -6f * s, 132f * s, 10f * s), p)
        drawExhaust(canvas, -128f * s, -16f * s, s, t, p, 72f)
        drawHeadlight(canvas, 122f * s, -36f * s + bounce, 90f, s, p)

        canvas.save()
        canvas.translate(0f, bounce)
        // Classic green-and-red Bangladeshi intercity bus body
        p.color = Color.parseColor("#2E7D32")
        canvas.drawRoundRect(RectF(-126f * s, -114f * s, 124f * s, -22f * s), 14f * s, 14f * s, p)
        p.color = Color.parseColor("#C62828")
        canvas.drawRect(-126f * s, -56f * s, 124f * s, -38f * s, p)
        p.color = Color.parseColor("#263238")
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * s
        canvas.drawRoundRect(RectF(-126f * s, -114f * s, 124f * s, -22f * s), 14f * s, 14f * s, p)
        p.style = Paint.Style.FILL
        // Windows with visible passenger heads
        val paxColors = intArrayOf(Color.parseColor("#FF7043"), Color.parseColor("#42A5F5"), Color.parseColor("#AB47BC"))
        for (i in 0..3) {
            val wx = -112f * s + i * 48f * s
            p.color = Color.parseColor("#B3E5FC")
            canvas.drawRoundRect(RectF(wx, -100f * s, wx + 38f * s, -66f * s), 5f * s, 5f * s, p)
            if (i < 3) {
                p.color = paxColors[i % paxColors.size]
                canvas.drawRoundRect(RectF(wx + 8f * s, -80f * s, wx + 30f * s, -66f * s), 4f * s, 4f * s, p)
                p.color = skinColor
                canvas.drawCircle(wx + 19f * s, -87f * s, 8f * s, p)
                p.color = hairColor
                canvas.drawArc(RectF(wx + 11f * s, -95f * s, wx + 27f * s, -84f * s), 180f, 180f, true, p)
            }
        }
        // Front driver windshield
        p.color = Color.parseColor("#81D4FA")
        canvas.drawRoundRect(RectF(80f * s, -102f * s, 120f * s, -62f * s), 6f * s, 6f * s, p)
        p.color = shirtColor
        canvas.drawRoundRect(RectF(86f * s, -78f * s, 110f * s, -62f * s), 4f * s, 4f * s, p)
        p.color = skinColor
        canvas.drawCircle(98f * s, -86f * s, 9f * s, p)
        if (isSpeaking || mouthOpenness > 0.08f) {
            p.color = Color.parseColor("#9B2226")
            canvas.drawOval(RectF(101f * s, -83f * s, 106f * s, -79f * s), p)
        }
        // Headlight & destination board
        p.color = Color.parseColor("#FFF59D")
        canvas.drawOval(RectF(114f * s, -42f * s, 126f * s, -30f * s), p)
        p.color = Color.parseColor("#FFD54F")
        canvas.drawRoundRect(RectF(-66f * s, -124f * s, 66f * s, -110f * s), 4f * s, 4f * s, p)
        canvas.restore()

        wheel(canvas, -74f * s, -22f * s, 23f * s, rot, s, p)
        wheel(canvas, 76f * s, -22f * s, 23f * s, rot, s, p)
    }

    private fun drawTruck(
        canvas: Canvas, s: Float, t: Float, shirtColor: Int, skinColor: Int, hairColor: Int, p: Paint
    ) {
        val bounce = sin(t * 14f) * 2.5f * s
        val rot = t * 8.5f
        p.color = Color.argb(72, 0, 0, 0)
        canvas.drawOval(RectF(-126f * s, -6f * s, 126f * s, 10f * s), p)
        drawExhaust(canvas, 44f * s, -118f * s, s, t, p, 58f)
        drawHeadlight(canvas, 118f * s, -36f * s + bounce, 80f, s, p)

        canvas.save()
        canvas.translate(0f, bounce)
        // Cargo bed painted in Bangladeshi truck folk colors
        p.color = Color.parseColor("#F57C00")
        canvas.drawRoundRect(RectF(-122f * s, -108f * s, 38f * s, -28f * s), 6f * s, 6f * s, p)
        p.color = Color.parseColor("#00897B")
        canvas.drawRect(-122f * s, -72f * s, 38f * s, -54f * s, p)
        p.color = Color.parseColor("#FFE082")
        for (i in 0..4) canvas.drawCircle(-104f * s + i * 32f * s, -63f * s, 5f * s, p)
        // Cab + driver
        p.color = Color.parseColor("#1976D2")
        canvas.drawRoundRect(RectF(42f * s, -98f * s, 118f * s, -28f * s), 10f * s, 10f * s, p)
        p.color = Color.parseColor("#B3E5FC")
        canvas.drawRoundRect(RectF(66f * s, -90f * s, 112f * s, -58f * s), 6f * s, 6f * s, p)
        p.color = shirtColor
        canvas.drawRoundRect(RectF(72f * s, -72f * s, 96f * s, -58f * s), 4f * s, 4f * s, p)
        p.color = skinColor
        canvas.drawCircle(84f * s, -80f * s, 9f * s, p)
        p.color = hairColor
        canvas.drawArc(RectF(75f * s, -89f * s, 93f * s, -76f * s), 180f, 180f, true, p)
        // Chassis + exhaust stack
        p.color = Color.parseColor("#263238")
        canvas.drawRect(-120f * s, -34f * s, 118f * s, -24f * s, p)
        canvas.drawRect(38f * s, -118f * s, 45f * s, -70f * s, p)
        p.color = Color.parseColor("#FFF59D")
        canvas.drawOval(RectF(110f * s, -44f * s, 120f * s, -32f * s), p)
        canvas.restore()

        wheel(canvas, -84f * s, -22f * s, 22f * s, rot, s, p)
        wheel(canvas, -34f * s, -22f * s, 22f * s, rot, s, p)
        wheel(canvas, 84f * s, -22f * s, 22f * s, rot, s, p)
    }

    private fun drawTrain(
        canvas: Canvas, s: Float, t: Float, shirtColor: Int, skinColor: Int, p: Paint
    ) {
        val bounce = sin(t * 16f) * 1.4f * s
        val rot = t * 10f
        // Railroad tracks
        p.color = Color.parseColor("#4E342E")
        for (i in -6..6) {
            val sleeperX = (i * 28f - ((t * 95f) % 28f)) * s
            canvas.drawRect(sleeperX, -4f * s, sleeperX + 10f * s, 4f * s, p)
        }
        p.color = Color.parseColor("#78909C")
        canvas.drawRect(-165f * s, -5f * s, 165f * s, -1f * s, p)

        // Steam puff from locomotive chimney
        for (i in 0..3) {
            val drift = ((t * 70f + i * 24f) % 90f) * s
            val alpha = ((1f - drift / (90f * s)) * 160f).toInt().coerceIn(0, 160)
            p.color = Color.argb(alpha, 240, 245, 250)
            canvas.drawCircle(90f * s - drift, -124f * s - drift * 0.25f, (8f + i * 4.5f) * s, p)
        }
        drawHeadlight(canvas, 134f * s, -58f * s + bounce, 90f, s, p)

        canvas.save()
        canvas.translate(0f, bounce)
        // Rear passenger carriage
        p.color = Color.parseColor("#00695C")
        canvas.drawRoundRect(RectF(-152f * s, -104f * s, -18f * s, -22f * s), 8f * s, 8f * s, p)
        p.color = Color.parseColor("#FFD54F")
        canvas.drawRect(-152f * s, -56f * s, -18f * s, -48f * s, p)
        for (i in 0..2) {
            val wx = -140f * s + i * 40f * s
            p.color = Color.parseColor("#FFF8E1")
            canvas.drawRoundRect(RectF(wx, -92f * s, wx + 28f * s, -66f * s), 4f * s, 4f * s, p)
            p.color = skinColor
            canvas.drawCircle(wx + 14f * s, -78f * s, 6f * s, p)
        }
        // Coupling
        p.color = Color.parseColor("#263238")
        canvas.drawRect(-18f * s, -36f * s, -6f * s, -28f * s, p)
        // Engine locomotive
        p.color = Color.parseColor("#D84315")
        canvas.drawRoundRect(RectF(-6f * s, -98f * s, 132f * s, -22f * s), 10f * s, 10f * s, p)
        p.color = Color.parseColor("#263238")
        canvas.drawRect(82f * s, -124f * s, 100f * s, -96f * s, p)
        p.color = Color.parseColor("#81D4FA")
        canvas.drawRoundRect(RectF(10f * s, -88f * s, 50f * s, -60f * s), 5f * s, 5f * s, p)
        p.color = shirtColor
        canvas.drawRoundRect(RectF(18f * s, -72f * s, 38f * s, -60f * s), 3f * s, 3f * s, p)
        p.color = skinColor
        canvas.drawCircle(28f * s, -78f * s, 7f * s, p)
        p.color = Color.parseColor("#FFF59D")
        canvas.drawCircle(132f * s, -58f * s, 7f * s, p)
        canvas.restore()

        for (wx in floatArrayOf(-124f, -46f, 20f, 66f, 108f)) {
            wheel(canvas, wx * s, -16f * s, 16f * s, rot, s, p)
        }
    }

    private fun drawWaterWake(canvas: Canvas, leftX: Float, y: Float, s: Float, t: Float, p: Paint, width: Float = 96f) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * s
        for (i in 0..3) {
            val wakeX = leftX - ((t * 54f + i * 26f) % width) * s
            val alpha = ((1f - i * 0.22f) * 195f).toInt().coerceIn(45, 195)
            p.color = Color.argb(alpha, 230, 250, 255)
            canvas.drawArc(RectF(wakeX - 20f * s, y - 6f * s, wakeX + 20f * s, y + 10f * s), 190f, 160f, false, p)
        }
        p.style = Paint.Style.FILL
    }

    private fun drawLaunch(
        canvas: Canvas, s: Float, t: Float, shirtColor: Int, skinColor: Int, hairColor: Int, p: Paint
    ) {
        val bobY = sin(t * 2.8f) * 4.5f * s
        val tilt = sin(t * 2.1f) * 2.0f
        drawWaterWake(canvas, -118f * s, 0f, s, t, p, 110f)

        // Funnel smoke
        for (i in 0..2) {
            val drift = ((t * 48f + i * 22f) % 64f) * s
            p.color = Color.argb(((1f - drift / (64f * s)) * 130f).toInt().coerceIn(0, 130), 220, 226, 232)
            canvas.drawCircle(-12f * s - drift, -138f * s - drift * 0.25f, (8f + i * 3.5f) * s, p)
        }

        canvas.save()
        canvas.translate(0f, bobY)
        canvas.rotate(tilt)
        // Lower river launch hull
        val hull = Path().apply {
            moveTo(-124f * s, -36f * s)
            lineTo(132f * s, -42f * s)
            lineTo(106f * s, 2f * s)
            lineTo(-108f * s, 2f * s)
            close()
        }
        p.color = Color.parseColor("#ECEFF1")
        canvas.drawPath(hull, p)
        p.color = Color.parseColor("#1565C0")
        canvas.drawRect(-114f * s, -22f * s, 118f * s, -10f * s, p)
        // Double passenger decks
        p.color = Color.parseColor("#FFFFFF")
        canvas.drawRoundRect(RectF(-94f * s, -78f * s, 78f * s, -36f * s), 5f * s, 5f * s, p)
        canvas.drawRoundRect(RectF(-68f * s, -112f * s, 44f * s, -78f * s), 5f * s, 5f * s, p)
        // Funnel
        p.color = Color.parseColor("#E53935")
        canvas.drawRect(-18f * s, -138f * s, 2f * s, -110f * s, p)
        // Deck windows
        p.color = Color.parseColor("#4FC3F7")
        for (i in 0..4) canvas.drawRect(-84f * s + i * 32f * s, -66f * s, -62f * s + i * 32f * s, -48f * s, p)
        for (i in 0..2) canvas.drawRect(-56f * s + i * 34f * s, -102f * s, -34f * s + i * 34f * s, -86f * s, p)
        // Visible deck traveler waving
        p.color = shirtColor
        canvas.drawRoundRect(RectF(50f * s, -100f * s, 68f * s, -78f * s), 4f * s, 4f * s, p)
        p.color = skinColor
        canvas.drawCircle(59f * s, -108f * s, 8f * s, p)
        p.color = hairColor
        canvas.drawArc(RectF(51f * s, -116f * s, 67f * s, -104f * s), 180f, 180f, true, p)
        // Spinning stern paddle wheel
        wheel(canvas, -112f * s, -10f * s, 14f * s, t * 7f, s, p)
        canvas.restore()
    }

    private fun drawShip(canvas: Canvas, s: Float, t: Float, p: Paint) {
        val bobY = sin(t * 2.0f) * 3.8f * s
        val tilt = sin(t * 1.5f) * 1.6f
        drawWaterWake(canvas, -136f * s, 2f * s, s, t, p, 120f)
        for (i in 0..2) {
            val drift = ((t * 42f + i * 26f) % 72f) * s
            p.color = Color.argb(((1f - drift / (72f * s)) * 140f).toInt().coerceIn(0, 140), 210, 215, 222)
            canvas.drawCircle(-22f * s - drift, -148f * s - drift * 0.25f, (10f + i * 4f) * s, p)
        }
        canvas.save()
        canvas.translate(0f, bobY)
        canvas.rotate(tilt)
        val hull = Path().apply {
            moveTo(-136f * s, -48f * s)
            lineTo(148f * s, -54f * s)
            lineTo(122f * s, 4f * s)
            lineTo(-124f * s, 4f * s)
            close()
        }
        p.color = Color.parseColor("#263238")
        canvas.drawPath(hull, p)
        p.color = Color.parseColor("#C62828")
        canvas.drawRect(-124f * s, -16f * s, 126f * s, 4f * s, p)
        p.color = Color.parseColor("#ECEFF1")
        canvas.drawRoundRect(RectF(-86f * s, -96f * s, 56f * s, -48f * s), 6f * s, 6f * s, p)
        canvas.drawRoundRect(RectF(-56f * s, -124f * s, 24f * s, -96f * s), 5f * s, 5f * s, p)
        p.color = Color.parseColor("#FF7043")
        canvas.drawRect(-28f * s, -150f * s, -6f * s, -122f * s, p)
        p.color = Color.parseColor("#81D4FA")
        for (i in 0..5) canvas.drawCircle(-92f * s + i * 36f * s, -32f * s, 6f * s, p)
        canvas.restore()
    }

    private fun drawSpeedboat(
        canvas: Canvas, s: Float, t: Float, shirtColor: Int, skinColor: Int, hairColor: Int,
        isSpeaking: Boolean, mouthOpenness: Float, p: Paint
    ) {
        val bobY = sin(t * 9.5f) * 3.8f * s
        val tilt = -4.5f + sin(t * 6.5f) * 2.5f
        // Rooster-tail spray behind speedboat
        for (i in 0..4) {
            val sx = -96f * s - ((t * 92f + i * 16f) % 68f) * s
            val sy = -6f * s - sin(t * 14f + i) * 14f * s
            p.color = Color.argb(185, 235, 250, 255)
            canvas.drawCircle(sx, sy, (5f + i * 2.4f) * s, p)
        }
        canvas.save()
        canvas.translate(0f, bobY)
        canvas.rotate(tilt)
        p.color = shirtColor
        canvas.drawRoundRect(RectF(-26f * s, -68f * s, 4f * s, -34f * s), 6f * s, 6f * s, p)
        p.color = skinColor
        canvas.drawCircle(-11f * s, -82f * s, 12f * s, p)
        p.color = hairColor
        canvas.drawArc(RectF(-23f * s, -94f * s, 1f * s, -78f * s), 180f, 180f, true, p)
        if (isSpeaking || mouthOpenness > 0.08f) {
            p.color = Color.parseColor("#9B2226")
            canvas.drawOval(RectF(-7f * s, -79f * s, -1f * s, -74f * s), p)
        }
        val hull = Path().apply {
            moveTo(-92f * s, -36f * s)
            lineTo(108f * s, -38f * s)
            lineTo(68f * s, 0f)
            lineTo(-82f * s, 0f)
            close()
        }
        p.color = Color.parseColor("#FFFFFF")
        canvas.drawPath(hull, p)
        p.color = Color.parseColor("#0288D1")
        canvas.drawRect(-80f * s, -18f * s, 84f * s, -10f * s, p)
        p.color = Color.parseColor("#80D8FF")
        val wind = Path().apply {
            moveTo(10f * s, -38f * s); lineTo(24f * s, -62f * s); lineTo(42f * s, -38f * s); close()
        }
        canvas.drawPath(wind, p)
        canvas.restore()
    }

    private fun drawAirplane(canvas: Canvas, s: Float, t: Float, p: Paint) {
        val bobY = sin(t * 2.2f) * 8f * s
        val pitch = sin(t * 1.4f) * 2.8f
        // Contrail ribbon
        for (i in 0..5) {
            val cx = -112f * s - ((t * 110f + i * 26f) % 140f) * s
            p.color = Color.argb(((1f - i * 0.14f) * 150f).toInt().coerceIn(30, 150), 255, 255, 255)
            canvas.drawCircle(cx, bobY + 2f * s, (7f + i * 2.8f) * s, p)
        }
        canvas.save()
        canvas.translate(0f, bobY)
        canvas.rotate(pitch)
        // Rear tail fin
        val tail = Path().apply {
            moveTo(-98f * s, -18f * s)
            lineTo(-116f * s, -66f * s)
            lineTo(-80f * s, -66f * s)
            lineTo(-56f * s, -18f * s)
            close()
        }
        p.color = Color.parseColor("#1976D2")
        canvas.drawPath(tail, p)
        // Fuselage
        p.color = Color.parseColor("#FFFFFF")
        canvas.drawRoundRect(RectF(-106f * s, -28f * s, 118f * s, 14f * s), 26f * s, 26f * s, p)
        p.color = Color.parseColor("#1976D2")
        canvas.drawRect(-94f * s, -6f * s, 96f * s, 2f * s, p)
        // Cockpit & passenger windows
        p.color = Color.parseColor("#4FC3F7")
        canvas.drawArc(RectF(80f * s, -24f * s, 114f * s, 2f * s), 260f, 100f, true, p)
        for (i in 0..6) canvas.drawCircle(-56f * s + i * 18f * s, -12f * s, 4.2f * s, p)
        // Swept main wing
        val wing = Path().apply {
            moveTo(-18f * s, 0f)
            lineTo(-52f * s, 42f * s)
            lineTo(-22f * s, 42f * s)
            lineTo(34f * s, 0f)
            close()
        }
        p.color = Color.parseColor("#CFD8DC")
        canvas.drawPath(wing, p)
        canvas.restore()
    }

    private fun drawHelicopter(canvas: Canvas, s: Float, t: Float, shirtColor: Int, skinColor: Int, p: Paint) {
        val bobY = sin(t * 3.8f) * 9f * s
        val tilt = 3.5f + sin(t * 2.5f) * 2.5f
        canvas.save()
        canvas.translate(0f, bobY)
        canvas.rotate(tilt)
        // Tail boom & spinning tail rotor
        p.color = Color.parseColor("#00897B")
        canvas.drawRect(-124f * s, -22f * s, -20f * s, -8f * s, p)
        val tailAng = t * 28f
        p.color = Color.parseColor("#263238")
        p.strokeWidth = 4f * s
        canvas.drawLine(
            -124f * s + cos(tailAng) * 18f * s, -16f * s + sin(tailAng) * 18f * s,
            -124f * s - cos(tailAng) * 18f * s, -16f * s - sin(tailAng) * 18f * s, p
        )
        // Cabin & glass cockpit
        p.style = Paint.Style.FILL
        p.color = Color.parseColor("#00897B")
        canvas.drawRoundRect(RectF(-44f * s, -48f * s, 68f * s, 14f * s), 26f * s, 26f * s, p)
        p.color = Color.parseColor("#B3E5FC")
        canvas.drawArc(RectF(-4f * s, -44f * s, 64f * s, 10f * s), 270f, 120f, true, p)
        // Pilot
        p.color = shirtColor
        canvas.drawRoundRect(RectF(12f * s, -22f * s, 32f * s, -4f * s), 4f * s, 4f * s, p)
        p.color = skinColor
        canvas.drawCircle(22f * s, -30f * s, 8f * s, p)
        // Landing skids
        p.color = Color.parseColor("#263238")
        p.strokeWidth = 5f * s
        canvas.drawLine(-22f * s, 14f * s, -22f * s, 34f * s, p)
        canvas.drawLine(28f * s, 14f * s, 28f * s, 34f * s, p)
        canvas.drawLine(-46f * s, 34f * s, 56f * s, 34f * s, p)
        // Rotor mast & high-speed blurred main spinning blades
        canvas.drawRect(-4f * s, -66f * s, 6f * s, -46f * s, p)
        val bladeHalf = (96f * (0.35f + 0.65f * kotlin.math.abs(cos(t * 24f)))) * s
        p.color = Color.argb(180, 38, 50, 56)
        p.strokeWidth = 6f * s
        canvas.drawLine(-bladeHalf, -66f * s, bladeHalf, -66f * s, p)
        p.color = Color.argb(95, 224, 247, 250)
        canvas.drawOval(RectF(-102f * s, -72f * s, 102f * s, -60f * s), p)
        canvas.restore()
    }
}
