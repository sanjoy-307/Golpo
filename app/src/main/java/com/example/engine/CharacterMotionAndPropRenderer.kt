package com.example.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Dedicated articulated limb, vehicle movement, and character-object interaction renderer.
 * Ensures every story action (walk, run, ride, drive_car, ride_boat, ride_rickshaw,
 * sit, stand_up, climb_stairs, open_door, write, read, pickup, putdown, eat,
 * hold_lantern, hold_umbrella) produces unmistakable frame-by-frame physical motion.
 */
object CharacterMotionAndPropRenderer {

    val allMotionActions = setOf(
        "walk", "run", "ride", "drive_car", "ride_boat", "ride_rickshaw",
        "climb_stairs", "climb_stairs_down", "sit", "stand_up", "open_door", "close_door", "write", "read",
        "pickup", "putdown", "eat", "hold_lantern", "hold_umbrella",
        "jump", "dance", "wave", "clap", "laugh", "turn", "look"
    ) + ExtendedVehicleRenderer.extendedVehicleActions

    val locomotionActions = setOf(
        "walk", "run", "ride", "drive_car", "ride_boat", "ride_rickshaw", "climb_stairs", "climb_stairs_down"
    ) + ExtendedVehicleRenderer.extendedVehicleActions

    val vehicleActions = setOf("ride", "drive_car", "ride_boat", "ride_rickshaw") + ExtendedVehicleRenderer.extendedVehicleActions

    /** Extra vertical lift (negative = upward) so climbing/rising changes real Y position. */
    fun computeElevationOffset(action: String, progress: Float, s: Float): Float = when (action) {
        "climb_stairs" -> {
            // Smooth stepped rise up 5 visible steps (matches staircase geometry)
            val p = progress.coerceIn(0f, 1f)
            val stepCount = 5f
            val rawStep = p * stepCount
            val stepIdx = rawStep.toInt().toFloat().coerceAtMost(stepCount - 1f)
            val frac = (rawStep - stepIdx).coerceIn(0f, 1f)
            // Ease smoothly onto each step tread
            val smoothFrac = frac * frac * (3f - 2f * frac)
            val heightUnits = stepIdx + smoothFrac
            -heightUnits * 18f * s
        }
        "climb_stairs_down" -> {
            val p = (1f - progress.coerceIn(0f, 1f))
            val stepCount = 5f
            val rawStep = p * stepCount
            val stepIdx = rawStep.toInt().toFloat().coerceAtMost(stepCount - 1f)
            val frac = (rawStep - stepIdx).coerceIn(0f, 1f)
            val smoothFrac = frac * frac * (3f - 2f * frac)
            -(stepIdx + smoothFrac) * 18f * s
        }
        else -> 0f
    }

    /** Computes seated-to-standing vertical drop for sit / stand_up / pickup / putdown. */
    fun computeBodyDropY(action: String, progress: Float, t: Float, s: Float): Float = when (action) {
        "sit" -> 22f * s + sin(t * 2.1f) * 1.4f * s
        "stand_up" -> {
            val rise = ((progress - 0.15f) / 0.65f).coerceIn(0f, 1f)
            val eased = rise * rise * (3f - 2f * rise)
            (1f - eased) * 24f * s
        }
        "pickup" -> {
            val bend = sin(progress.coerceIn(0f, 1f) * PI.toFloat()).coerceIn(0f, 1f)
            bend * 26f * s
        }
        "putdown" -> {
            val bend = sin(progress.coerceIn(0f, 1f) * PI.toFloat()).coerceIn(0f, 1f)
            bend * 24f * s
        }
        "climb_stairs", "climb_stairs_down" -> -abs(sin(t * 8f)) * 5.5f * s
        "write" -> sin(t * 3.5f) * 1.8f * s
        "read" -> sin(t * 2.0f) * 1.2f * s
        "eat" -> sin(t * 2.6f) * 1.4f * s
        "open_door", "close_door" -> sin(t * 3.2f) * 1.6f * s
        "drive_car", "ride_bus", "ride_truck", "ride_train" -> sin(t * 16f) * 2.2f * s
        "ride_boat", "ride_launch", "ride_ship", "ride_speedboat" -> sin(t * 3.1f) * 5.5f * s
        "ride_rickshaw", "ride_motorcycle" -> sin(t * 11f) * 3.2f * s
        "fly_airplane", "fly_helicopter" -> sin(t * 3.4f) * 7.0f * s
        else -> 0f
    }

