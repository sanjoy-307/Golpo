package com.example.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.CharacterProfile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Genuine perspective-projected 3D Scene Renderer for Golpokar's "3d" visual style.
 *
 * Uses real 3D world coordinates (Vec3), camera frustum projection (yaw, pitch, dolly, orbit,
 * tracking, establishing, close-up), Lambertian directional shading + specular rim highlights,
 * painter's Z-depth sorting, cast ground shadows, atmospheric distance fog, 3D extruded
 * architecture/trees/props, and 3D articulated characters with synchronized lip-sync and emotions.
 *
 * Runs identically in Live Preview, Thumbnail Export, and MediaCodec H.264/AAC MP4 Export.
 */
object Scene3DRenderer {

    private data class Vec3(val x: Float, val y: Float, val z: Float) {
        operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
        operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
        operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
        fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
        fun normalized(): Vec3 {
            val len = sqrt(x * x + y * y + z * z)
            return if (len > 1e-5f) Vec3(x / len, y / len, z / len) else Vec3(0f, 1f, 0f)
        }
    }

    private data class Projected(val x: Float, val y: Float, val scale: Float, val depth: Float)

    private class Camera3D(
        private val width: Float,
        private val height: Float,
        val pos: Vec3,
        val yawRad: Float,
        val pitchRad: Float,
        val focal: Float
    ) {
        private val cosY = cos(-yawRad)
        private val sinY = sin(-yawRad)
        private val cosP = cos(-pitchRad)
        private val sinP = sin(-pitchRad)

        fun project(p: Vec3): Projected? {
            val dx = p.x - pos.x
            val dy = p.y - pos.y
            val dz = p.z - pos.z
            // Rotate around Y axis (yaw)
            val rx = dx * cosY - dz * sinY
            val rz1 = dx * sinY + dz * cosY
            // Rotate around X axis (pitch)
            val ry = dy * cosP - rz1 * sinP
            val rz = dy * sinP + rz1 * cosP
            if (rz <= 0.15f) return null
            val scale = focal / rz
            return Projected(
                x = width * 0.5f + rx * scale,
                y = height * 0.5f - ry * scale,
                scale = scale,
                depth = rz
            )
        }
    }

    private class Drawable3D(val depth: Float, val draw: (Canvas) -> Unit)

    private fun clampChannel(v: Float): Int = v.toInt().coerceIn(0, 255)

    private fun shadeColor(baseColor: Int, lightFactor: Float, rimBoost: Float = 0f, fogColor: Int = Color.BLACK, fogAmount: Float = 0f): Int {
        val f = lightFactor.coerceIn(0.28f, 1.35f)
        val r0 = Color.red(baseColor) * f + rimBoost * 255f
        val g0 = Color.green(baseColor) * f + rimBoost * 240f
        val b0 = Color.blue(baseColor) * f + rimBoost * 215f
        val fa = fogAmount.coerceIn(0f, 0.72f)
        val r = r0 * (1f - fa) + Color.red(fogColor) * fa
        val g = g0 * (1f - fa) + Color.green(fogColor) * fa
        val b = b0 * (1f - fa) + Color.blue(fogColor) * fa
        return Color.argb(Color.alpha(baseColor), clampChannel(r), clampChannel(g), clampChannel(b))
    }

    private fun parseColorSafe(hex: String?, fallback: Int): Int {
        if (hex.isNullOrBlank()) return fallback
        return try {
            Color.parseColor(hex.trim())
        } catch (_: Exception) {
            fallback
        }
    }

