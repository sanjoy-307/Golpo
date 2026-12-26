package com.example.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.example.domain.CharacterProfile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Original 2D cinematic fantasy / sci-fi / creature / robotic & atmospheric VFX renderer.
 * All silhouettes, energy effects, and compositions are 100% original procedural artwork
 * built on Android Canvas/Skia for Golpokar's stylized 2D animation pipeline.
 */
object CinematicVfxRenderer {

    val vfxPropIds = setOf(
        "energy_beam",
        "energy_shield",
        "shockwave",
        "portal_vortex",
        "red_eruption",
        "smoke_plume",
        "lightning"
    )

    val widescreenFormats = setOf("cinematic_action", "robotic", "fantasy_adventure", "drama")

    private fun parseHex(hex: String?, fallback: Int): Int {
        if (hex.isNullOrBlank()) return fallback
        return try {
            Color.parseColor(hex.trim())
        } catch (_: Exception) {
            fallback
        }
    }

    private fun shadeColor(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(color), r, g, b)
    }

    fun isSpecialSilhouette(species: String): Boolean =
        species == "robot" || species == "creature" || species == "monster" || species == "humanoid"

    /**
     * Draws an original stylized silhouette for robot, humanoid guardian, or colossal creature/monster.
     */
    fun drawSpecialCharacter(
        canvas: Canvas,
        character: CharacterProfile,
        cx: Float,
        footY: Float,
        baseScale: Float,
        action: String,
        expression: String,
        lookAtSign: Float,
        isSpeaking: Boolean,
        t: Float,
        mouthOpenness: Float = -1f
    ) {
        val facing = when (character.faceDirection) {
            "left" -> -1f
            "right" -> 1f
            else -> if (lookAtSign < -0.1f) -1f else 1f
        }
        when (character.species) {
            "creature", "monster" -> drawGuardianCreature(
                canvas, character, cx, footY, baseScale, action, expression, facing, isSpeaking, t, mouthOpenness
            )
            "robot" -> drawArmoredRobot(
                canvas, character, cx, footY, baseScale, action, expression, facing, isSpeaking, t
            )
            "humanoid" -> drawSkyHumanoidHero(
                canvas, character, cx, footY, baseScale, action, expression, facing, isSpeaking, t
            )
        }
    }

    private fun drawGuardianCreature(
        canvas: Canvas,
        ch: CharacterProfile,
        cx: Float,
        footY: Float,
        baseScale: Float,
        action: String,
        expression: String,
        facing: Float,
        isSpeaking: Boolean,
        t: Float,
        mouthOpenness: Float
    ) {
        val s = baseScale * 1.02f
        val bodyCol = parseHex(ch.shirtColorHex, Color.parseColor("#2A303E"))
        val bellyCol = parseHex(ch.pantsColorHex, Color.parseColor("#3F485A"))
        val energyCol = when (expression) {
            "angry", "excited" -> Color.parseColor("#FF3B30")
            "scared", "sad" -> Color.parseColor("#5AC8FA")
            else -> parseHex(ch.hairColorHex, Color.parseColor("#FF6B4A"))
        }
        val bobY = when (action) {
            "jump" -> -abs(sin(t * 5.2f)) * 26f * s
            "run", "walk" -> -abs(sin(t * 4.5f)) * 10f * s
            "angry" -> sin(t * 14f) * 3f * s
            else -> sin(t * 1.9f) * 4.5f * s
        }
        val lean = when (action) {
            "angry" -> 5f * facing
            "run" -> 8f * facing
            else -> sin(t * 1.4f) * 1.5f
        }

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.argb(215, 10, 12, 18)
            strokeWidth = 3.0f * s.coerceAtLeast(0.8f)
            strokeJoin = Paint.Join.ROUND
        }

        canvas.save()
        canvas.translate(cx, footY + bobY)
        // Ground contact shadow
        p.color = Color.argb(105, 0, 0, 0)
        canvas.drawOval(RectF(-86f * s, -10f * s, 86f * s, 14f * s), p)

        canvas.rotate(lean)
        canvas.scale(facing, 1f)

        // Glowing dorsal aura when roaring / angry / excited
        val pulse = 0.72f + 0.28f * sin(t * 5.2f)
        if (expression == "angry" || expression == "excited" || isSpeaking) {
            val aura = RadialGradient(
                -10f * s, -135f * s, 118f * s * pulse,
                intArrayOf(
                    Color.argb((125 * pulse).toInt(), Color.red(energyCol), Color.green(energyCol), Color.blue(energyCol)),
                    Color.TRANSPARENT
                ),
                null,
                Shader.TileMode.CLAMP
            )
            p.shader = aura
            canvas.drawCircle(-10f * s, -135f * s, 118f * s * pulse, p)
            p.shader = null
        }

        // Massive curved tail sweeping behind
        val tailSway = sin(t * 2.2f) * 14f * s
        val tailPath = Path().apply {
            moveTo(-36f * s, -46f * s)
            quadTo(-92f * s, -36f * s + tailSway, -124f * s, -84f * s + tailSway)
            quadTo(-98f * s, -72f * s + tailSway * 0.7f, -44f * s, -82f * s)
            close()
        }
        p.color = shadeColor(bodyCol, 0.78f)
        canvas.drawPath(tailPath, p)
        canvas.drawPath(tailPath, stroke)

        // Jagged dorsal energy crystal fins along spine
        val finSpecs = listOf(
            Triple(-62f, -92f, 26f),
            Triple(-44f, -122f, 38f),
            Triple(-30f, -152f, 44f),
            Triple(-16f, -180f, 34f)
        )
        finSpecs.forEachIndexed { idx, (fx, fy, fh) ->
            val finPath = Path().apply {
                moveTo((fx - 10f) * s, (fy + 16f) * s)
                lineTo((fx - 26f) * s, (fy - fh * 0.55f) * s)
                lineTo((fx + 6f) * s, (fy - 8f) * s)
                close()
            }
            p.color = shadeColor(bodyCol, 0.65f)
            canvas.drawPath(finPath, p)
            // Glowing crystal ridge
            p.color = energyCol
            p.alpha = (165 + (sin(t * 5f + idx) * 70f).toInt()).coerceIn(90, 255)
            val glowFin = Path().apply {
                moveTo((fx - 12f) * s, (fy + 8f) * s)
                lineTo((fx - 22f) * s, (fy - fh * 0.48f) * s)
                lineTo((fx - 2f) * s, (fy - 4f) * s)
                close()
            }
            canvas.drawPath(glowFin, p)
            p.alpha = 255
        }

        // Heavy armored legs & claws
        p.color = shadeColor(bodyCol, 0.85f)
        val lLeg = RectF(-46f * s, -68f * s, -8f * s, -4f * s)
        val rLeg = RectF(6f * s, -68f * s, 44f * s, -4f * s)
        canvas.drawRoundRect(lLeg, 18f * s, 18f * s, p)
        canvas.drawRoundRect(lLeg, 18f * s, 18f * s, stroke)
        canvas.drawRoundRect(rLeg, 18f * s, 18f * s, p)
        canvas.drawRoundRect(rLeg, 18f * s, 18f * s, stroke)

        // Towering armored torso with shading gradient
        val torsoGrad = LinearGradient(
            -55f * s, -170f * s, 55f * s, -50f * s,
            shadeColor(bodyCol, 1.25f),
            shadeColor(bodyCol, 0.62f),
            Shader.TileMode.CLAMP
        )
        p.shader = torsoGrad
        val torso = Path().apply {
            moveTo(-48f * s, -56f * s)
            quadTo(-58f * s, -126f * s, -30f * s, -182f * s)
            quadTo(12f * s, -196f * s, 44f * s, -152f * s)
            quadTo(62f * s, -104f * s, 42f * s, -54f * s)
            close()
        }
        canvas.drawPath(torso, p)
        p.shader = null
        canvas.drawPath(torso, stroke)

        // Segmented chest armor plates + energy seams
        p.color = bellyCol
        for (i in 0..3) {
            val py = (-142f + i * 21f) * s
            val pw = (28f + i * 3f) * s
            canvas.drawRoundRect(RectF(-pw * 0.25f, py, pw * 0.95f, py + 15f * s), 6f * s, 6f * s, p)
        }
        if (expression == "angry" || expression == "excited" || action == "angry") {
            val veinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = energyCol
                strokeWidth = 3.2f * s
                style = Paint.Style.STROKE
                alpha = (180 + sin(t * 9f) * 65f).toInt().coerceIn(110, 255)
            }
            canvas.drawLine(14f * s, -148f * s, 28f * s, -96f * s, veinPaint)
            canvas.drawLine(4f * s, -126f * s, 24f * s, -110f * s, veinPaint)
        }

        // Reaching muscular fore-arm / claw
        val armLift = when (action) {
            "angry", "point", "react" -> -34f + sin(t * 6f) * 10f
            "jump" -> -55f
            else -> sin(t * 2.3f) * 6f
        }
        canvas.save()
        canvas.translate(30f * s, -138f * s)
        canvas.rotate(armLift)
        p.color = shadeColor(bodyCol, 0.92f)
        canvas.drawRoundRect(RectF(-8f * s, -10f * s, 44f * s, 14f * s), 10f * s, 10f * s, p)
        canvas.drawRoundRect(RectF(-8f * s, -10f * s, 44f * s, 14f * s), 10f * s, 10f * s, stroke)
        // Claws
        p.color = Color.parseColor("#E5E7EB")
        for (ci in -1..1) {
            val cy = ci * 8f * s
            canvas.drawLine(42f * s, cy, 56f * s, cy + 4f * s, Paint(stroke).apply { color = Color.parseColor("#E5E7EB"); strokeWidth = 3.2f * s })
        }
        canvas.restore()

        // Armored head with sweeping horns & roaring jaw
        val headX = 16f * s
        val headY = -194f * s
        val roar = if (isSpeaking) {
            if (mouthOpenness >= 0f) mouthOpenness.coerceIn(0.15f, 1f) else (0.45f + 0.45f * abs(sin(t * 10f)))
        } else if (expression == "angry") 0.65f else 0.08f

        // Twin curved sky-guardian horns
        val hornPath = Path().apply {
            moveTo(headX - 18f * s, headY - 12f * s)
            quadTo(headX - 42f * s, headY - 46f * s, headX - 24f * s, headY - 58f * s)
            quadTo(headX - 18f * s, headY - 36f * s, headX - 6f * s, headY - 18f * s)
            close()
        }
        p.color = Color.parseColor("#D1D5DB")
        canvas.drawPath(hornPath, p)
        canvas.drawPath(hornPath, stroke)

        val headShape = Path().apply {
            moveTo(headX - 28f * s, headY + 12f * s)
            quadTo(headX - 24f * s, headY - 26f * s, headX + 16f * s, headY - 22f * s)
            lineTo(headX + 44f * s, headY - 6f * s)
            lineTo(headX + 36f * s, headY + 6f * s)
            lineTo(headX + 8f * s, headY + 12f * s)
            close()
        }
        p.color = shadeColor(bodyCol, 1.08f)
        canvas.drawPath(headShape, p)
        canvas.drawPath(headShape, stroke)

        // Hinged lower jaw for expressive roaring / speech sync
        val jawDrop = roar * 16f * s
        p.color = Color.parseColor("#7F1D1D")
        canvas.drawArc(
            RectF(headX + 6f * s, headY + 2f * s, headX + 38f * s, headY + 8f * s + jawDrop),
            0f, 180f, true, p
        )
        p.color = shadeColor(bodyCol, 0.85f)
        canvas.drawRoundRect(
            RectF(headX + 2f * s, headY + 6f * s + jawDrop * 0.7f, headX + 38f * s, headY + 16f * s + jawDrop * 0.7f),
            6f * s, 6f * s, p
        )

        // Glowing slit eye
        p.color = energyCol
        canvas.drawOval(RectF(headX + 6f * s, headY - 12f * s, headX + 22f * s, headY - 4f * s), p)
        p.color = Color.WHITE
        canvas.drawCircle(headX + 15f * s, headY - 8f * s, 2.2f * s, p)

        canvas.restore()
    }

    private fun drawArmoredRobot(
        canvas: Canvas,
        ch: CharacterProfile,
        cx: Float,
        footY: Float,
        baseScale: Float,
        action: String,
        expression: String,
        facing: Float,
        isSpeaking: Boolean,
        t: Float
    ) {
        val s = baseScale
        val armor = parseHex(ch.shirtColorHex, Color.parseColor("#3B82F6"))
        val trim = parseHex(ch.pantsColorHex, Color.parseColor("#1E293B"))
        val coreGlow = when (expression) {
            "angry" -> Color.parseColor("#FF5252")
            "happy", "excited" -> Color.parseColor("#00E676")
            else -> Color.parseColor("#00E5FF")
        }
        val bobY = when (action) {
            "jump" -> -abs(sin(t * 6.5f)) * 34f * s
            "run" -> -abs(sin(t * 9f)) * 12f * s
            else -> sin(t * 2.6f) * 3.5f * s
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#0F172A")
            strokeWidth = 2.6f * s.coerceAtLeast(0.75f)
        }

        canvas.save()
        canvas.translate(cx, footY + bobY)
        // Shadow
        p.color = Color.argb(72, 0, 0, 0)
        canvas.drawOval(RectF(-38f * s, -6f * s, 38f * s, 9f * s), p)
        canvas.scale(facing, 1f)

        // Subtle thruster glow when airborne
        if (action == "jump" || action == "run") {
            val thruster = RadialGradient(0f, 0f, 26f * s, coreGlow, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            p.shader = thruster
            canvas.drawCircle(-12f * s, 2f * s, 22f * s, p)
            canvas.drawCircle(12f * s, 2f * s, 22f * s, p)
            p.shader = null
        }

        // Hydraulic legs
        val legSwing = if (action == "walk" || action == "run") sin(t * 7f) * 10f * s else 0f
        p.color = trim
        canvas.drawRoundRect(RectF(-22f * s + legSwing * 0.5f, -58f * s, -4f * s + legSwing * 0.5f, -4f * s), 6f * s, 6f * s, p)
        canvas.drawRoundRect(RectF(4f * s - legSwing * 0.5f, -58f * s, 22f * s - legSwing * 0.5f, -4f * s), 6f * s, 6f * s, p)
        p.color = armor
        canvas.drawRoundRect(RectF(-24f * s + legSwing * 0.5f, -24f * s, -2f * s + legSwing * 0.5f, -4f * s), 5f * s, 5f * s, p)
        canvas.drawRoundRect(RectF(2f * s - legSwing * 0.5f, -24f * s, 24f * s - legSwing * 0.5f, -4f * s), 5f * s, 5f * s, p)

        // Segmented chest armor + glowing octagonal reactor core
        val torsoGrad = LinearGradient(-32f * s, -120f * s, 32f * s, -54f * s, shadeColor(armor, 1.28f), shadeColor(armor, 0.72f), Shader.TileMode.CLAMP)
        p.shader = torsoGrad
        val chest = Path().apply {
            moveTo(-28f * s, -114f * s)
            lineTo(28f * s, -114f * s)
            lineTo(22f * s, -56f * s)
            lineTo(-22f * s, -56f * s)
            close()
        }
        canvas.drawPath(chest, p)
        p.shader = null
        canvas.drawPath(chest, stroke)

        // Shoulder pauldrons
        p.color = shadeColor(armor, 1.1f)
        canvas.drawRoundRect(RectF(-40f * s, -118f * s, -22f * s, -94f * s), 8f * s, 8f * s, p)
        canvas.drawRoundRect(RectF(22f * s, -118f * s, 40f * s, -94f * s), 8f * s, 8f * s, p)
        canvas.drawRoundRect(RectF(-40f * s, -118f * s, -22f * s, -94f * s), 8f * s, 8f * s, stroke)
        canvas.drawRoundRect(RectF(22f * s, -118f * s, 40f * s, -94f * s), 8f * s, 8f * s, stroke)

        // Mechanical arms
        val armAngle = when (action) {
            "point", "react" -> -78f
            "wave" -> -115f + sin(t * 9f) * 20f
            else -> if (isSpeaking) -22f + sin(t * 6f) * 8f else 4f
        }
        canvas.save()
        canvas.translate(-32f * s, -104f * s)
        canvas.rotate(10f)
        p.color = trim
        canvas.drawRoundRect(RectF(-7f * s, 0f, 7f * s, 40f * s), 5f * s, 5f * s, p)
        canvas.restore()

        canvas.save()
        canvas.translate(32f * s, -104f * s)
        canvas.rotate(armAngle)
        p.color = trim
        canvas.drawRoundRect(RectF(-7f * s, 0f, 7f * s, 42f * s), 5f * s, 5f * s, p)
        p.color = coreGlow
        canvas.drawCircle(0f, 42f * s, 6f * s, p)
        canvas.restore()

        // Core energy ring (pulses during speech)
        val coreR = (9f + (if (isSpeaking) abs(sin(t * 14f)) * 3.5f else sin(t * 3f) * 1.2f)) * s
        val coreBg = RadialGradient(0f, -88f * s, coreR * 2.2f, coreGlow, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        p.shader = coreBg
        canvas.drawCircle(0f, -88f * s, coreR * 2.2f, p)
        p.shader = null
        p.color = Color.WHITE
        canvas.drawCircle(0f, -88f * s, coreR * 0.65f, p)

        // Sleek rectangular helmet + glowing visor strip
        p.color = shadeColor(armor, 1.18f)
        canvas.drawRoundRect(RectF(-20f * s, -152f * s, 20f * s, -118f * s), 10f * s, 10f * s, p)
        canvas.drawRoundRect(RectF(-20f * s, -152f * s, 20f * s, -118f * s), 10f * s, 10f * s, stroke)
        // Antenna
        canvas.drawLine(14f * s, -152f * s, 18f * s, -170f * s, stroke)
        p.color = coreGlow
        canvas.drawCircle(18f * s, -170f * s, 3.8f * s, p)
        // Visor bar
        p.color = Color.parseColor("#0B1120")
        canvas.drawRoundRect(RectF(-14f * s, -142f * s, 14f * s, -130f * s), 4f * s, 4f * s, p)
        p.color = coreGlow
        val visorPulse = if (isSpeaking) (150 + abs(sin(t * 16f)) * 105f).toInt() else 235
        p.alpha = visorPulse
        canvas.drawRoundRect(RectF(-11f * s, -139f * s, 11f * s, -133f * s), 3f * s, 3f * s, p)
        p.alpha = 255

        canvas.restore()
    }

    private fun drawSkyHumanoidHero(
        canvas: Canvas,
        ch: CharacterProfile,
        cx: Float,
        footY: Float,
        baseScale: Float,
        action: String,
        expression: String,
        facing: Float,
        isSpeaking: Boolean,
        t: Float
    ) {
        val s = baseScale * 1.05f
        val suit = parseHex(ch.shirtColorHex, Color.parseColor("#CBD5E1"))
        val accent = parseHex(ch.pantsColorHex, Color.parseColor("#1D4ED8"))
        val visorGlow = when (expression) {
            "angry" -> Color.parseColor("#FDE047")
            "scared" -> Color.parseColor("#7DD3FC")
            else -> Color.parseColor("#FEF08A")
        }
        val hover = if (action in setOf("jump", "action", "point", "react")) -26f * s + sin(t * 3.5f) * 8f * s else sin(t * 2.2f) * 4f * s
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.argb(200, 15, 23, 42)
            strokeWidth = 2.0f * s.coerceAtLeast(0.75f)
        }

        canvas.save()
        canvas.translate(cx, footY + hover)

        // Heroic back-rim halo glow
        val aura = RadialGradient(
            0f, -110f * s, 96f * s,
            intArrayOf(Color.argb(95, 224, 242, 254), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        p.shader = aura
        canvas.drawCircle(0f, -110f * s, 96f * s, p)
        p.shader = null

        canvas.scale(facing, 1f)

        // Metallic sleek legs
        val legGrad = LinearGradient(-18f * s, -64f * s, 18f * s, 0f, shadeColor(suit, 1.15f), shadeColor(suit, 0.58f), Shader.TileMode.CLAMP)
        p.shader = legGrad
        canvas.drawRoundRect(RectF(-19f * s, -62f * s, -3f * s, -4f * s), 8f * s, 8f * s, p)
        canvas.drawRoundRect(RectF(3f * s, -62f * s, 19f * s, -4f * s), 8f * s, 8f * s, p)
        p.shader = null
        canvas.drawRoundRect(RectF(-19f * s, -62f * s, -3f * s, -4f * s), 8f * s, 8f * s, stroke)
        canvas.drawRoundRect(RectF(3f * s, -62f * s, 19f * s, -4f * s), 8f * s, 8f * s, stroke)

        // Tapered heroic torso + original cobalt chevron accent (NOT copying any franchise crest)
        val bodyGrad = LinearGradient(-28f * s, -124f * s, 28f * s, -54f * s, Color.WHITE, shadeColor(suit, 0.62f), Shader.TileMode.CLAMP)
        p.shader = bodyGrad
        val torso = Path().apply {
            moveTo(-29f * s, -120f * s)
            lineTo(29f * s, -120f * s)
            lineTo(17f * s, -58f * s)
            lineTo(-17f * s, -58f * s)
            close()
        }
        canvas.drawPath(torso, p)
        p.shader = null
        canvas.drawPath(torso, stroke)

        // Original cobalt chest diamond accent + cyan core
        p.color = accent
        val crest = Path().apply {
            moveTo(0f, -114f * s)
            lineTo(16f * s, -98f * s)
            lineTo(0f * s, -78f * s)
            lineTo(-16f * s, -98f * s)
            close()
        }
        canvas.drawPath(crest, p)
        p.color = Color.parseColor("#38BDF8")
        canvas.drawCircle(0f, -97f * s, (5.5f + (if (isSpeaking) abs(sin(t * 12f)) * 2f else 0f)) * s, p)

        // Dynamic arms
        val armAngle = when (action) {
            "point" -> -86f
            "react", "angry" -> -58f
            "wave" -> -112f + sin(t * 8f) * 16f
            else -> if (isSpeaking) -20f + sin(t * 6f) * 10f else 10f
        }
        canvas.save()
        canvas.translate(-27f * s, -112f * s)
        canvas.rotate(14f)
        p.color = shadeColor(suit, 0.85f)
        canvas.drawRoundRect(RectF(-6f * s, 0f, 6f * s, 42f * s), 6f * s, 6f * s, p)
        canvas.restore()

        canvas.save()
        canvas.translate(27f * s, -112f * s)
        canvas.rotate(armAngle)
        p.color = shadeColor(suit, 0.96f)
        canvas.drawRoundRect(RectF(-6f * s, 0f, 6f * s, 44f * s), 6f * s, 6f * s, p)
        canvas.restore()

        // Sleek sculpted metallic helm + twin diagonal fin crest (original silhouette)
        val helmGrad = LinearGradient(-16f * s, -162f * s, 18f * s, -124f * s, Color.WHITE, shadeColor(suit, 0.56f), Shader.TileMode.CLAMP)
        p.shader = helmGrad
        canvas.drawOval(RectF(-17f * s, -160f * s, 17f * s, -122f * s), p)
        p.shader = null
        canvas.drawOval(RectF(-17f * s, -160f * s, 17f * s, -122f * s), stroke)
        // Original swept wing-fin crest
        p.color = accent
        val wingFin = Path().apply {
            moveTo(-4f * s, -156f * s)
            lineTo(-22f * s, -174f * s)
            lineTo(4f * s, -162f * s)
            close()
        }
        canvas.drawPath(wingFin, p)
        // Luminous eyes
        p.color = visorGlow
        canvas.drawOval(RectF(-11f * s, -146f * s, -2f * s, -138f * s), p)
        canvas.drawOval(RectF(2f * s, -146f * s, 11f * s, -138f * s), p)

        canvas.restore()
    }

    /**
     * Layered cinematic atmospheric VFX pass (screen/world-space over characters).
     */
    fun drawCinematicVfxOverlay(
        canvas: Canvas,
        w: Float,
        h: Float,
        props: List<String>,
        t: Float
    ) {
        val activeVfx = props.filter { it in vfxPropIds }
        if (activeVfx.isEmpty()) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val unit = min(w, h)

        if ("smoke_plume" in activeVfx) {
            for (i in 0..11) {
                val drift = ((t * (16f + (i % 3) * 10f) + i * 119f) % (w + 260f)) - 130f
                val baseY = h * (0.64f + (i % 4) * 0.055f)
                val r = unit * (0.11f + (i % 3) * 0.045f)
                val grad = RadialGradient(
                    drift, baseY, r,
                    intArrayOf(
                        Color.argb(92, 206, 212, 222),
                        Color.argb(46, 138, 146, 160),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
                p.shader = grad
                canvas.drawCircle(drift, baseY, r, p)
            }
            p.shader = null
        }

        if ("portal_vortex" in activeVfx) {
            val vx = w * 0.50f
            val vy = h * 0.24f
            val maxR = unit * 0.30f
            val vortexGrad = RadialGradient(
                vx, vy, maxR,
                intArrayOf(
                    Color.argb(230, 22, 10, 48),
                    Color.argb(180, 99, 102, 241),
                    Color.argb(90, 56, 189, 248),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.0f, 0.32f, 0.68f, 1.0f),
                Shader.TileMode.CLAMP
            )
            p.shader = vortexGrad
            canvas.drawCircle(vx, vy, maxR, p)
            p.shader = null

            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
            }
            for (r in 0..4) {
                val rad = maxR * (0.28f + r * 0.14f)
                val startDeg = (t * (95f - r * 14f) + r * 68f) % 360f
                ringPaint.color = if (r % 2 == 0) Color.argb(210, 125, 211, 252) else Color.argb(175, 192, 132, 252)
                ringPaint.strokeWidth = max(2.5f, 5.5f - r * 0.7f)
                canvas.drawArc(RectF(vx - rad, vy - rad * 0.58f, vx + rad, vy + rad * 0.58f), startDeg, 195f, false, ringPaint)
            }
        }

        if ("red_eruption" in activeVfx) {
            // Crimson ambient bounce light + soft feathered core + organic skyward energy plume (no hard bottom cut!)
            canvas.drawColor(Color.argb((24 + abs(sin(t * 6f)) * 20f).toInt(), 220, 38, 38))
            val ex = w * 0.30f
            val baseY = h * 0.66f
            val colW = w * (0.10f + 0.025f * sin(t * 10f))
            // Soft outer skyward feathered glow
            val outerGrad = RadialGradient(
                ex, baseY - h * 0.14f, max(w * 0.28f, h * 0.58f),
                intArrayOf(
                    Color.argb(135, 239, 68, 68),
                    Color.argb(58, 185, 28, 28),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            p.shader = outerGrad
            canvas.drawCircle(ex, baseY - h * 0.14f, max(w * 0.28f, h * 0.58f), p)
            p.shader = null

            // Inner vertical flame/energy core fading cleanly at BOTH bottom and top
            val beamGrad = LinearGradient(
                ex, baseY + h * 0.08f, ex, h * 0.04f,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.argb(195, 255, 218, 148),
                    Color.argb(185, 239, 68, 68),
                    Color.argb(85, 185, 28, 28),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.18f, 0.44f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
            p.shader = beamGrad
            val cone = Path().apply {
                moveTo(ex - colW * 0.65f, baseY + h * 0.08f)
                quadTo(ex - colW * 0.90f, h * 0.36f, ex - colW * 1.45f, h * 0.04f)
                lineTo(ex + colW * 1.45f, h * 0.04f)
                quadTo(ex + colW * 0.90f, h * 0.36f, ex + colW * 0.65f, baseY + h * 0.08f)
                close()
            }
            canvas.drawPath(cone, p)
            p.shader = null

            // Glowing soft eruption base pulse
            val corePulse = 0.88f + 0.14f * sin(t * 9f)
            val baseGlow = RadialGradient(
                ex, baseY, colW * 1.6f * corePulse,
                intArrayOf(Color.argb(165, 255, 236, 179), Color.argb(80, 239, 68, 68), Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            p.shader = baseGlow
            canvas.drawCircle(ex, baseY, colW * 1.6f * corePulse, p)
            p.shader = null

            // Rising embers
            p.color = Color.parseColor("#FCA5A5")
            for (i in 0..20) {
                val emCycle = ((t * 1.5f + i * 0.19f) % 1f)
                val emX = ex + sin(t * 5f + i * 2.1f) * colW * (0.65f + emCycle * 0.95f)
                val emY = baseY - emCycle * h * 0.62f
                p.alpha = ((1f - emCycle) * 235f).toInt().coerceIn(0, 255)
                canvas.drawCircle(emX, emY, max(2f, (1f - emCycle) * 5.2f), p)
            }
            p.alpha = 255
        }

        if ("lightning" in activeVfx) {
            val flash = if (((t * 1.4f) % 1f) < 0.22f) 1f else 0.35f
            canvas.drawColor(Color.argb((38 * flash).toInt(), 224, 242, 254))
            val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((240 * flash).toInt(), 224, 242, 254)
                style = Paint.Style.STROKE
                strokeWidth = 5f
                strokeCap = Paint.Cap.ROUND
            }
            val startX = w * 0.64f + sin(t * 3f) * 18f
            val bolt = Path().apply {
                moveTo(startX, 0f)
                lineTo(startX - 24f, h * 0.16f)
                lineTo(startX + 16f, h * 0.28f)
                lineTo(startX - 28f, h * 0.44f)
                lineTo(startX + 12f, h * 0.60f)
            }
            canvas.drawPath(bolt, boltPaint)
            boltPaint.strokeWidth = 11f
            boltPaint.color = Color.argb((95 * flash).toInt(), 56, 189, 248)
            canvas.drawPath(bolt, boltPaint)
        }

        if ("energy_beam" in activeVfx) {
            val y = h * 0.46f
            val x1 = w * 0.26f
            val x2 = w * 0.78f
            val pulse = 0.85f + 0.22f * sin(t * 18f)
            // Outer glow
            p.color = Color.argb(120, 56, 189, 248)
            canvas.drawRoundRect(RectF(x1, y - 22f * pulse, x2, y + 22f * pulse), 22f, 22f, p)
            // Mid cyan core
            p.color = Color.argb(215, 125, 211, 252)
            canvas.drawRoundRect(RectF(x1, y - 11f * pulse, x2, y + 11f * pulse), 12f, 12f, p)
            // White hot core
            p.color = Color.WHITE
            canvas.drawRoundRect(RectF(x1, y - 5f * pulse, x2, y + 5f * pulse), 6f, 6f, p)
            // Impact flare
            val flare = RadialGradient(x2, y, unit * 0.16f * pulse, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            p.shader = flare
            canvas.drawCircle(x2, y, unit * 0.16f * pulse, p)
            p.shader = null
        }

        if ("energy_shield" in activeVfx) {
            val sx = w * 0.56f
            val sy = h * 0.48f
            val hexR = unit * 0.17f
            val shieldGlow = RadialGradient(
                sx, sy, hexR * 1.45f,
                intArrayOf(Color.argb(95, 56, 189, 248), Color.argb(38, 14, 165, 233), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            p.shader = shieldGlow
            canvas.drawCircle(sx, sy, hexR * 1.45f, p)
            p.shader = null

            val hexStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3.2f
                color = Color.argb((180 + sin(t * 7f) * 60f).toInt().coerceIn(110, 255), 125, 211, 252)
            }
            val outerHex = buildHexPath(sx, sy, hexR)
            val fillHex = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(56, 56, 189, 248)
                style = Paint.Style.FILL
            }
            canvas.drawPath(outerHex, fillHex)
            canvas.drawPath(outerHex, hexStroke)
            canvas.drawPath(buildHexPath(sx, sy, hexR * 0.62f), hexStroke)
            // Sub-hex honeycomb lattice
            for (k in 0 until 6) {
                val a = k * PI / 3.0
                val cx = sx + (cos(a) * hexR * 0.44f).toFloat()
                val cy = sy + (sin(a) * hexR * 0.44f).toFloat()
                canvas.drawPath(buildHexPath(cx, cy, hexR * 0.24f), Paint(hexStroke).apply { strokeWidth = 1.6f; alpha = 150 })
            }
        }

        if ("shockwave" in activeVfx) {
            val sx = w * 0.50f
            val sy = h * 0.52f
            val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
            }
            for (i in 0..2) {
                val cyc = (t * 0.9f + i * 0.33f) % 1f
                val rad = unit * (0.10f + cyc * 0.56f)
                val alpha = ((1f - cyc) * 205f).toInt().coerceIn(0, 255)
                wavePaint.color = Color.argb(alpha, 240, 249, 255)
                wavePaint.strokeWidth = max(2f, (1f - cyc) * 10f)
                canvas.drawCircle(sx, sy, rad, wavePaint)
            }
            // Ground debris flecks expanding outward
            p.color = Color.argb(190, 51, 65, 85)
            for (d in 0..10) {
                val cyc = (t * 1.1f + d * 0.17f) % 1f
                val ang = (d * 33f) * PI / 180.0
                val dx = sx + (cos(ang) * unit * cyc * 0.48f).toFloat()
                val dy = sy + (sin(ang) * unit * cyc * 0.32f).toFloat()
                canvas.drawRect(dx - 3f, dy - 3f, dx + 3f, dy + 3f, p)
            }
        }
    }

    private fun buildHexPath(cx: Float, cy: Float, r: Float): Path {
        val path = Path()
        for (i in 0..5) {
            val angle = (i * 60.0 - 30.0) * PI / 180.0
            val px = cx + (cos(angle) * r).toFloat()
            val py = cy + (sin(angle) * r).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        return path
    }

    /**
     * Subtle widescreen letterbox + framing polish for cinematic formats in 16:9.
     */
    fun drawCinematicLetterbox(canvas: Canvas, w: Float, h: Float, productionFormat: String, aspectRatio: String) {
        if (aspectRatio != "16:9" || productionFormat !in widescreenFormats) return
        val barH = h * 0.052f
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(238, 6, 8, 14) }
        canvas.drawRect(0f, 0f, w, barH, barPaint)
        canvas.drawRect(0f, h - barH, w, h, barPaint)
    }
}