    /**
     * Draws an articulated two-segment leg (thigh + shin + shoe) in character-local coords.
     */
    fun drawArticulatedLeg(
        canvas: Canvas,
        hipX: Float,
        hipY: Float,
        kneeX: Float,
        kneeY: Float,
        ankleX: Float,
        ankleY: Float,
        s: Float,
        pantsColor: Int,
        stroke: Paint,
        drawShoe: Boolean = true,
        shoeFacingRight: Boolean = true
    ) {
        val segPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pantsColor
            style = Paint.Style.STROKE
            strokeWidth = 13.5f * s
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val outline = Paint(stroke).apply {
            strokeWidth = 17.5f * s
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = Path().apply {
            moveTo(hipX, hipY)
            lineTo(kneeX, kneeY)
            lineTo(ankleX, ankleY)
        }
        canvas.drawPath(path, outline)
        canvas.drawPath(path, segPaint)

        if (drawShoe) {
            val shoePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#2B2632")
                style = Paint.Style.FILL
            }
            val dir = if (shoeFacingRight) 1f else -1f
            canvas.drawOval(
                RectF(
                    ankleX - (if (dir > 0f) 6f else 13f) * s,
                    ankleY - 4f * s,
                    ankleX + (if (dir > 0f) 13f else 6f) * s,
                    ankleY + 5f * s
                ),
                shoePaint
            )
            // Subtle shoe sole highlight
            shoePaint.color = Color.parseColor("#ECEFF1")
            canvas.drawLine(
                ankleX - 4f * s,
                ankleY + 3.5f * s,
                ankleX + 10f * s * dir,
                ankleY + 3.5f * s,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B0BEC5"); strokeWidth = 1.6f * s }
            )
        }
    }

    /**
     * Draws an articulated two-segment arm (upper arm + forearm + hand) in character-local coords.
     */
    fun drawArticulatedArm(
        canvas: Canvas,
        shoulderX: Float,
        shoulderY: Float,
        elbowX: Float,
        elbowY: Float,
        handX: Float,
        handY: Float,
        s: Float,
        sleeveColor: Int,
        skinColor: Int,
        stroke: Paint
    ) {
        val outline = Paint(stroke).apply {
            strokeWidth = 14.5f * s
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val sleeve = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = sleeveColor
            style = Paint.Style.STROKE
            strokeWidth = 11f * s
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val p = Path().apply {
            moveTo(shoulderX, shoulderY)
            lineTo(elbowX, elbowY)
            lineTo(handX, handY)
        }
        canvas.drawPath(p, outline)
        canvas.drawPath(p, sleeve)
        val handFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = skinColor }
        canvas.drawCircle(handX, handY, 6.0f * s, handFill)
        canvas.drawCircle(handX, handY, 6.0f * s, Paint(stroke).apply { strokeWidth = 1.6f * s })
    }

    /**
     * Returns true if this action has custom world-anchored environment props
     * (chair, hinged door, staircase, chalkboard writing overlay, pickup parcel).
     */
    fun drawActionBackdropProp(
        canvas: Canvas,
        action: String,
        cx: Float,
        baseFootY: Float,
        startX: Float,
        endX: Float,
        w: Float,
        s: Float,
        progress: Float,
        t: Float,
        locationId: String
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (action) {
            "sit", "stand_up" -> {
                drawWoodenChair(canvas, cx - 2f * s, baseFootY, s, p)
            }
            "open_door" -> {
                val doorX = cx + 46f * s
                drawHingedDoor(canvas, doorX, baseFootY, s, progress, t, p, isClosing = false)
            }
            "close_door" -> {
                val doorX = cx + 46f * s
                drawHingedDoor(canvas, doorX, baseFootY, s, progress, t, p, isClosing = true)
            }
            "climb_stairs", "climb_stairs_down" -> {
                drawStaircase(canvas, startX * w, endX * w, baseFootY, s, p)
            }
            "write" -> {
                drawActiveChalkboard(canvas, cx + 10f * s, baseFootY, s, progress, t, locationId == "classroom", p)
            }
            "pickup", "putdown" -> {
                drawInteractiveParcel(canvas, cx, baseFootY, s, action, progress, p)
            }
        }
    }

    private fun drawWoodenChair(canvas: Canvas, cx: Float, footY: Float, s: Float, p: Paint) {
        // Ground shadow
        p.color = Color.argb(55, 0, 0, 0)
        canvas.drawOval(RectF(cx - 34f * s, footY - 5f * s, cx + 34f * s, footY + 7f * s), p)
        val woodDark = Color.parseColor("#5D4037")
        val woodMid = Color.parseColor("#8D5B4C")
        val woodLight = Color.parseColor("#A9745B")
        val seatY = footY - 36f * s
        // Backrest posts + slats
        p.color = woodDark
        canvas.drawRoundRect(RectF(cx - 32f * s, footY - 94f * s, cx - 24f * s, seatY + 4f * s), 3f * s, 3f * s, p)
        p.color = woodLight
        canvas.drawRoundRect(RectF(cx - 33f * s, footY - 92f * s, cx - 22f * s, footY - 64f * s), 4f * s, 4f * s, p)
        // Rear & front legs
        p.color = woodDark
        canvas.drawRect(cx - 28f * s, seatY, cx - 20f * s, footY, p)
        canvas.drawRect(cx + 18f * s, seatY, cx + 26f * s, footY, p)
        // Seat cushion
        p.color = woodMid
        canvas.drawRoundRect(RectF(cx - 30f * s, seatY - 7f * s, cx + 30f * s, seatY + 4f * s), 5f * s, 5f * s, p)
    }