    fun render3DFrame(
        canvas: Canvas,
        width: Int,
        height: Int,
        project: CartoonProject,
        scene: CartoonScene,
        localTimeSec: Float,
        sceneDurationSec: Float,
        activeSpeakerId: String?,
        activeDialogueText: String?,
        activeDialogueEmotion: String?,
        mouthOpenness: Float
    ) {
        if (width <= 0 || height <= 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val dur = sceneDurationSec.coerceAtLeast(0.5f)
        val progress = (localTimeSec / dur).coerceIn(0f, 1f)
        val isIndoor = AdvancedStoryRenderer.isIndoorWorld(scene.locationId)
        val isNight = scene.moodId == "night" || scene.lighting == "night_glow"
        val isRain = scene.moodId == "rain"
        val isFog = scene.moodId == "fog"
        val isEvening = scene.moodId == "evening" || scene.lighting == "golden"

        // Directional light vector for Lambertian 3D shading
        val lightDir = when {
            isNight -> Vec3(-0.35f, 0.78f, -0.5f).normalized()
            isEvening -> Vec3(0.72f, 0.38f, -0.58f).normalized()
            scene.lighting == "dramatic" -> Vec3(-0.82f, 0.45f, -0.35f).normalized()
            else -> Vec3(0.52f, 0.74f, -0.42f).normalized()
        }

        val fogColor = when {
            isNight -> Color.rgb(18, 26, 52)
            isRain -> Color.rgb(92, 108, 128)
            isFog -> Color.rgb(186, 198, 208)
            isEvening -> Color.rgb(218, 150, 108)
            isIndoor -> Color.rgb(52, 46, 42)
            else -> Color.rgb(168, 212, 240)
        }

        // Camera 3D rig driven by actual scene cameraAngle & cameraMovement
        val focal = min(w, h) * 0.92f
        val baseDist = when (scene.cameraAngle) {
            "extreme_closeup" -> 2.9f
            "closeup" -> 3.9f
            "medium" -> 5.6f
            "establishing", "wide" -> 8.6f
            "top" -> 7.6f
            else -> 6.6f
        }
        val camYaw = when (scene.cameraMovement) {
            "orbit" -> (progress - 0.5f) * 0.65f
            "pan_left" -> 0.22f - progress * 0.44f
            "pan_right" -> -0.22f + progress * 0.44f
            "tracking", "follow" -> sin(localTimeSec * 0.8f) * 0.14f
            else -> when (scene.cameraAngle) {
                "side", "side_track" -> 0.38f
                "rear_track" -> -0.28f
                else -> sin(localTimeSec * 0.35f) * 0.04f
            }
        }
        val camDist = when (scene.cameraMovement) {
            "zoom_in", "dolly_in" -> baseDist - progress * 1.4f
            "zoom_out", "dolly_out" -> baseDist + progress * 1.4f
            else -> baseDist
        }.coerceIn(2.6f, 11.5f)
        val camY = when {
            scene.cameraAngle == "top" -> 3.8f
            scene.cameraAngle == "closeup" || scene.cameraAngle == "extreme_closeup" -> 1.65f
            scene.cameraMovement == "tilt_up" -> 1.0f + progress * 1.2f
            scene.cameraMovement == "tilt_down" -> 2.4f - progress * 1.1f
            else -> 1.85f
        }
        val camPitch = when {
            scene.cameraAngle == "top" -> -0.45f
            scene.cameraAngle == "closeup" || scene.cameraAngle == "extreme_closeup" -> -0.05f
            else -> -0.14f
        }
        val cam = Camera3D(
            width = w,
            height = h,
            pos = Vec3(sin(camYaw) * camDist * 0.32f, camY, -camDist),
            yawRad = -camYaw * 0.55f,
            pitchRad = camPitch,
            focal = focal
        )

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // 1. Sky dome / Room enclosure
        if (isIndoor) {
            drawIndoorRoom3D(canvas, w, h, cam, scene.locationId, isNight, fogColor, paint)
        } else {
            drawSkyDome3D(canvas, w, h, scene.locationId, scene.moodId, scene.lighting, localTimeSec, paint)
            drawGroundPlane3D(canvas, w, h, cam, scene.locationId, isNight, isEvening, isRain, fogColor, localTimeSec, paint)
        }

        // 2. Collect all 3D world drawables (mountains, buildings, trees, props, characters) for painter Z-sorting
        val drawables = mutableListOf<Drawable3D>()

        if (!isIndoor) {
            populateOutdoorWorld3D(drawables, cam, scene.locationId, lightDir, fogColor, isNight, isEvening, isRain, localTimeSec, paint)
        }

        // Props in 3D space
        val propsNonCake = scene.props.filter { it != "cake" }
        propsNonCake.forEachIndexed { idx, propId ->
            val px = -2.8f + (idx % 4) * 1.9f
            val pz = 1.6f + (idx / 4) * 1.4f
            addProp3D(drawables, cam, propId, Vec3(px, 0f, pz), lightDir, fogColor, isNight, localTimeSec, paint)
        }

        // Articulated 3D characters
        val charMap = project.characters.associateBy { it.id }
        val castList = scene.castIds.mapNotNull { charMap[it] }.ifEmpty { project.characters.take(2) }
        val speakerWorldX = castList.firstOrNull { it.id == activeSpeakerId }?.let { c ->
            val idx = castList.indexOf(c)
            val sX = scene.charStartX[c.id] ?: ((idx + 1f) / (castList.size + 1f))
            val eX = scene.charEndX[c.id] ?: sX
            ((sX + (eX - sX) * progress) - 0.5f) * 5.2f
        }

        castList.forEachIndexed { idx, ch ->
            val defaultX = (idx + 1f) / (castList.size + 1f)
            val startX = scene.charStartX[ch.id] ?: defaultX
            val endX = scene.charEndX[ch.id] ?: startX
            val worldX = ((startX + (endX - startX) * progress) - 0.5f) * 5.2f
            val depthFrac = scene.charDepthY[ch.id] ?: (0.45f + idx * 0.08f)
            val worldZ = -0.3f + (depthFrac - 0.45f) * 3.8f
            val action = scene.charPoses[ch.id] ?: if (ch.id == activeSpeakerId) scene.primaryAction else "stand"
            val isSpeaking = ch.id == activeSpeakerId && !activeDialogueText.isNullOrBlank()
            val expression = when {
                isSpeaking && !activeDialogueEmotion.isNullOrBlank() -> activeDialogueEmotion
                action in setOf("smile", "laugh", "dance") -> "happy"
                action == "cry" -> "sad"
                action == "angry" -> "angry"
                action == "surprise" -> "surprise"
                else -> "neutral"
            }
            val gazeX = if (!isSpeaking && speakerWorldX != null) {
                (speakerWorldX - worldX).coerceIn(-1f, 1f)
            } else 0f

            val basePos = Vec3(worldX, 0f, worldZ)
            val proj = cam.project(basePos)
            if (proj != null) {
                drawables += Drawable3D(proj.depth) { c ->
                    drawCharacter3D(
                        canvas = c,
                        cam = cam,
                        character = ch,
                        worldPos = basePos,
                        action = action,
                        expression = expression,
                        isSpeaking = isSpeaking,
                        mouthOpen = if (isSpeaking) mouthOpenness else 0f,
                        gazeX = gazeX,
                        t = localTimeSec,
                        lightDir = lightDir,
                        fogColor = fogColor,
                        paint = paint
                    )
                }
            }
        }

        // Foreground 3D celebration cake on table
        if (scene.props.contains("cake")) {
            val cakePos = Vec3(0f, 0f, -1.1f)
            addProp3D(drawables, cam, "cake", cakePos, lightDir, fogColor, isNight, localTimeSec, paint)
        }

        // Sort far-to-near and render every 3D element
        drawables.sortByDescending { it.depth }
        drawables.forEach { it.draw(canvas) }

        // 3D Atmosphere & Weather
        if (!isIndoor && isRain) {
            drawRain3D(canvas, w, h, localTimeSec, paint)
        }
        if (!isIndoor && isFog) {
            paint.shader = LinearGradient(
                0f, h * 0.28f, 0f, h * 0.92f,
                Color.argb(110, 210, 222, 232),
                Color.argb(55, 185, 200, 215),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.shader = null
        }

        // Subtle volumetric rim-light vignette for unmistakable cinematic 3D finish
        paint.shader = RadialGradient(
            w * 0.5f, h * 0.42f, max(w, h) * 0.72f,
            intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(if (isNight) 115 else 52, 10, 14, 28)),
            floatArrayOf(0.55f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // Subtle "3D" engine indicator badge in top-right (non-intrusive studio tag)
        drawEngineBadge(canvas, w, paint)
    }

    private fun drawEngineBadge(canvas: Canvas, w: Float, paint: Paint) {
        val bx = w - 62f
        val by = 14f
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(135, 18, 28, 48)
        canvas.drawRoundRect(RectF(bx, by, bx + 48f, by + 22f), 10f, 10f, paint)
        paint.color = Color.rgb(114, 245, 232)
        paint.textSize = 11.5f
        paint.isFakeBoldText = true
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("3D", bx + 24f, by + 15.5f, paint)
        paint.textAlign = Paint.Align.LEFT
        paint.isFakeBoldText = false
    }

    private fun drawSkyDome3D(
        canvas: Canvas,
        w: Float,
        h: Float,
        locationId: String,
        moodId: String,
        lighting: String,
        t: Float,
        paint: Paint
    ) {
        val isNight = moodId == "night" || lighting == "night_glow"
        val isSpace = locationId == "space"
        val isEvening = moodId == "evening" || lighting == "golden"
        val isRain = moodId == "rain"
        val colors = when {
            isSpace -> intArrayOf(Color.rgb(6, 9, 26), Color.rgb(22, 18, 56), Color.rgb(34, 48, 84))
            isNight -> intArrayOf(Color.rgb(10, 18, 46), Color.rgb(26, 38, 78), Color.rgb(52, 66, 104))
            isRain -> intArrayOf(Color.rgb(68, 82, 102), Color.rgb(106, 122, 140), Color.rgb(142, 156, 172))
            isEvening -> intArrayOf(Color.rgb(64, 72, 126), Color.rgb(224, 122, 86), Color.rgb(252, 204, 128))
            moodId == "fog" -> intArrayOf(Color.rgb(162, 176, 190), Color.rgb(198, 208, 218), Color.rgb(220, 226, 232))
            moodId == "noon" -> intArrayOf(Color.rgb(42, 134, 222), Color.rgb(112, 190, 248), Color.rgb(206, 236, 255))
            else -> intArrayOf(Color.rgb(58, 142, 224), Color.rgb(138, 204, 248), Color.rgb(228, 244, 255))
        }
        paint.shader = LinearGradient(0f, 0f, 0f, h * 0.62f, colors, floatArrayOf(0f, 0.56f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // Volumetric sun / moon glow
        val orbX = w * if (isEvening) 0.72f else 0.78f
        val orbY = h * if (isEvening) 0.34f else 0.2f
        val orbR = min(w, h) * 0.085f
        val orbColor = when {
            isNight || isSpace -> Color.rgb(232, 242, 255)
            isEvening -> Color.rgb(255, 196, 108)
            else -> Color.rgb(255, 248, 202)
        }
        if (!isRain) {
            paint.shader = RadialGradient(
                orbX, orbY, orbR * 3.0f,
                intArrayOf(orbColor, Color.argb(95, Color.red(orbColor), Color.green(orbColor), Color.blue(orbColor)), Color.argb(0, 255, 255, 255)),
                floatArrayOf(0.18f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(orbX, orbY, orbR * 3.0f, paint)
            paint.shader = null
        }

        // Stars in night/space sky
        if (isNight || isSpace) {
            paint.style = Paint.Style.FILL
            for (i in 0 until 48) {
                val sx = ((i * 97.3f + 19f) % 100f) / 100f * w
                val sy = ((i * 53.7f + 7f) % 44f) / 100f * h
                val twinkle = 0.55f + 0.45f * sin(t * 2.2f + i * 1.1f)
                paint.color = Color.argb((twinkle * 235).toInt(), 245, 248, 255)
                canvas.drawCircle(sx, sy, (1.2f + (i % 3) * 0.6f), paint)
            }
        } else {
            // Soft layered 3D clouds drifting across sky
            val cloudAlpha = if (isRain) 180 else 215
            for (i in 0 until 5) {
                val drift = ((i * 0.24f + t * 0.015f) % 1.3f) - 0.15f
                val cx = drift * w
                val cy = h * (0.11f + (i % 3) * 0.065f)
                val cr = min(w, h) * (0.048f + (i % 2) * 0.018f)
                val cBase = if (isRain) Color.argb(cloudAlpha, 146, 158, 174) else Color.argb(cloudAlpha, 252, 253, 255)
                paint.color = cBase
                canvas.drawOval(RectF(cx - cr * 1.8f, cy - cr * 0.65f, cx + cr * 1.8f, cy + cr * 0.55f), paint)
                canvas.drawCircle(cx - cr * 0.55f, cy - cr * 0.35f, cr * 0.8f, paint)
                canvas.drawCircle(cx + cr * 0.42f, cy - cr * 0.28f, cr * 0.72f, paint)
            }
        }
    }

    private fun drawGroundPlane3D(
        canvas: Canvas,
        w: Float,
        h: Float,
        cam: Camera3D,
        locationId: String,
        isNight: Boolean,
        isEvening: Boolean,
        isRain: Boolean,
        fogColor: Int,
        t: Float,
        paint: Paint
    ) {
        val isWater = locationId in setOf("river", "coxs", "barishal", "mymen")
        val isCity = locationId in setOf("city", "croad", "dhaka", "traffic", "market", "rooftop")
        val isSpace = locationId == "space"
        val groundBase = when {
            isSpace -> Color.rgb(42, 48, 72)
            isWater -> Color.rgb(36, 118, 168)
            isCity -> Color.rgb(78, 86, 98)
            locationId in setOf("coxs") -> Color.rgb(218, 192, 140)
            locationId in setOf("rangpur", "sylhet") -> Color.rgb(92, 164, 72)
            else -> Color.rgb(78, 146, 68)
        }
        val groundLit = shadeColor(
            groundBase,
            when {
                isNight -> 0.45f
                isEvening -> 0.86f
                isRain -> 0.72f
                else -> 1.0f
            }
        )
        val horizonPt = cam.project(Vec3(0f, 0f, 40f))
        val horizonY = (horizonPt?.y ?: (h * 0.48f)).coerceIn(h * 0.32f, h * 0.62f)

        paint.shader = LinearGradient(0f, horizonY, 0f, h, fogColor, groundLit, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, horizonY, w, h, paint)
        paint.shader = null

        // Perspective grid / terrain lines for unmistakable 3D spatial depth
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f
        val lineColor = when {
            isWater -> Color.argb(95, 190, 236, 255)
            isCity -> Color.argb(72, 220, 225, 235)
            isSpace -> Color.argb(88, 114, 245, 232)
            else -> Color.argb(48, 255, 255, 220)
        }
        paint.color = lineColor

        // Longitudinal Z rays converging to the 3D vanishing point
        for (gx in -8..8) {
            val xWorld = gx * 1.4f
            val pNear = cam.project(Vec3(xWorld, 0f, -1.8f)) ?: continue
            val pFar = cam.project(Vec3(xWorld, 0f, 24f)) ?: continue
            canvas.drawLine(pNear.x, pNear.y, pFar.x, pFar.y, paint)
        }
        // Latitudinal horizontal depth rings
        val waveShift = if (isWater) (t * 0.7f) % 1.4f else 0f
        for (gz in 0..16) {
            val zWorld = -1.2f + gz * 1.4f + waveShift
            val pL = cam.project(Vec3(-14f, 0f, zWorld)) ?: continue
            val pR = cam.project(Vec3(14f, 0f, zWorld)) ?: continue
            canvas.drawLine(pL.x, pL.y, pR.x, pR.y, paint)
        }

        // Road center dashed strip for roads/city scenes
        if (locationId in setOf("vroad", "croad", "city", "dhaka", "traffic")) {
            val rNearL = cam.project(Vec3(-1.35f, 0.01f, -1.8f))
            val rNearR = cam.project(Vec3(1.35f, 0.01f, -1.8f))
            val rFarL = cam.project(Vec3(-1.35f, 0.01f, 22f))
            val rFarR = cam.project(Vec3(1.35f, 0.01f, 22f))
            if (rNearL != null && rNearR != null && rFarL != null && rFarR != null) {
                val roadPath = Path().apply {
                    moveTo(rNearL.x, rNearL.y)
                    lineTo(rNearR.x, rNearR.y)
                    lineTo(rFarR.x, rFarR.y)
                    lineTo(rFarL.x, rFarL.y)
                    close()
                }
                paint.style = Paint.Style.FILL
                paint.color = shadeColor(Color.rgb(58, 62, 70), if (isNight) 0.55f else 1f)
                canvas.drawPath(roadPath, paint)

                // Dashed lane markings in 3D perspective
                paint.color = Color.argb(190, 245, 226, 130)
                for (dz in 0..10) {
                    val z0 = -0.8f + dz * 2.0f
                    val z1 = z0 + 0.9f
                    val a = cam.project(Vec3(-0.06f, 0.02f, z0)) ?: continue
                    val b = cam.project(Vec3(0.06f, 0.02f, z0)) ?: continue
                    val c = cam.project(Vec3(0.06f, 0.02f, z1)) ?: continue
                    val d = cam.project(Vec3(-0.06f, 0.02f, z1)) ?: continue
                    val dash = Path().apply {
                        moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); lineTo(d.x, d.y); close()
                    }
                    canvas.drawPath(dash, paint)
                }
            }
        }
        paint.style = Paint.Style.FILL
    }

    private fun drawIndoorRoom3D(
        canvas: Canvas,
        w: Float,
        h: Float,
        cam: Camera3D,
        locationId: String,
        isNight: Boolean,
        fogColor: Int,
        paint: Paint
    ) {
        val wallColor = when (locationId) {
            "lab" -> Color.rgb(198, 214, 224)
            "classroom", "school" -> Color.rgb(228, 218, 194)
            "office" -> Color.rgb(212, 218, 226)
            "underground" -> Color.rgb(92, 82, 78)
            else -> Color.rgb(232, 212, 186)
        }
        val floorColor = when (locationId) {
            "lab" -> Color.rgb(148, 162, 174)
            "underground" -> Color.rgb(66, 58, 54)
            else -> Color.rgb(144, 102, 68)
        }
        val ceilingColor = shadeColor(wallColor, 0.88f)
        val lightScale = if (isNight) 0.56f else 1.0f

        val roomW = 5.4f
        val roomH = 4.2f
        val zNear = -2.2f
        val zBack = 6.2f

        val bl = cam.project(Vec3(-roomW, 0f, zBack))
        val br = cam.project(Vec3(roomW, 0f, zBack))
        val tl = cam.project(Vec3(-roomW, roomH, zBack))
        val tr = cam.project(Vec3(roomW, roomH, zBack))
        val fl = cam.project(Vec3(-roomW, 0f, zNear))
        val fr = cam.project(Vec3(roomW, 0f, zNear))

        // Back wall
        paint.color = shadeColor(wallColor, lightScale, fogColor = fogColor, fogAmount = 0.14f)
        canvas.drawRect(0f, 0f, w, h, paint)

        if (bl != null && br != null && tl != null && tr != null) {
            // Left perspective wall
            val leftWall = Path().apply {
                moveTo(0f, 0f); lineTo(tl.x, tl.y); lineTo(bl.x, bl.y); lineTo(0f, h); close()
            }
            paint.color = shadeColor(wallColor, lightScale * 0.78f)
            canvas.drawPath(leftWall, paint)

            // Right perspective wall
            val rightWall = Path().apply {
                moveTo(w, 0f); lineTo(tr.x, tr.y); lineTo(br.x, br.y); lineTo(w, h); close()
            }
            paint.color = shadeColor(wallColor, lightScale * 0.86f)
            canvas.drawPath(rightWall, paint)

            // Ceiling plane
            val ceil = Path().apply {
                moveTo(0f, 0f); lineTo(w, 0f); lineTo(tr.x, tr.y); lineTo(tl.x, tl.y); close()
            }
            paint.color = shadeColor(ceilingColor, lightScale * 0.92f)
            canvas.drawPath(ceil, paint)

            // Floor plane with 3D wood/tile perspective lines
            val floor = Path().apply {
                moveTo(bl.x, bl.y); lineTo(br.x, br.y)
                lineTo(fr?.x ?: w, fr?.y ?: h)
                lineTo(fl?.x ?: 0f, fl?.y ?: h)
                close()
            }
            paint.color = shadeColor(floorColor, lightScale)
            canvas.drawPath(floor, paint)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f
            paint.color = Color.argb(65, 255, 240, 220)
            for (gx in -4..4) {
                val p0 = cam.project(Vec3(gx * 1.2f, 0f, zNear)) ?: continue
                val p1 = cam.project(Vec3(gx * 1.2f, 0f, zBack)) ?: continue
                canvas.drawLine(p0.x, p0.y, p1.x, p1.y, paint)
            }
            paint.style = Paint.Style.FILL

            // 3D Back wall window with sky glow
            val wL = cam.project(Vec3(-1.3f, 1.8f, zBack - 0.02f))
            val wR = cam.project(Vec3(1.3f, 3.2f, zBack - 0.02f))
            if (wL != null && wR != null) {
                val winRect = RectF(wL.x, wR.y, wR.x, wL.y)
                paint.shader = LinearGradient(
                    winRect.left, winRect.top, winRect.left, winRect.bottom,
                    if (isNight) Color.rgb(18, 28, 66) else Color.rgb(122, 202, 250),
                    if (isNight) Color.rgb(42, 58, 102) else Color.rgb(220, 244, 255),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(winRect, paint)
                paint.shader = null
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 5f
                paint.color = shadeColor(Color.rgb(92, 62, 42), lightScale)
                canvas.drawRect(winRect, paint)
                canvas.drawLine(winRect.centerX(), winRect.top, winRect.centerX(), winRect.bottom, paint)
                canvas.drawLine(winRect.left, winRect.centerY(), winRect.right, winRect.centerY(), paint)
                paint.style = Paint.Style.FILL
            }
        }
    }

    private fun populateOutdoorWorld3D(
        out: MutableList<Drawable3D>,
        cam: Camera3D,
        locationId: String,
        lightDir: Vec3,
        fogColor: Int,
        isNight: Boolean,
        isEvening: Boolean,
        isRain: Boolean,
        t: Float,
        paint: Paint
    ) {
        val isCity = locationId in setOf("city", "croad", "dhaka", "traffic", "market", "rooftop")
        val isForest = locationId in setOf("sundarban", "rajshahi", "tree", "sylhet")
        val isHill = locationId in setOf("bandarban", "ctg", "sylhet")
        val isWater = locationId in setOf("river", "coxs", "barishal", "mymen")

        // Distant 3D mountain / hill pyramids
        if (isHill || (!isCity && !isWater)) {
            val hills = listOf(
                Triple(Vec3(-7.5f, 0f, 15f), 4.6f, 4.2f),
                Triple(Vec3(0.5f, 0f, 18f), 6.0f, 4.9f),
                Triple(Vec3(7.8f, 0f, 14f), 4.8f, 3.8f)
            )
            hills.forEach { (pos, radius, heightY) ->
                val proj = cam.project(pos) ?: return@forEach
                val fogAmt = ((proj.depth - 5f) / 22f).coerceIn(0f, 0.55f)
                val baseCol = if (isHill) Color.rgb(52, 122, 86) else Color.rgb(66, 128, 92)
                out += Drawable3D(proj.depth) { c ->
                    drawPyramid3D(c, cam, pos, radius, heightY, baseCol, lightDir, fogColor, fogAmt, paint)
                }
            }
        }

        // 3D extruded buildings (city skyline OR village cottages)
        if (isCity) {
            val buildings = listOf(
                Triple(Vec3(-5.0f, 0f, 8.2f), Vec3(2.2f, 5.2f, 2.0f), Color.rgb(108, 126, 152)),
                Triple(Vec3(-2.6f, 0f, 11.4f), Vec3(2.0f, 6.8f, 2.2f), Color.rgb(88, 110, 138)),
                Triple(Vec3(3.2f, 0f, 9.2f), Vec3(2.4f, 5.8f, 2.2f), Color.rgb(134, 118, 108)),
                Triple(Vec3(5.6f, 0f, 7.6f), Vec3(2.1f, 4.5f, 2.0f), Color.rgb(96, 132, 144))
            )
            buildings.forEach { (pos, dim, col) ->
                val proj = cam.project(pos) ?: return@forEach
                val fogAmt = ((proj.depth - 4f) / 20f).coerceIn(0f, 0.45f)
                out += Drawable3D(proj.depth) { c ->
                    drawBox3D(c, cam, pos, dim.x, dim.y, dim.z, col, lightDir, fogColor, fogAmt, paint, windowsLit = isNight || isEvening)
                }
            }
        } else if (!isWater) {
            // Village 3D houses with pitched roofs
            val houses = listOf(
                Vec3(-4.2f, 0f, 6.4f) to Color.rgb(214, 186, 146),
                Vec3(4.3f, 0f, 7.2f) to Color.rgb(198, 174, 142)
            )
            houses.forEach { (pos, wallCol) ->
                val proj = cam.project(pos) ?: return@forEach
                val fogAmt = ((proj.depth - 4f) / 20f).coerceIn(0f, 0.35f)
                out += Drawable3D(proj.depth) { c ->
                    drawBox3D(c, cam, pos, 2.1f, 1.55f, 1.8f, wallCol, lightDir, fogColor, fogAmt, paint, windowsLit = isNight)
                    drawPyramid3D(c, cam, Vec3(pos.x, 1.55f, pos.z), 1.55f, 1.15f, Color.rgb(168, 72, 54), lightDir, fogColor, fogAmt, paint)
                }
            }
        }

        // 3D Trees with cylindrical trunks & volumetric shaded sphere canopies
        val treePositions = when {
            isForest -> listOf(
                Vec3(-4.8f, 0f, 4.0f), Vec3(-2.4f, 0f, 6.2f), Vec3(0.4f, 0f, 7.8f),
                Vec3(2.9f, 0f, 5.8f), Vec3(4.9f, 0f, 4.2f)
            )
            isWater -> listOf(Vec3(-4.8f, 0f, 8.8f), Vec3(4.8f, 0f, 9.4f))
            isCity -> listOf(Vec3(-3.8f, 0f, 4.4f), Vec3(3.9f, 0f, 4.6f))
            else -> listOf(Vec3(-3.2f, 0f, 3.8f), Vec3(3.4f, 0f, 4.2f), Vec3(-0.8f, 0f, 9.5f))
        }
        treePositions.forEach { pos ->
            val proj = cam.project(pos) ?: return@forEach
            val fogAmt = ((proj.depth - 4f) / 20f).coerceIn(0f, 0.42f)
            val sway = sin(t * (if (isRain) 2.4f else 1.1f) + pos.x) * (if (isRain) 0.14f else 0.05f)
            out += Drawable3D(proj.depth) { c ->
                drawTree3D(c, cam, pos, sway, lightDir, fogColor, fogAmt, isNight, paint)
            }
        }

        // Gently bobbing 3D boat for river / water worlds
        if (isWater) {
            val boatPos = Vec3(sin(t * 0.45f) * 1.4f, sin(t * 1.6f) * 0.06f, 5.4f)
            addProp3D(out, cam, "boat", boatPos, lightDir, fogColor, isNight, t, paint)
        }
    }

    private fun drawBox3D(
        canvas: Canvas,
        cam: Camera3D,
        baseCenter: Vec3,
        wBox: Float,
        hBox: Float,
        dBox: Float,
        baseColor: Int,
        lightDir: Vec3,
        fogColor: Int,
        fogAmount: Float,
        paint: Paint,
        windowsLit: Boolean = false
    ) {
        val hw = wBox * 0.5f
        val hd = dBox * 0.5f
        val x = baseCenter.x
        val y = baseCenter.y
        val z = baseCenter.z

        // 8 corners of the box
        val fbl = cam.project(Vec3(x - hw, y, z - hd)) ?: return
        val fbr = cam.project(Vec3(x + hw, y, z - hd)) ?: return
        val ftl = cam.project(Vec3(x - hw, y + hBox, z - hd)) ?: return
        val ftr = cam.project(Vec3(x + hw, y + hBox, z - hd)) ?: return
        val bbl = cam.project(Vec3(x - hw, y, z + hd))
        val bbr = cam.project(Vec3(x + hw, y, z + hd))
        val btl = cam.project(Vec3(x - hw, y + hBox, z + hd))
        val btr = cam.project(Vec3(x + hw, y + hBox, z + hd))

        paint.style = Paint.Style.FILL
        // Left side face
        if (bbl != null && btl != null && fbl.x > bbl.x - 1f) {
            val nLeft = Vec3(-1f, 0f, 0f)
            val l = 0.52f + 0.55f * max(0f, nLeft.dot(lightDir))
            paint.color = shadeColor(baseColor, l, fogColor = fogColor, fogAmount = fogAmount)
            val path = Path().apply {
                moveTo(bbl.x, bbl.y); lineTo(fbl.x, fbl.y); lineTo(ftl.x, ftl.y); lineTo(btl.x, btl.y); close()
            }
            canvas.drawPath(path, paint)
        }
        // Right side face
        if (bbr != null && btr != null && bbr.x > fbr.x - 1f) {
            val nRight = Vec3(1f, 0f, 0f)
            val l = 0.52f + 0.55f * max(0f, nRight.dot(lightDir))
            paint.color = shadeColor(baseColor, l, fogColor = fogColor, fogAmount = fogAmount)
            val path = Path().apply {
                moveTo(fbr.x, fbr.y); lineTo(bbr.x, bbr.y); lineTo(btr.x, btr.y); lineTo(ftr.x, ftr.y); close()
            }
            canvas.drawPath(path, paint)
        }
        // Top face
        if (btl != null && btr != null && ftl.y > btl.y - 1f) {
            val nTop = Vec3(0f, 1f, 0f)
            val l = 0.62f + 0.45f * max(0f, nTop.dot(lightDir))
            paint.color = shadeColor(baseColor, l, fogColor = fogColor, fogAmount = fogAmount)
            val path = Path().apply {
                moveTo(ftl.x, ftl.y); lineTo(ftr.x, ftr.y); lineTo(btr.x, btr.y); lineTo(btl.x, btl.y); close()
            }
            canvas.drawPath(path, paint)
        }
        // Front face
        val nFront = Vec3(0f, 0f, -1f)
        val lf = 0.58f + 0.5f * max(0f, nFront.dot(lightDir))
        paint.color = shadeColor(baseColor, lf, fogColor = fogColor, fogAmount = fogAmount)
        val front = Path().apply {
            moveTo(fbl.x, fbl.y); lineTo(fbr.x, fbr.y); lineTo(ftr.x, ftr.y); lineTo(ftl.x, ftl.y); close()
        }
        canvas.drawPath(front, paint)

        // Subtle crisp edge highlight
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f
        paint.color = Color.argb(42, 255, 255, 255)
        canvas.drawPath(front, paint)
        paint.style = Paint.Style.FILL

        // Windows on taller buildings
        if (hBox >= 2.2f) {
            val rows = (hBox / 1.1f).toInt().coerceIn(2, 5)
            val winColor = if (windowsLit) Color.rgb(255, 224, 130) else Color.rgb(74, 118, 152)
            paint.color = winColor
            for (r in 0 until rows) {
                val wy = y + 0.55f + r * 0.95f
                for (col in -1..1) {
                    val wx = x + col * (wBox * 0.28f)
                    val wp = cam.project(Vec3(wx, wy, z - hd - 0.01f)) ?: continue
                    val ww = wp.scale * wBox * 0.14f
                    val wh = wp.scale * 0.42f
                    canvas.drawRect(wp.x - ww * 0.5f, wp.y - wh * 0.5f, wp.x + ww * 0.5f, wp.y + wh * 0.5f, paint)
                }
            }
        }
    }

    private fun drawPyramid3D(
        canvas: Canvas,
        cam: Camera3D,
        baseCenter: Vec3,
        radius: Float,
        heightY: Float,
        baseColor: Int,
        lightDir: Vec3,
        fogColor: Int,
        fogAmount: Float,
        paint: Paint
    ) {
        val apex = cam.project(Vec3(baseCenter.x, baseCenter.y + heightY, baseCenter.z)) ?: return
        val fl = cam.project(Vec3(baseCenter.x - radius, baseCenter.y, baseCenter.z - radius * 0.7f)) ?: return
        val fr = cam.project(Vec3(baseCenter.x + radius, baseCenter.y, baseCenter.z - radius * 0.7f)) ?: return
        val midFront = cam.project(Vec3(baseCenter.x, baseCenter.y, baseCenter.z - radius))

        paint.style = Paint.Style.FILL
        if (midFront != null) {
            val lLeft = 0.52f + 0.55f * max(0f, Vec3(-0.6f, 0.6f, -0.5f).normalized().dot(lightDir))
            paint.color = shadeColor(baseColor, lLeft, fogColor = fogColor, fogAmount = fogAmount)
            canvas.drawPath(Path().apply { moveTo(fl.x, fl.y); lineTo(midFront.x, midFront.y); lineTo(apex.x, apex.y); close() }, paint)

            val lRight = 0.52f + 0.55f * max(0f, Vec3(0.6f, 0.6f, -0.5f).normalized().dot(lightDir))
            paint.color = shadeColor(baseColor, lRight, fogColor = fogColor, fogAmount = fogAmount)
            canvas.drawPath(Path().apply { moveTo(midFront.x, midFront.y); lineTo(fr.x, fr.y); lineTo(apex.x, apex.y); close() }, paint)
        } else {
            paint.color = shadeColor(baseColor, 0.85f, fogColor = fogColor, fogAmount = fogAmount)
            canvas.drawPath(Path().apply { moveTo(fl.x, fl.y); lineTo(fr.x, fr.y); lineTo(apex.x, apex.y); close() }, paint)
        }
    }

    private fun drawSphere3D(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        baseColor: Int,
        lightDir: Vec3,
        fogColor: Int,
        fogAmount: Float,
        paint: Paint
    ) {
        if (r <= 1f) return
        val hiX = cx - lightDir.x * r * 0.34f
        val hiY = cy - lightDir.y * r * 0.34f
        val highlight = shadeColor(baseColor, 1.24f, rimBoost = 0.22f, fogColor = fogColor, fogAmount = fogAmount)
        val mid = shadeColor(baseColor, 0.96f, fogColor = fogColor, fogAmount = fogAmount)
        val shadow = shadeColor(baseColor, 0.46f, fogColor = fogColor, fogAmount = fogAmount)
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(hiX, hiY, r * 1.15f, intArrayOf(highlight, mid, shadow), floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null
    }

    private fun drawTree3D(
        canvas: Canvas,
        cam: Camera3D,
        basePos: Vec3,
        swayX: Float,
        lightDir: Vec3,
        fogColor: Int,
        fogAmount: Float,
        isNight: Boolean,
        paint: Paint
    ) {
        val base = cam.project(basePos) ?: return
        val top = cam.project(Vec3(basePos.x + swayX, basePos.y + 1.85f, basePos.z)) ?: return
        val trunkW = base.scale * 0.28f

        // Ground AO shadow
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(if (isNight) 65 else 82, 12, 20, 14)
        canvas.drawOval(RectF(base.x - trunkW * 2.8f, base.y - trunkW * 0.65f, base.x + trunkW * 2.8f, base.y + trunkW * 0.65f), paint)

        // Shaded 3D cylindrical trunk
        paint.shader = LinearGradient(
            base.x - trunkW * 0.5f, base.y, base.x + trunkW * 0.5f, base.y,
            shadeColor(Color.rgb(92, 58, 34), 0.55f, fogColor = fogColor, fogAmount = fogAmount),
            shadeColor(Color.rgb(122, 78, 46), 1.05f, fogColor = fogColor, fogAmount = fogAmount),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(base.x - trunkW * 0.5f, top.y, base.x + trunkW * 0.5f, base.y, paint)
        paint.shader = null

        // Multi-sphere volumetric foliage crown
        val leafColor = if (isNight) Color.rgb(34, 82, 54) else Color.rgb(54, 148, 66)
        val r = top.scale * 0.72f
        drawSphere3D(canvas, top.x - r * 0.52f, top.y + r * 0.25f, r * 0.75f, shadeColor(leafColor, 0.85f), lightDir, fogColor, fogAmount, paint)
        drawSphere3D(canvas, top.x + r * 0.5f, top.y + r * 0.2f, r * 0.78f, shadeColor(leafColor, 0.92f), lightDir, fogColor, fogAmount, paint)
        drawSphere3D(canvas, top.x, top.y - r * 0.34f, r * 0.92f, leafColor, lightDir, fogColor, fogAmount, paint)
    }

    private fun addProp3D(
        out: MutableList<Drawable3D>,
        cam: Camera3D,
        propId: String,
        pos: Vec3,
        lightDir: Vec3,
        fogColor: Int,
        isNight: Boolean,
        t: Float,
        paint: Paint
    ) {
        val proj = cam.project(pos) ?: return
        val fogAmt = ((proj.depth - 4f) / 22f).coerceIn(0f, 0.35f)
        out += Drawable3D(proj.depth) { c ->
            when (propId) {
                "cake" -> {
                    // 3D birthday table + layered 3D cake + flickering candle flame
                    drawBox3D(c, cam, pos, 1.5f, 0.65f, 0.9f, Color.rgb(168, 108, 68), lightDir, fogColor, fogAmt, paint)
                    val cakeBase = cam.project(Vec3(pos.x, pos.y + 0.65f, pos.z)) ?: return@Drawable3D
                    val cr = cakeBase.scale * 0.38f
                    paint.style = Paint.Style.FILL
                    paint.color = shadeColor(Color.rgb(255, 214, 224), 0.95f)
                    c.drawRoundRect(RectF(cakeBase.x - cr, cakeBase.y - cr * 0.7f, cakeBase.x + cr, cakeBase.y), cr * 0.22f, cr * 0.22f, paint)
                    paint.color = Color.rgb(255, 118, 152)
                    c.drawOval(RectF(cakeBase.x - cr, cakeBase.y - cr * 0.85f, cakeBase.x + cr, cakeBase.y - cr * 0.45f), paint)
                    // Candle + glowing animated flame
                    paint.color = Color.rgb(255, 240, 180)
                    c.drawRect(cakeBase.x - 3f, cakeBase.y - cr * 1.35f, cakeBase.x + 3f, cakeBase.y - cr * 0.65f, paint)
                    val flick = 0.85f + 0.15f * sin(t * 14f)
                    paint.shader = RadialGradient(
                        cakeBase.x, cakeBase.y - cr * 1.48f, cr * 0.55f * flick,
                        intArrayOf(Color.rgb(255, 252, 190), Color.argb(140, 255, 150, 40), Color.argb(0, 255, 120, 0)),
                        floatArrayOf(0.15f, 0.5f, 1f), Shader.TileMode.CLAMP
                    )
                    c.drawCircle(cakeBase.x, cakeBase.y - cr * 1.48f, cr * 0.55f * flick, paint)
                    paint.shader = null
                }
                "balloon" -> {
                    val bob = sin(t * 2.2f + pos.x) * 0.14f
                    val bTop = cam.project(Vec3(pos.x, pos.y + 1.8f + bob, pos.z)) ?: return@Drawable3D
                    val bBot = cam.project(Vec3(pos.x, pos.y, pos.z)) ?: return@Drawable3D
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.6f
                    paint.color = Color.argb(165, 240, 240, 240)
                    c.drawLine(bBot.x, bBot.y, bTop.x, bTop.y, paint)
                    drawSphere3D(c, bTop.x, bTop.y, bTop.scale * 0.34f, Color.rgb(255, 92, 128), lightDir, fogColor, fogAmt, paint)
                }
                "gift" -> {
                    drawBox3D(c, cam, pos, 0.68f, 0.58f, 0.68f, Color.rgb(228, 72, 92), lightDir, fogColor, fogAmt, paint)
                    drawBox3D(c, cam, Vec3(pos.x, pos.y + 0.58f, pos.z), 0.74f, 0.14f, 0.74f, Color.rgb(255, 214, 72), lightDir, fogColor, fogAmt, paint)
                }
                "football" -> {
                    val bounce = abs(sin(t * 3.0f)) * 0.35f
                    val bp = cam.project(Vec3(pos.x, pos.y + 0.24f + bounce, pos.z)) ?: return@Drawable3D
                    drawSphere3D(c, bp.x, bp.y, bp.scale * 0.24f, Color.rgb(245, 246, 250), lightDir, fogColor, fogAmt, paint)
                }
                "boat" -> {
                    drawBox3D(c, cam, pos, 1.9f, 0.42f, 0.85f, Color.rgb(112, 68, 42), lightDir, fogColor, fogAmt, paint)
                    drawBox3D(c, cam, Vec3(pos.x, pos.y + 0.42f, pos.z), 1.0f, 0.46f, 0.72f, Color.rgb(186, 134, 76), lightDir, fogColor, fogAmt, paint)
                }
                "table" -> drawBox3D(c, cam, pos, 1.4f, 0.72f, 0.85f, Color.rgb(142, 94, 58), lightDir, fogColor, fogAmt, paint)
                "chair" -> drawBox3D(c, cam, pos, 0.62f, 0.54f, 0.62f, Color.rgb(122, 78, 48), lightDir, fogColor, fogAmt, paint)
                "lantern" -> {
                    val lp = cam.project(Vec3(pos.x, pos.y + 0.85f, pos.z)) ?: return@Drawable3D
                    drawSphere3D(c, lp.x, lp.y, lp.scale * 0.24f, Color.rgb(255, 214, 118), lightDir, fogColor, 0f, paint)
                }
                "door_mystery" -> {
                    drawBox3D(c, cam, pos, 1.35f, 2.35f, 0.28f, Color.rgb(74, 48, 128), lightDir, fogColor, fogAmt, paint, windowsLit = isNight)
                }
                else -> {
                    drawBox3D(c, cam, pos, 0.8f, 0.8f, 0.8f, Color.rgb(126, 152, 178), lightDir, fogColor, fogAmt, paint)
                }
            }
        }
    }

    private fun drawCharacter3D(
        canvas: Canvas,
        cam: Camera3D,
        character: CharacterProfile,
        worldPos: Vec3,
        action: String,
        expression: String,
        isSpeaking: Boolean,
        mouthOpen: Float,
        gazeX: Float,
        t: Float,
        lightDir: Vec3,
        fogColor: Int,
        paint: Paint
    ) {
        val hScale = character.heightScale.coerceIn(0.55f, 1.35f)
        val bScale = character.bodyType.coerceIn(0.75f, 1.45f)
        val bob = when (action) {
            "jump" -> abs(sin(t * 5.2f)) * 0.42f
            "run" -> abs(sin(t * 8.5f)) * 0.14f
            "walk" -> abs(sin(t * 5.2f)) * 0.08f
            "dance" -> abs(sin(t * 6.0f)) * 0.18f
            else -> sin(t * 2.1f) * 0.025f
        }
        val sitDrop = if (action == "sit") -0.26f else 0f
        val yFoot = worldPos.y + bob + sitDrop
        val footP = cam.project(Vec3(worldPos.x, worldPos.y, worldPos.z)) ?: return
        val hipP = cam.project(Vec3(worldPos.x, yFoot + 0.72f * hScale, worldPos.z)) ?: return
        val torsoTopP = cam.project(Vec3(worldPos.x, yFoot + 1.42f * hScale, worldPos.z)) ?: return
        val headP = cam.project(Vec3(worldPos.x, yFoot + 1.78f * hScale, worldPos.z)) ?: return

        val fogAmt = ((footP.depth - 3f) / 22f).coerceIn(0f, 0.3f)
        val skinColor = parseColorSafe(character.skinColorHex, Color.rgb(224, 172, 130))
        val shirtColor = parseColorSafe(character.shirtColorHex, Color.rgb(52, 146, 212))
        val pantsColor = parseColorSafe(character.pantsColorHex, Color.rgb(44, 62, 92))
        val hairColor = parseColorSafe(character.hairColorHex, Color.rgb(34, 34, 34))

        val rUnit = footP.scale * hScale
        // 1. Soft 3D cast ground shadow ellipse
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(92, 10, 14, 24)
        val shadowW = rUnit * 0.42f * bScale
        canvas.drawOval(RectF(footP.x - shadowW, footP.y - shadowW * 0.25f, footP.x + shadowW, footP.y + shadowW * 0.25f), paint)

        // 2. 3D Capsule Legs with stride animation
        val stride = when (action) {
            "run" -> sin(t * 8.5f) * rUnit * 0.22f
            "walk" -> sin(t * 5.2f) * rUnit * 0.14f
            "dance" -> sin(t * 6.0f) * rUnit * 0.10f
            else -> 0f
        }
        val legW = rUnit * 0.15f * bScale
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = legW
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = shadeColor(pantsColor, 0.85f, fogColor = fogColor, fogAmount = fogAmt)
        canvas.drawLine(hipP.x - legW * 0.72f, hipP.y, footP.x - legW * 0.82f + stride, footP.y - legW * 0.2f, paint)
        paint.color = shadeColor(pantsColor, 1.02f, fogColor = fogColor, fogAmount = fogAmt)
        canvas.drawLine(hipP.x + legW * 0.72f, hipP.y, footP.x + legW * 0.82f - stride, footP.y - legW * 0.2f, paint)
        paint.style = Paint.Style.FILL

        // 3. 3D Shaded Torso (capsule with radial highlight)
        val torsoHalfW = rUnit * 0.28f * bScale
        val torsoRect = RectF(
            torsoTopP.x - torsoHalfW,
            torsoTopP.y,
            hipP.x + torsoHalfW,
            hipP.y + torsoHalfW * 0.22f
        )
        paint.shader = LinearGradient(
            torsoRect.left, torsoRect.centerY(), torsoRect.right, torsoRect.centerY(),
            intArrayOf(
                shadeColor(shirtColor, 0.56f, fogColor = fogColor, fogAmount = fogAmt),
                shadeColor(shirtColor, 1.18f, rimBoost = 0.12f, fogColor = fogColor, fogAmount = fogAmt),
                shadeColor(shirtColor, 0.68f, fogColor = fogColor, fogAmount = fogAmt)
            ),
            floatArrayOf(0f, 0.36f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(torsoRect, torsoHalfW * 0.72f, torsoHalfW * 0.52f, paint)
        paint.shader = null

        // 4. 3D Articulated Arms
        val armSwing = when (action) {
            "wave" -> sin(t * 7.5f) * rUnit * 0.26f
            "clap" -> sin(t * 10f) * rUnit * 0.10f
            "run" -> sin(t * 8.5f + PI.toFloat()) * rUnit * 0.24f
            "walk" -> sin(t * 5.2f + PI.toFloat()) * rUnit * 0.14f
            "dance" -> sin(t * 6.0f) * rUnit * 0.28f
            else -> if (isSpeaking) sin(t * 4.2f) * rUnit * 0.08f else 0f
        }
        val armTopY = torsoTopP.y + torsoHalfW * 0.38f
        val leftHandY = if (action == "wave") armTopY - rUnit * 0.38f else hipP.y - rUnit * 0.06f - armSwing * 0.35f
        val rightHandY = if (action == "dance" || action == "jump") armTopY - rUnit * 0.35f else hipP.y - rUnit * 0.06f + armSwing * 0.35f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = rUnit * 0.12f * bScale
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = shadeColor(skinColor, 0.90f, fogColor = fogColor, fogAmount = fogAmt)
        canvas.drawLine(torsoRect.left + 2f, armTopY, torsoRect.left - rUnit * 0.14f + armSwing * 0.25f, leftHandY, paint)
        canvas.drawLine(torsoRect.right - 2f, armTopY, torsoRect.right + rUnit * 0.14f - armSwing * 0.25f, rightHandY, paint)
        paint.style = Paint.Style.FILL

        // 5. 3D Volumetric Head Sphere with Lambertian lighting
        val headR = headP.scale * 0.31f * hScale
        drawSphere3D(canvas, headP.x, headP.y, headR, skinColor, lightDir, fogColor, fogAmt, paint)

        // Hair cap / hijab hemisphere
        if (character.hairStyle != "bald") {
            paint.color = shadeColor(hairColor, 0.95f, fogColor = fogColor, fogAmount = fogAmt)
            if (character.hairStyle == "hijab") {
                canvas.drawArc(RectF(headP.x - headR * 1.12f, headP.y - headR * 1.12f, headP.x + headR * 1.12f, headP.y + headR * 1.12f), 155f, 230f, true, paint)
            } else {
                canvas.drawArc(RectF(headP.x - headR * 1.03f, headP.y - headR * 1.08f, headP.x + headR * 1.03f, headP.y + headR * 0.25f), 180f, 180f, true, paint)
            }
        }

        // 6. Expressive 3D Eyes & Gaze Tracking
        val eyeOffsetX = headR * 0.34f
        val eyeY = headP.y - headR * 0.08f
        val eyeR = headR * 0.14f
        val blink = ((t + worldPos.x).mod(4.2f) in 4.02f..4.15f)
        if (blink) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = max(1.8f, headR * 0.07f)
            paint.color = Color.rgb(32, 24, 20)
            canvas.drawLine(headP.x - eyeOffsetX - eyeR, eyeY, headP.x - eyeOffsetX + eyeR, eyeY, paint)
            canvas.drawLine(headP.x + eyeOffsetX - eyeR, eyeY, headP.x + eyeOffsetX + eyeR, eyeY, paint)
            paint.style = Paint.Style.FILL
        } else {
            val pupilShift = gazeX * eyeR * 0.32f
            for (sign in listOf(-1f, 1f)) {
                val ex = headP.x + sign * eyeOffsetX
                paint.color = Color.WHITE
                canvas.drawCircle(ex, eyeY, eyeR, paint)
                paint.color = Color.rgb(28, 22, 22)
                canvas.drawCircle(ex + pupilShift, eyeY, eyeR * 0.56f, paint)
                paint.color = Color.WHITE
                canvas.drawCircle(ex + pupilShift - eyeR * 0.18f, eyeY - eyeR * 0.22f, eyeR * 0.20f, paint)
            }
        }

        // 7. Synchronized 3D Lip-Sync Mouth & Emotion
        val mouthY = headP.y + headR * 0.38f
        val openAmt = when {
            isSpeaking && mouthOpen >= 0f -> mouthOpen.coerceIn(0.08f, 1f)
            isSpeaking -> (0.25f + 0.55f * abs(sin(t * 11f))).coerceIn(0.15f, 0.9f)
            else -> 0f
        }
        if (openAmt > 0.08f) {
            paint.color = Color.rgb(122, 36, 48)
            val mw = headR * (0.28f + openAmt * 0.12f)
            val mh = headR * (0.08f + openAmt * 0.26f)
            canvas.drawOval(RectF(headP.x - mw, mouthY - mh * 0.5f, headP.x + mw, mouthY + mh), paint)
        } else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = max(2f, headR * 0.07f)
            paint.color = Color.rgb(92, 38, 38)
            when (expression) {
                "happy" -> canvas.drawArc(RectF(headP.x - headR * 0.28f, mouthY - headR * 0.2f, headP.x + headR * 0.28f, mouthY + headR * 0.18f), 10f, 160f, false, paint)
                "sad", "angry" -> canvas.drawArc(RectF(headP.x - headR * 0.25f, mouthY - headR * 0.02f, headP.x + headR * 0.25f, mouthY + headR * 0.28f), 200f, 140f, false, paint)
                "surprise" -> canvas.drawOval(RectF(headP.x - headR * 0.14f, mouthY - headR * 0.12f, headP.x + headR * 0.14f, mouthY + headR * 0.16f), paint)
                else -> canvas.drawLine(headP.x - headR * 0.22f, mouthY, headP.x + headR * 0.22f, mouthY, paint)
            }
            paint.style = Paint.Style.FILL
        }
    }

    private fun drawRain3D(canvas: Canvas, w: Float, h: Float, t: Float, paint: Paint) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.0f
        paint.color = Color.argb(150, 200, 224, 248)
        for (i in 0 until 72) {
            val depth = 0.4f + (i % 6) * 0.16f
            val rx = ((i * 73.1f + t * 180f * depth) % (w + 60f)) - 30f
            val ry = ((i * 119.7f + t * 620f * depth) % (h + 60f)) - 30f
            val len = 14f + 22f * depth
            canvas.drawLine(rx, ry, rx - len * 0.22f, ry + len, paint)
        }
        paint.style = Paint.Style.FILL
    }
}