    private fun drawHingedDoor(
        canvas: Canvas,
        doorCenterX: Float,
        footY: Float,
        s: Float,
        progress: Float,
        t: Float,
        p: Paint,
        isClosing: Boolean = false
    ) {
        // Smooth door opening (0 -> 1) or closing (1 -> 0)
        val rawFrac = ((progress - 0.14f) / 0.65f).coerceIn(0f, 1f)
        val smoothFrac = rawFrac * rawFrac * (3f - 2f * rawFrac)
        val eased = if (isClosing) 1f - smoothFrac else smoothFrac
        val doorW = 68f * s
        val doorH = 152f * s
        val left = doorCenterX - doorW * 0.5f
        val top = footY - doorH

        // Outer timber doorframe
        p.color = Color.parseColor("#4E342E")
        canvas.drawRoundRect(RectF(left - 8f * s, top - 8f * s, left + doorW + 8f * s, footY + 2f * s), 6f * s, 6f * s, p)

        // Warm glowing interior revealed behind swinging door
        val insideGrad = LinearGradient(
            left, top, left + doorW, footY,
            Color.parseColor("#FFF8C4"), Color.parseColor("#FFB300"), Shader.TileMode.CLAMP
        )
        p.shader = insideGrad
        canvas.drawRect(left, top, left + doorW, footY, p)
        p.shader = null

        // Volumetric golden light beam spilling onto floor as door opens!
        if (eased > 0.08f) {
            val beamPath = Path().apply {
                moveTo(left + doorW * 0.1f, footY)
                lineTo(left + doorW, footY)
                lineTo(left + doorW + 90f * s * eased, footY + 34f * s)
                lineTo(left - 35f * s * eased, footY + 34f * s)
                close()
            }
            p.color = Color.argb((85 * eased).toInt().coerceIn(0, 110), 255, 224, 130)
            canvas.drawPath(beamPath, p)
        }

        // Swinging hinged door panel (hinged at right edge so perspective foreshortens left edge!)
        val hingeX = left + doorW
        val panelW = (doorW * (1f - eased * 0.80f)).coerceAtLeast(10f * s)
        val slantY = eased * 18f * s
        val doorPath = Path().apply {
            moveTo(hingeX - panelW, top - slantY * 0.4f)
            lineTo(hingeX, top)
            lineTo(hingeX, footY)
            lineTo(hingeX - panelW, footY + slantY)
            close()
        }
        p.color = Color.parseColor("#795548")
        canvas.drawPath(doorPath, p)
        p.color = Color.parseColor("#3E2723")
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.6f * s
        canvas.drawPath(doorPath, p)
        p.style = Paint.Style.FILL

        // Moving inner panel trim & brass doorknob
        p.color = Color.parseColor("#6D4C41")
        if (panelW > 20f * s) {
            canvas.drawRect(
                hingeX - panelW * 0.82f, top + 16f * s,
                hingeX - panelW * 0.18f, top + 66f * s, p
            )
            canvas.drawRect(
                hingeX - panelW * 0.82f, top + 82f * s,
                hingeX - panelW * 0.18f, footY - 16f * s, p
            )
        }
        val knobX = hingeX - panelW * 0.84f
        val knobY = top + doorH * 0.56f + sin(t * 2f) * 0.6f * s
        p.color = Color.parseColor("#FFD54F")
        canvas.drawCircle(knobX, knobY, 5.2f * s, p)
        p.color = Color.parseColor("#8D6E63")
        canvas.drawCircle(knobX, knobY, 2.0f * s, p)
    }

    private fun drawStaircase(canvas: Canvas, xStart: Float, xEnd: Float, baseFootY: Float, s: Float, p: Paint) {
        val left = minOf(xStart, xEnd) - 24f * s
        val right = maxOf(xStart, xEnd) + 46f * s
        val span = (right - left).coerceAtLeast(180f * s)
        val steps = 5
        val stepW = span / steps
        val stepH = 18f * s

        for (i in 0 until steps) {
            val sx = left + i * stepW
            val sy = baseFootY - i * stepH
            // Vertical riser
            p.color = Color.parseColor("#5D4037")
            canvas.drawRect(sx, sy - stepH, right, baseFootY + 8f * s, p)
            // Tread top highlight
            p.color = Color.parseColor("#A1887F")
            canvas.drawRoundRect(RectF(sx - 2f * s, sy - stepH - 4f * s, sx + stepW + 4f * s, sy - stepH + 3f * s), 2f * s, 2f * s, p)
            // Riser edge shadow
            p.color = Color.parseColor("#3E2723")
            canvas.drawLine(sx, sy - stepH, sx, sy, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3E2723"); strokeWidth = 2f * s })
        }
        // Wooden handrail parallel to steps
        val railP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#4E342E")
            strokeWidth = 5.5f * s
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(left + 6f * s, baseFootY - 64f * s, right - 10f * s, baseFootY - steps * stepH - 64f * s, railP)
        railP.strokeWidth = 3.5f * s
        canvas.drawLine(left + 14f * s, baseFootY - 64f * s, left + 14f * s, baseFootY, railP)
        canvas.drawLine(right - 16f * s, baseFootY - steps * stepH - 64f * s, right - 16f * s, baseFootY - steps * stepH, railP)
    }

    private fun drawActiveChalkboard(
        canvas: Canvas,
        boardCenterX: Float,
        footY: Float,
        s: Float,
        progress: Float,
        t: Float,
        alreadyInClassroom: Boolean,
        p: Paint
    ) {
        val boardW = 148f * s
        val boardH = 88f * s
        val left = boardCenterX - boardW * 0.12f
        val top = footY - 224f * s
        if (!alreadyInClassroom) {
            // Standalone wooden easel chalkboard
            p.color = Color.parseColor("#4E342E")
            canvas.drawLine(left + 14f * s, top + boardH, left + 2f * s, footY, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4E342E"); strokeWidth = 5f * s })
            canvas.drawLine(left + boardW - 14f * s, top + boardH, left + boardW - 2f * s, footY, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4E342E"); strokeWidth = 5f * s })
            canvas.drawRoundRect(RectF(left - 6f * s, top - 6f * s, left + boardW + 6f * s, top + boardH + 6f * s), 8f * s, 8f * s, p)
            p.color = Color.parseColor("#1D4B43")
            canvas.drawRoundRect(RectF(left, top, left + boardW, top + boardH), 5f * s, 5f * s, p)
        }
        // Progressively appearing live chalk strokes matching teacher's writing arm!
        val chalk = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5FBE7")
            style = Paint.Style.STROKE
            strokeWidth = 3.2f * s
            strokeCap = Paint.Cap.ROUND
        }
        val lineCount = 4
        val pClamped = progress.coerceIn(0f, 1f)
        for (i in 0 until lineCount) {
            val lineStart = i * 0.22f
            val lineProg = ((pClamped - lineStart) / 0.22f).coerceIn(0f, 1f)
            if (lineProg > 0f) {
                val ly = top + 18f * s + i * 16f * s
                val lx1 = left + 14f * s
                val targetLen = (boardW - 32f * s) * (if (i % 2 == 0) 0.92f else 0.72f)
                val lx2 = lx1 + targetLen * lineProg
                chalk.color = if (i == 3) Color.parseColor("#FFE082") else Color.parseColor("#F5FBE7")
                canvas.drawLine(lx1, ly, lx2, ly + sin(t * 9f + i) * 1.1f * s, chalk)
                if (lineProg < 1f) {
                    // Active chalk tip spark
                    p.color = Color.WHITE
                    canvas.drawCircle(lx2, ly, 3.8f * s, p)
                }
            }
        }
    }

    private fun drawInteractiveParcel(
        canvas: Canvas,
        cx: Float,
        footY: Float,
        s: Float,
        action: String,
        progress: Float,
        p: Paint
    ) {
        val raw = progress.coerceIn(0f, 1f)
        // Smooth transition between floor and carried chest height
        val liftFrac = if (action == "pickup") {
            ((raw - 0.35f) / 0.45f).coerceIn(0f, 1f)
        } else {
            1f - ((raw - 0.25f) / 0.45f).coerceIn(0f, 1f)
        }
        val bx = cx + (30f * s - 6f * s * liftFrac)
        val by = footY - 12f * s - liftFrac * 62f * s
        val bw = 28f * s
        val bh = 22f * s
        // Box body
        p.color = Color.parseColor("#D9822B")
        canvas.drawRoundRect(RectF(bx - bw * 0.5f, by - bh * 0.5f, bx + bw * 0.5f, by + bh * 0.5f), 4f * s, 4f * s, p)
        // Tape & highlight
        p.color = Color.parseColor("#FFE082")
        canvas.drawRect(bx - 4f * s, by - bh * 0.5f, bx + 4f * s, by + bh * 0.5f, p)
        p.color = Color.parseColor("#5D4037")
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f * s
        canvas.drawRoundRect(RectF(bx - bw * 0.5f, by - bh * 0.5f, bx + bw * 0.5f, by + bh * 0.5f), 4f * s, 4f * s, p)
        p.style = Paint.Style.FILL
    }

    /** Draws animated vehicle surrounding/carrying the character. */
    fun drawMovingVehicle(
        canvas: Canvas,
        action: String,
        cx: Float,
        footY: Float,
        s: Float,
        t: Float,
        flipLeft: Boolean,
        shirtColor: Int,
        skinColor: Int,
        hairColor: Int,
        isSpeaking: Boolean,
        mouthOpenness: Float
    ) {
        canvas.save()
        canvas.translate(cx, footY)
        if (flipLeft) canvas.scale(-1f, 1f)
        when (action) {
            "drive_car" -> drawCartoonCar(canvas, s, t, shirtColor, skinColor, hairColor, isSpeaking, mouthOpenness)
            "ride_boat" -> drawMovingBoat(canvas, s, t, shirtColor, skinColor, hairColor, isSpeaking, mouthOpenness)
            "ride_rickshaw" -> drawMovingRickshaw(canvas, s, t, shirtColor, skinColor, hairColor, isSpeaking, mouthOpenness)
            else -> ExtendedVehicleRenderer.drawExtendedVehicle(canvas, action, s, t, shirtColor, skinColor, hairColor, isSpeaking, mouthOpenness)
        }
        canvas.restore()
    }

    private fun drawSpokedWheel(canvas: Canvas, wx: Float, wy: Float, r: Float, rot: Float, s: Float) {
        val tireP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1F232D")
            style = Paint.Style.STROKE
            strokeWidth = 6.5f * s
        }
        val hubP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#ECEFF1") }
        val spokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#B0BEC5")
            strokeWidth = 2f * s
        }
        canvas.drawCircle(wx, wy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#37474F") })
        canvas.drawCircle(wx, wy, r, tireP)
        for (k in 0..3) {
            val a = rot + k * (PI / 4f).toFloat()
            canvas.drawLine(
                wx + cos(a) * r * 0.85f, wy + sin(a) * r * 0.85f,
                wx - cos(a) * r * 0.85f, wy - sin(a) * r * 0.85f,
                spokeP
            )
        }
        canvas.drawCircle(wx, wy, r * 0.25f, hubP)
    }

    private fun drawCartoonCar(
        canvas: Canvas,
        s: Float,
        t: Float,
        shirtColor: Int,
        skinColor: Int,
        hairColor: Int,
        isSpeaking: Boolean,
        mouthOpenness: Float
    ) {
        val bounce = sin(t * 18f) * 2.4f * s
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Shadow
        p.color = Color.argb(72, 0, 0, 0)
        canvas.drawOval(RectF(-102f * s, -6f * s, 102f * s, 10f * s), p)
        // Exhaust puff trail
        for (i in 0..2) {
            val drift = ((t * 55f + i * 24f) % 58f) * s
            val alpha = ((1f - drift / (58f * s)) * 120f).toInt().coerceIn(0, 120)
            p.color = Color.argb(alpha, 230, 235, 240)
            canvas.drawCircle(-104f * s - drift, -18f * s - sin(t * 6f + i) * 6f * s, (7f + i * 3.5f) * s, p)
        }
        // Headlight cone
        val beam = Path().apply {
            moveTo(96f * s, -42f * s + bounce)
            lineTo(175f * s, -68f * s)
            lineTo(175f * s, -12f * s)
            close()
        }
        p.shader = LinearGradient(96f * s, -40f * s, 175f * s, -40f * s, Color.argb(120, 255, 245, 157), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawPath(beam, p)
        p.shader = null

        canvas.save()
        canvas.translate(0f, bounce)
        // Cabin upper frame
        p.color = Color.parseColor("#E53935")
        val bodyPath = Path().apply {
            moveTo(-94f * s, -28f * s)
            lineTo(-86f * s, -64f * s)
            lineTo(-48f * s, -68f * s)
            lineTo(-26f * s, -108f * s)
            lineTo(36f * s, -108f * s)
            lineTo(62f * s, -68f * s)
            lineTo(96f * s, -60f * s)
            lineTo(98f * s, -28f * s)
            close()
        }
        canvas.drawPath(bodyPath, p)
        // Crisp outline
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * s
        p.color = Color.parseColor("#263238")
        canvas.drawPath(bodyPath, p)
        p.style = Paint.Style.FILL

        // Windows + Driver clearly visible inside!
        p.color = Color.parseColor("#B3E5FC")
        canvas.drawRoundRect(RectF(-40f * s, -100f * s, 50f * s, -64f * s), 10f * s, 10f * s, p)
        // Driver shoulders + head + hair + moving mouth
        p.color = shirtColor
        canvas.drawRoundRect(RectF(-16f * s, -76f * s, 20f * s, -63f * s), 6f * s, 6f * s, p)
        p.color = skinColor
        canvas.drawCircle(2f * s, -84f * s, 13f * s, p)
        p.color = hairColor
        canvas.drawArc(RectF(-11f * s, -97f * s, 15f * s, -80f * s), 180f, 180f, true, p)
        p.color = Color.BLACK
        canvas.drawCircle(7f * s, -85f * s, 2.0f * s, p)
        if (isSpeaking || mouthOpenness > 0.08f) {
            p.color = Color.parseColor("#9B2226")
            canvas.drawOval(RectF(5f * s, -80f * s, 11f * s, -75f * s), p)
        }
        // Steering wheel
        p.color = Color.parseColor("#263238")
        p.strokeWidth = 3f * s
        canvas.drawLine(24f * s, -64f * s, 32f * s, -78f * s, p)

        // Headlight & bumper accent
        p.color = Color.parseColor("#FFF59D")
        canvas.drawOval(RectF(88f * s, -54f * s, 100f * s, -40f * s), p)
        p.color = Color.parseColor("#FFAB91")
        canvas.drawRect(-96f * s, -50f * s, -88f * s, -38f * s, p)
        canvas.restore()

        // Rapidly spinning wheels grounded on road
        val rot = t * 11f
        drawSpokedWheel(canvas, -54f * s, -22f * s, 22f * s, rot, s)
        drawSpokedWheel(canvas, 54f * s, -22f * s, 22f * s, rot, s)
    }

    private fun drawMovingBoat(
        canvas: Canvas,
        s: Float,
        t: Float,
        shirtColor: Int,
        skinColor: Int,
        hairColor: Int,
        isSpeaking: Boolean,
        mouthOpenness: Float
    ) {
        val bobY = sin(t * 3.2f) * 6f * s
        val tilt = sin(t * 2.4f) * 3.5f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Expanding water wake behind boat
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * s
        for (i in 0..3) {
            val wakeX = -88f * s - ((t * 48f + i * 26f) % 82f) * s
            val alpha = ((1f - i * 0.22f) * 180f).toInt().coerceIn(40, 180)
            p.color = Color.argb(alpha, 230, 248, 255)
            canvas.drawArc(RectF(wakeX - 18f * s, -6f * s, wakeX + 18f * s, 10f * s), 190f, 160f, false, p)
        }
        p.style = Paint.Style.FILL

        canvas.save()
        canvas.translate(0f, bobY)
        canvas.rotate(tilt)

        // Seated boatman / traveler inside hull
        p.color = shirtColor
        canvas.drawRoundRect(RectF(-22f * s, -78f * s, 16f * s, -32f * s), 10f * s, 10f * s, p)
        p.color = skinColor
        canvas.drawCircle(-3f * s, -96f * s, 18f * s, p)
        p.color = hairColor
        canvas.drawArc(RectF(-21f * s, -114f * s, 15f * s, -92f * s), 180f, 180f, true, p)
        p.color = Color.BLACK
        canvas.drawCircle(4f * s, -98f * s, 2.6f * s, p)
        if (isSpeaking || mouthOpenness > 0.08f) {
            p.color = Color.parseColor("#9B2226")
            canvas.drawOval(RectF(1f * s, -91f * s, 9f * s, -85f * s), p)
        }

        // Animated rowing oar dipping in & out of the water!
        val oarSweep = sin(t * 4.5f)
        val gripX = 2f * s + oarSweep * 10f * s
        val gripY = -58f * s - cos(t * 4.5f) * 5f * s
        val bladeX = -32f * s + oarSweep * 24f * s
        val bladeY = 4f * s + cos(t * 4.5f) * 9f * s
        p.color = Color.parseColor("#4E342E")
        p.strokeWidth = 5f * s
        p.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(gripX, gripY, bladeX, bladeY, p)
        canvas.drawOval(RectF(bladeX - 10f * s, bladeY - 6f * s, bladeX + 10f * s, bladeY + 6f * s), p)

        // Carved wooden Bangladeshi boat hull
        val hull = Path().apply {
            moveTo(-98f * s, -44f * s)
            quadTo(-56f * s, -28f * s, 0f, -34f * s)
            quadTo(56f * s, -28f * s, 102f * s, -48f * s)
            quadTo(72f * s, -2f * s, 0f, 2f * s)
            quadTo(-72f * s, -2f * s, -98f * s, -44f * s)
            close()
        }
        p.color = Color.parseColor("#6D4C41")
        canvas.drawPath(hull, p)
        p.color = Color.parseColor("#4E342E")
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * s
        canvas.drawPath(hull, p)
        // Bright decorative gunwale stripe
        p.color = Color.parseColor("#FFB300")
        canvas.drawLine(-72f * s, -32f * s, 72f * s, -34f * s, p)
        p.style = Paint.Style.FILL
        canvas.restore()
    }

    private fun drawMovingRickshaw(
        canvas: Canvas,
        s: Float,
        t: Float,
        shirtColor: Int,
        skinColor: Int,
        hairColor: Int,
        isSpeaking: Boolean,
        mouthOpenness: Float
    ) {
        val bounce = sin(t * 12f) * 3f * s
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Ground shadow
        p.color = Color.argb(65, 0, 0, 0)
        canvas.drawOval(RectF(-86f * s, -5f * s, 86f * s, 9f * s), p)

        // Wheels spinning
        val rot = t * 9f
        drawSpokedWheel(canvas, -52f * s, -26f * s, 26f * s, rot, s)
        drawSpokedWheel(canvas, 56f * s, -22f * s, 22f * s, rot, s)

        canvas.save()
        canvas.translate(0f, bounce)
        // Colorful Bangladeshi floral canopy hood
        val hood = Path().apply {
            moveTo(-78f * s, -52f * s)
            quadTo(-74f * s, -126f * s, -14f * s, -122f * s)
            lineTo(-10f * s, -52f * s)
            close()
        }
        p.color = Color.parseColor("#D81B60")
        canvas.drawPath(hood, p)
        p.color = Color.parseColor("#FFD54F")
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * s
        canvas.drawPath(hood, p)
        p.style = Paint.Style.FILL

        // Passenger seated comfortably inside rear seat
        p.color = shirtColor
        canvas.drawRoundRect(RectF(-56f * s, -84f * s, -20f * s, -48f * s), 8f * s, 8f * s, p)
        p.color = skinColor
        canvas.drawCircle(-38f * s, -98f * s, 14f * s, p)
        p.color = hairColor
        canvas.drawArc(RectF(-52f * s, -112f * s, -24f * s, -94f * s), 180f, 180f, true, p)

        // Puller/pedaler on front saddle leaning forward
        val pedalBob = sin(t * 10f) * 6f * s
        p.color = Color.parseColor("#1E88E5")
        canvas.drawRoundRect(RectF(8f * s, -78f * s + pedalBob * 0.25f, 34f * s, -42f * s), 8f * s, 8f * s, p)
        p.color = Color.parseColor("#C68642")
        canvas.drawCircle(24f * s, -92f * s, 13f * s, p)
        p.color = Color.parseColor("#212121")
        canvas.drawArc(RectF(11f * s, -105f * s, 37f * s, -88f * s), 180f, 180f, true, p)
        // Pedaling leg moving in circle
        p.color = Color.parseColor("#37474F")
        p.strokeWidth = 8f * s
        p.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(22f * s, -44f * s, 26f * s + pedalBob, -24f * s, p)
        // Arm reaching handlebars
        p.color = Color.parseColor("#C68642")
        p.strokeWidth = 7f * s
        canvas.drawLine(28f * s, -72f * s, 48f * s, -62f * s, p)

        // Frame connecting rear carriage & front fork
        p.color = Color.parseColor("#00897B")
        p.strokeWidth = 5f * s
        canvas.drawLine(-52f * s, -28f * s, 22f * s, -28f * s, p)
        canvas.drawLine(22f * s, -28f * s, 48f * s, -68f * s, p)
        canvas.drawLine(48f * s, -68f * s, 56f * s, -22f * s, p)
        // Passenger seat base
        p.color = Color.parseColor("#4A148C")
        canvas.drawRoundRect(RectF(-66f * s, -54f * s, -12f * s, -36f * s), 6f * s, 6f * s, p)
        if (isSpeaking || mouthOpenness > 0.08f) {
            p.color = Color.parseColor("#9B2226")
            canvas.drawOval(RectF(-36f * s, -94f * s, -29f * s, -89f * s), p)
        }
        canvas.restore()
    }

    /** Draws handheld active props (open book, spoon/bowl, glowing lantern, umbrella, chalk). */
    fun drawActionHandProp(
        canvas: Canvas,
        action: String,
        handX: Float,
        handY: Float,
        headY: Float,
        headR: Float,
        bodyW: Float,
        shoulderY: Float,
        s: Float,
        t: Float,
        stroke: Paint
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (action) {
            "read" -> {
                // Open book held in front of chest with page flutter
                val bx = handX
                val by = handY - 6f * s
                p.color = Color.parseColor("#6A1B9A")
                canvas.drawRoundRect(RectF(bx - 22f * s, by - 14f * s, bx + 22f * s, by + 16f * s), 4f * s, 4f * s, p)
                p.color = Color.parseColor("#FFFDE7")
                canvas.drawRect(bx - 18f * s, by - 11f * s, bx - 1.5f * s, by + 12f * s, p)
                canvas.drawRect(bx + 1.5f * s, by - 11f * s, bx + 18f * s, by + 12f * s, p)
                // Turning page animation
                val flutter = sin(t * 2.8f) * 14f * s
                p.color = Color.parseColor("#FFF8E1")
                val pg = Path().apply {
                    moveTo(bx, by - 11f * s)
                    quadTo(bx + flutter, by - 16f * s, bx + flutter * 0.9f, by + 10f * s)
                    lineTo(bx, by + 12f * s)
                    close()
                }
                canvas.drawPath(pg, p)
                canvas.drawRoundRect(RectF(bx - 22f * s, by - 14f * s, bx + 22f * s, by + 16f * s), 4f * s, 4f * s, Paint(stroke).apply { strokeWidth = 1.6f * s })
            }
            "eat" -> {
                // Bowl near chest + spoon brought up to mouth
                val bowlX = bodyW * 0.36f
                val bowlY = shoulderY + 34f * s
                p.color = Color.parseColor("#26A69A")
                canvas.drawArc(RectF(bowlX - 15f * s, bowlY - 6f * s, bowlX + 15f * s, bowlY + 14f * s), 0f, 180f, true, p)
                p.color = Color.parseColor("#FFF9C4")
                canvas.drawOval(RectF(bowlX - 13f * s, bowlY - 8f * s, bowlX + 13f * s, bowlY + 2f * s), p)
                // Spoon tip at active eating hand
                p.color = Color.parseColor("#CFD8DC")
                p.strokeWidth = 3f * s
                canvas.drawLine(handX, handY, handX - 8f * s, handY - 6f * s, p)
                canvas.drawOval(RectF(handX - 13f * s, handY - 9f * s, handX - 5f * s, handY - 3f * s), p)
            }
            "hold_lantern" -> {
                val sway = sin(t * 3.4f) * 6f * s
                val lx = handX + sway
                val ly = handY + 24f * s
                // Glowing warm radial halo
                p.shader = RadialGradient(
                    lx, ly, 46f * s,
                    intArrayOf(Color.argb(175, 255, 213, 79), Color.argb(65, 255, 160, 0), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(lx, ly, 46f * s, p)
                p.shader = null
                p.color = Color.parseColor("#3E2723")
                p.strokeWidth = 2.6f * s
                canvas.drawLine(handX, handY, lx, ly - 14f * s, p)
                canvas.drawRoundRect(RectF(lx - 11f * s, ly - 16f * s, lx + 11f * s, ly - 10f * s), 3f * s, 3f * s, p)
                p.color = Color.parseColor("#FFB300")
                canvas.drawRoundRect(RectF(lx - 9f * s, ly - 10f * s, lx + 9f * s, ly + 10f * s), 4f * s, 4f * s, p)
                p.color = Color.parseColor("#FFF9C4")
                canvas.drawCircle(lx, ly, 5.2f * s, p)
            }
            "hold_umbrella" -> {
                val shaftX = handX
                val canopyTopY = headY - headR * 2.35f
                val canopyBaseY = headY - headR * 1.12f
                val halfW = headR * 2.25f
                val umbP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#3E2723")
                    style = Paint.Style.STROKE
                    strokeWidth = 3.2f * s
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawLine(shaftX, handY + 4f * s, shaftX, canopyTopY + 6f * s, umbP)
                p.color = Color.parseColor("#7E57C2")
                val dome = RectF(shaftX - halfW, canopyTopY, shaftX + halfW, canopyBaseY + (canopyBaseY - canopyTopY) * 0.9f)
                canvas.drawArc(dome, 180f, 180f, true, p)
                p.color = Color.parseColor("#311B92")
                p.style = Paint.Style.STROKE
                p.strokeWidth = 2.4f * s
                canvas.drawArc(dome, 180f, 180f, true, p)
                // Animated raindrop splashes bouncing off umbrella dome
                p.color = Color.argb(190, 210, 240, 255)
                p.strokeWidth = 2f * s
                for (i in -1..1) {
                    val bounce = ((t * 5f + i * 0.35f) % 1f)
                    val sx = shaftX + i * halfW * 0.45f
                    val sy = canopyTopY + 8f * s - bounce * 10f * s
                    canvas.drawCircle(sx, sy, (2.2f + bounce * 1.8f) * s, p)
                }
            }
            "write" -> {
                // Chalk stick held at moving hand tip + tiny dust puff
                p.color = Color.WHITE
                canvas.drawLine(handX - 2f * s, handY, handX + 10f * s, handY - 4f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 4f * s; strokeCap = Paint.Cap.ROUND })
                p.color = Color.argb(130, 255, 255, 255)
                canvas.drawCircle(handX + 11f * s, handY - 4f * s + sin(t * 14f) * 3f * s, 3.2f * s, p)
            }
        }
    }

    /** Upgrades static standalone props ("boat", "rickshaw") in CartoonCanvasRenderer.drawProps. */
    fun drawAnimatedStandaloneProp(
        canvas: Canvas,
        prop: String,
        px: Float,
        py: Float,
        unit: Float,
        t: Float,
        paint: Paint
    ): Boolean {
        val s = (unit / 36f).coerceAtLeast(0.5f)
        return when (prop) {
            "boat" -> {
                val drift = sin(t * 1.1f) * unit * 0.4f
                val bob = sin(t * 3.0f) * unit * 0.08f
                canvas.save()
                canvas.translate(px + drift, py + bob)
                val hull = Path().apply {
                    moveTo(-unit * 1.05f, -unit * 0.35f)
                    quadTo(0f, -unit * 0.22f, unit * 1.08f, -unit * 0.40f)
                    quadTo(unit * 0.72f, unit * 0.14f, 0f, unit * 0.18f)
                    quadTo(-unit * 0.72f, unit * 0.14f, -unit * 1.05f, -unit * 0.35f)
                    close()
                }
                paint.color = Color.parseColor("#6D4C41")
                canvas.drawPath(hull, paint)
                paint.color = Color.parseColor("#FFB300")
                paint.strokeWidth = 3f
                canvas.drawLine(-unit * 0.75f, -unit * 0.22f, unit * 0.75f, -unit * 0.24f, paint)
                canvas.restore()
                true
            }
            "rickshaw" -> {
                val drift = ((t * 28f) % (unit * 3.2f)) - unit * 1.6f
                drawMovingRickshaw(
                    canvas = canvas.apply { save(); translate(px + drift, py) },
                    s = s * 0.85f,
                    t = t,
                    shirtColor = Color.parseColor("#2E7D32"),
                    skinColor = Color.parseColor("#D49B6A"),
                    hairColor = Color.parseColor("#212121"),
                    isSpeaking = false,
                    mouthOpenness = 0f
                )
                canvas.restore()
                true
            }
            else -> false
        }
    }
}
