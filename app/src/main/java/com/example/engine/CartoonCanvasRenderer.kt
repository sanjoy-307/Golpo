package com.example.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Shared 2D Cartoon Renderer used identically by Live Preview, Thumbnail Export,
 * YouTube Thumbnail Export, and MP4 Video Encoding (MediaCodec + MediaMuxer).
 *
 * Fixes key prototype rendering bugs:
 * - Room interior has proper walls/floor/window and NO indoor rain or fog
 * - Mymensingh bridge pillars properly touch the river water surface
 * - Burqa face cutout aligns correctly with left/right/front faceDirection
 * - Props are spaced without awkward overlap
 * - Captions dynamically wrap and size their pill box to actual text bounds
 * - Aspect ratio 9:16 and 16:9 thumbnails preserve true proportions
 */
object CartoonCanvasRenderer {

    private val bitmapCache = LinkedHashMap<String, Bitmap>(16, 0.75f, true)
    private val fontCache = LinkedHashMap<String, Typeface>(6, 0.75f, true)

    fun clearImageCache() {
        synchronized(bitmapCache) {
            bitmapCache.clear()
        }
        synchronized(fontCache) {
            fontCache.clear()
        }
    }

    fun resolveProjectFont(customFontPath: String?, fallback: Typeface?): Typeface? {
        if (customFontPath.isNullOrBlank() || !com.example.data.ProjectCodec.isAllowedLocalPath(customFontPath)) return fallback
        val file = File(customFontPath)
        if (!file.exists() || !file.isFile || file.length() !in 100L..(15L * 1024L * 1024L)) return fallback
        synchronized(fontCache) {
            fontCache[customFontPath]?.let { return it }
            return try {
                Typeface.createFromFile(file).also { tf ->
                    if (fontCache.size >= 6) {
                        fontCache.keys.firstOrNull()?.let { fontCache.remove(it) }
                    }
                    fontCache[customFontPath] = tf
                }
            } catch (_: Exception) {
                fallback
            }
        }
    }

    private fun loadBitmapCached(path: String?): Bitmap? {
        if (path.isNullOrBlank() || !com.example.data.ProjectCodec.isAllowedLocalPath(path)) return null
        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() !in 1L..(12L * 1024L * 1024L)) return null
        synchronized(bitmapCache) {
            val cached = bitmapCache[path]
            if (cached != null && !cached.isRecycled) return cached
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
            var sample = 1
            while (max(opts.outWidth, opts.outHeight) / sample > 1280) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeFile(path, decodeOpts) ?: return null
            if (bitmapCache.size >= 14) {
                val oldestKey = bitmapCache.keys.firstOrNull()
                if (oldestKey != null) bitmapCache.remove(oldestKey)
            }
            bitmapCache[path] = bmp
            return bmp
        }
    }

    private fun parseColor(hex: String?, fallback: Int): Int {
        if (hex.isNullOrBlank()) return fallback
        return try {
            Color.parseColor(hex.trim())
        } catch (_: Exception) {
            fallback
        }
    }

    fun renderFrame(
        canvas: Canvas,
        width: Int,
        height: Int,
        project: CartoonProject,
        scene: CartoonScene,
        localTimeSec: Float,
        sceneDurationSec: Float,
        captionOverride: Boolean? = null,
        bengaliTypeface: Typeface? = null
    ) {
        if (width <= 0 || height <= 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val progress = (localTimeSec / sceneDurationSec.coerceAtLeast(0.5f)).coerceIn(0f, 1f)
        val isIndoor = AdvancedStoryRenderer.isIndoorWorld(scene.locationId)
        val resolvedTypeface = resolveProjectFont(project.references.customFontPath, bengaliTypeface)

        val layerSaveCount = if (scene.filter == "bw") {
            val cm = ColorMatrix().apply { setSaturation(0f) }
            val bwPaint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
            canvas.saveLayer(0f, 0f, w, h, bwPaint)
        } else {
            canvas.save()
        }

        // Clear canvas before transition so slide/zoom transitions never expose stale previous-frame ghosts
        canvas.drawColor(Color.rgb(18, 18, 28))

        // Apply scene transition on entry
        applyTransition(canvas, w, h, scene.transition, localTimeSec)

        val charMap = project.characters.associateBy { it.id }
        val activeDialogue = resolveActiveDialogue(scene, localTimeSec, sceneDurationSec)
        val activeSpeakerId = activeDialogue?.speakerId ?: scene.primarySpeakerId
        val activeMouthOpenness = if (activeDialogue != null && !activeDialogue.audioPath.isNullOrBlank()) {
            AudioWaveformEngine.resolveMouthOpennessForScene(scene, localTimeSec, sceneDurationSec)
        } else {
            -1f
        }

        val richCustomWorld3d = scene.locationId in setOf(
            "desert", "hospital", "station", "historical", "futuristic",
            "underground", "portal", "lab", "classroom", "observatory",
            "rooftop", "space", "fantasy"
        )
        val hasRichArticulatedAction = scene.primaryAction in CharacterMotionAndPropRenderer.allMotionActions ||
            scene.charPoses.values.any { it in CharacterMotionAndPropRenderer.allMotionActions }
        if (project.settings.visualStyle == "3d" && !richCustomWorld3d && scene.moodId != "snow" && !hasRichArticulatedAction) {
            Scene3DRenderer.render3DFrame(
                canvas = canvas,
                width = width,
                height = height,
                project = project,
                scene = scene,
                localTimeSec = localTimeSec,
                sceneDurationSec = sceneDurationSec,
                activeSpeakerId = activeSpeakerId,
                activeDialogueText = activeDialogue?.text,
                activeDialogueEmotion = activeDialogue?.emotion,
                mouthOpenness = if (activeDialogue != null) activeMouthOpenness else 0f
            )
            drawStickers(canvas, w, h, scene, min(w, h) / 440f)
            canvas.restoreToCount(layerSaveCount)

            if ((scene.transition == "fade" || scene.transition == "crossfade") && localTimeSec < 0.55f) {
                val tp = (localTimeSec / 0.55f).coerceIn(0f, 1f)
                val maxAlpha = if (scene.transition == "crossfade") 180f else 235f
                val alpha = ((1f - tp) * maxAlpha).toInt().coerceIn(0, 255)
                val rgb = if (scene.transition == "crossfade") Color.argb(alpha, 24, 18, 36) else Color.argb(alpha, 0, 0, 0)
                canvas.drawColor(rgb)
            }
            applyLightingOverlay(canvas, w, h, scene.lighting, isIndoor, localTimeSec)
            applyFilterOverlay(canvas, w, h, scene.filter, project.settings.visualStyle)
            if (scene.board != null) {
                AdvancedStoryRenderer.drawComparisonBoard(canvas, w, h, scene.board, localTimeSec, resolvedTypeface)
            }
            if (scene.visualCallouts.isNotEmpty()) {
                AdvancedStoryRenderer.drawVisualCallouts(canvas, w, h, scene.visualCallouts, localTimeSec, resolvedTypeface)
            }
            if (scene.signboardText.isNotBlank()) {
                AdvancedStoryRenderer.drawSignboard(canvas, w, h, scene.signboardText, resolvedTypeface)
            }
            if (scene.pipZoomLabel.isNotBlank() || scene.pipZoomTarget.isNotBlank()) {
                AdvancedStoryRenderer.drawPipZoomInset(canvas, w, h, scene.pipZoomLabel, scene.pipZoomTarget, localTimeSec, resolvedTypeface)
            }
            AdvancedStoryRenderer.drawSceneRoleTreatment(canvas, w, h, scene, localTimeSec, resolvedTypeface)
            val showCaption3d = captionOverride ?: project.settings.captionOn
            if (showCaption3d && activeDialogue != null && activeDialogue.text.isNotBlank()) {
                drawCaption(
                    canvas = canvas,
                    w = w,
                    h = h,
                    speakerName = charMap[activeDialogue.speakerId]?.name,
                    fullText = activeDialogue.text,
                    localProgress = resolveDialogueProgress(scene, activeDialogue.id, localTimeSec, sceneDurationSec),
                    project = project,
                    scene = scene,
                    typeface = resolvedTypeface
                )
            }
            return
        }

        val castListPreview = scene.castIds.mapNotNull { charMap[it] }.ifEmpty {
            project.characters.take(2)
        }
        val activeSpeakerFracX = castListPreview.indexOfFirst { it.id == activeSpeakerId }
            .takeIf { it >= 0 }
            ?.let { sIdx ->
                val ch = castListPreview[sIdx]
                val defX = (sIdx + 1f) / (castListPreview.size + 1f)
                val sX = scene.charStartX[ch.id] ?: defX
                val eX = scene.charEndX[ch.id] ?: sX
                (sX + (eX - sX) * progress).coerceIn(0.15f, 0.85f)
            }

        // Apply camera angle + camera movement transform (2D pipeline)
        applyCameraTransform(canvas, w, h, scene, progress, localTimeSec, activeSpeakerFracX, castListPreview.size)

        val allActs = scene.charPoses.values + scene.primaryAction
        val isMotionScene = scene.cameraMovement in setOf("tracking", "follow", "orbit") ||
            scene.cameraAngle in setOf("front_track", "side_track", "rear_track", "action") ||
            allActs.any { it in CharacterMotionAndPropRenderer.locomotionActions }
        val parallaxSpeed = when {
            allActs.any { it == "fly_airplane" } -> 230f
            allActs.any { it == "fly_helicopter" } -> 165f
            allActs.any { it == "ride_train" } -> 210f
            allActs.any { it in setOf("drive_car", "ride_bus", "ride_truck", "ride_motorcycle") } -> 185f
            allActs.any { it == "ride_speedboat" } -> 175f
            allActs.any { it == "ride" || it == "ride_rickshaw" } -> 145f
            allActs.any { it == "run" } -> 108f
            allActs.any { it in setOf("ride_boat", "ride_launch", "ride_ship") } -> 84f
            allActs.any { it == "walk" } -> 64f
            isMotionScene -> 58f
            else -> 0f
        }

        // 1. Background layer (with multi-layer parallax scrolling for dynamic shots)
        val customBg = loadBitmapCached(scene.customBgImagePath)
        if (customBg != null) {
            drawCenterCropBitmap(canvas, customBg, w, h)
        } else {
            drawBackground(canvas, w, h, scene.locationId, scene.moodId, localTimeSec, project.settings.visualStyle, parallaxSpeed)
        }

        // Foreground parallax speed lines / road dashes when moving outdoors
        if (!isIndoor && parallaxSpeed > 0f) {
            drawParallaxForeground(canvas, w, h, scene.locationId, localTimeSec, parallaxSpeed)
        }

        // 2. Non-overlapping background props placed behind characters (cake & cinematic VFX render in foreground passes; skip redundant tiny door inside portal archway)
        val filteredProps = scene.props.filter { p ->
            p != "cake" &&
                p !in CinematicVfxRenderer.vfxPropIds &&
                !(scene.locationId == "portal" && p == "door_mystery")
        }
        drawProps(canvas, w, h, filteredProps, isIndoor, localTimeSec)

        // 3. Characters sorted by depth
        val castList = scene.castIds.mapNotNull { charMap[it] }.ifEmpty {
            project.characters.take(2)
        }

        val sortedCast = castList.mapIndexed { idx, ch ->
            val depth = scene.charDepthY[ch.id] ?: (0.5f + idx * 0.05f)
            Triple(idx, depth, ch)
        }.sortedBy { it.second }

        val unitScale = min(w, h) / 440f
        val groundY = if (isIndoor) h * 0.80f else h * 0.77f

        val speakerPosX = sortedCast.firstOrNull { (_, _, c) -> c.id == activeSpeakerId }?.let { (idx, _, c) ->
            val defaultX = (idx + 1f) / (castList.size + 1f)
            val sX = scene.charStartX[c.id] ?: defaultX
            val eX = scene.charEndX[c.id] ?: sX
            w * (sX + (eX - sX) * progress).coerceIn(0.08f, 0.92f)
        }

        val primaryIsVehicle = scene.primaryAction in CharacterMotionAndPropRenderer.vehicleActions
        val drawnSharedProps = mutableSetOf<String>()
        sortedCast.forEach { (idx, depth, ch) ->
            val explicitPose = scene.charPoses[ch.id]
            val action = explicitPose
                ?: if (ch.id == activeSpeakerId) scene.primaryAction else "stand"
            // Never float un-posed bystanders in water/sky/road when the cast is riding inside a moving vehicle!
            if (primaryIsVehicle && ch.id != scene.primarySpeakerId && explicitPose == null) {
                return@forEach
            }
            val defaultX = (idx + 1f) / (castList.size + 1f)
            val startX = scene.charStartX[ch.id] ?: defaultX
            val endX = scene.charEndX[ch.id] ?: startX
            val posXFrac = startX + (endX - startX) * progress
            val cx = w * posXFrac.coerceIn(0.08f, 0.92f)
            val cy = groundY + (depth - 0.5f) * h * 0.14f
            val isSpeaking = ch.id == activeSpeakerId && activeDialogue != null && activeDialogue.text.isNotBlank()
            val dialogueEmo = activeDialogue?.emotion.orEmpty()
            val expression = when {
                isSpeaking && dialogueEmo.isNotBlank() -> dialogueEmo
                action == "smile" || action == "laugh" || action == "dance" || action == "clap" -> "happy"
                action == "jump" -> if (dialogueEmo in setOf("scared", "surprise")) dialogueEmo else "excited"
                action == "cry" -> "crying"
                action == "angry" -> "angry"
                action == "surprise" -> "surprise"
                action == "react" -> dialogueEmo.takeIf { it != "neutral" } ?: "surprise"
                action == "duck" -> "scared"
                action == "wave" && dialogueEmo in setOf("happy", "excited", "funny") -> "happy"
                action in setOf("stand", "look") && dialogueEmo in setOf("happy", "excited", "laughing") -> "happy"
                action in setOf("stand", "look") && dialogueEmo in setOf("sad", "emotional", "crying") -> "sad"
                action in setOf("stand", "look") && dialogueEmo in setOf("fear", "scared", "nervous") -> "scared"
                else -> "neutral"
            }
            // Listener looks gently toward speaker for natural character interaction
            val lookAtSign = if (!isSpeaking && speakerPosX != null && ch.faceDirection == "front") {
                when {
                    speakerPosX < cx - w * 0.08f -> -0.6f
                    speakerPosX > cx + w * 0.08f -> 0.6f
                    else -> 0f
                }
            } else 0f

            // Ground dust puffs for moving/riding/running characters outdoors
            val charScale = unitScale * ch.heightScale * (0.9f + depth * 0.22f)
            if (!isIndoor && action in setOf("ride", "run", "walk", "drive_car", "ride_rickshaw", "ride_motorcycle", "ride_bus", "ride_truck")) {
                drawDustPuffs(canvas, cx, cy, unitScale * ch.heightScale, localTimeSec, if (action in setOf("drive_car", "ride_rickshaw", "ride_motorcycle", "ride_bus", "ride_truck")) "ride" else action)
            }

            // World-anchored interactive props behind character — draw shared door/board/stairs ONCE per frame in group shots!
            val sharedPropKey = when (action) {
                "open_door", "close_door" -> "door"
                "write" -> "board"
                "climb_stairs", "climb_stairs_down" -> "stairs"
                "pickup", "putdown" -> "parcel"
                else -> null
            }
            val rawStartX = scene.charStartX[ch.id] ?: defaultX
            val rawEndX = scene.charEndX[ch.id] ?: rawStartX
            if (sharedPropKey == null || drawnSharedProps.add(sharedPropKey)) {
                CharacterMotionAndPropRenderer.drawActionBackdropProp(
                    canvas = canvas,
                    action = action,
                    cx = cx,
                    baseFootY = cy,
                    startX = rawStartX,
                    endX = rawEndX,
                    w = w,
                    s = charScale,
                    progress = progress,
                    t = localTimeSec,
                    locationId = scene.locationId
                )
            }

            // Vertical elevation offset (stairs rise/descend; water craft float on river; air craft fly in sky!)
            val worldOffsetY = when {
                action in ExtendedVehicleRenderer.airVehicleActions -> -h * 0.34f
                action in ExtendedVehicleRenderer.waterVehicleActions && scene.locationId in setOf("river", "barishal", "mymen", "coxs", "ctg") -> -h * 0.12f
                else -> 0f
            }
            val elevOffsetY = CharacterMotionAndPropRenderer.computeElevationOffset(action, progress, charScale) + worldOffsetY

            drawCharacter(
                canvas = canvas,
                character = ch,
                cx = cx,
                footY = cy + elevOffsetY,
                baseScale = charScale,
                action = action,
                expression = expression,
                lookAtSign = lookAtSign,
                isSpeaking = isSpeaking,
                t = localTimeSec,
                visualStyle = project.settings.visualStyle,
                mouthOpenness = if (isSpeaking) activeMouthOpenness else 0f,
                progress = progress
            )
        }

        // 3b. Foreground celebration table/cake so characters stand behind it during cake cutting
        if (scene.props.contains("cake")) {
            drawForegroundCake(canvas, w, h, isIndoor, localTimeSec)
        }

        // 3c. Original cinematic VFX pass (energy shields, beams, shockwaves, vortex, crimson eruption, smoke, lightning)
        CinematicVfxRenderer.drawCinematicVfxOverlay(canvas, w, h, scene.props, localTimeSec)

        // 4. Weather effects (NEVER inside room/office/hospital!)
        if (!isIndoor) {
            when (scene.moodId) {
                "rain" -> drawRain(canvas, w, h, localTimeSec)
                "fog" -> drawFog(canvas, w, h, localTimeSec)
                "snow" -> drawSnow(canvas, w, h, localTimeSec)
            }
        }

        // 5. Emoji stickers (world-space)
        drawStickers(canvas, w, h, scene, unitScale)

        canvas.restoreToCount(layerSaveCount)

        // Apply snappy fade / crossfade transition overlay (avoiding pitch-black start frame)
        if ((scene.transition == "fade" || scene.transition == "crossfade") && localTimeSec < 0.35f) {
            val tp = (localTimeSec / 0.35f).coerceIn(0f, 1f)
            val maxAlpha = if (scene.transition == "crossfade") 130f else 165f
            val alpha = ((1f - tp) * maxAlpha).toInt().coerceIn(0, 255)
            val rgb = if (scene.transition == "crossfade") Color.argb(alpha, 24, 18, 36) else Color.argb(alpha, 0, 0, 0)
            canvas.drawColor(rgb)
        }

        // 6. Lighting atmosphere & sunbeams + visual style overlay / color filter
        applyLightingOverlay(canvas, w, h, scene.lighting, isIndoor, localTimeSec)
        applyFilterOverlay(canvas, w, h, scene.filter, project.settings.visualStyle)

        // 6b. Screen-space storytelling & educational HUD overlays (immune to camera pan/zoom clipping!)
        if (scene.board != null) {
            AdvancedStoryRenderer.drawComparisonBoard(canvas, w, h, scene.board, localTimeSec, resolvedTypeface)
        }
        if (scene.visualCallouts.isNotEmpty()) {
            AdvancedStoryRenderer.drawVisualCallouts(canvas, w, h, scene.visualCallouts, localTimeSec, resolvedTypeface)
        }
        if (scene.signboardText.isNotBlank()) {
            AdvancedStoryRenderer.drawSignboard(canvas, w, h, scene.signboardText, resolvedTypeface)
        }
        if (scene.pipZoomLabel.isNotBlank() || scene.pipZoomTarget.isNotBlank()) {
            AdvancedStoryRenderer.drawPipZoomInset(canvas, w, h, scene.pipZoomLabel, scene.pipZoomTarget, localTimeSec, resolvedTypeface)
        }
        AdvancedStoryRenderer.drawSceneRoleTreatment(canvas, w, h, scene, localTimeSec, resolvedTypeface)

        // 6c. Subtle widescreen letterbox framing for cinematic production formats in 16:9
        CinematicVfxRenderer.drawCinematicLetterbox(canvas, w, h, project.settings.productionFormat, project.settings.aspectRatio)

        // 7. Captions (uses custom project font when provided)
        val showCaption = captionOverride ?: project.settings.captionOn
        if (showCaption && activeDialogue != null && activeDialogue.text.isNotBlank()) {
            val speakerName = charMap[activeDialogue.speakerId]?.name
            drawCaption(
                canvas = canvas,
                w = w,
                h = h,
                speakerName = speakerName,
                fullText = activeDialogue.text,
                localProgress = resolveDialogueProgress(scene, activeDialogue.id, localTimeSec, sceneDurationSec),
                project = project,
                scene = scene,
                typeface = resolvedTypeface
            )
        }
    }

    fun renderThumbnail(
        project: CartoonProject,
        sceneIndex: Int = 0,
        bengaliTypeface: Typeface? = null
    ): Bitmap {
        val isLandscape = project.settings.aspectRatio == "16:9"
        val w = if (isLandscape) 1280 else 720
        val h = if (isLandscape) 720 else 1280
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val scene = project.scenes.getOrNull(sceneIndex) ?: CartoonScene()
        val dur = scene.effectiveDurationSec(project.settings.secondsPerChar)
        renderFrame(canvas, w, h, project, scene, dur * 0.35f, dur, captionOverride = false, bengaliTypeface = bengaliTypeface)

        // Stylish title banner at bottom
        val title = project.title.ifBlank { project.name }
        if (title.isNotBlank()) {
            val grad = LinearGradient(
                0f, h * 0.72f, 0f, h.toFloat(),
                intArrayOf(Color.TRANSPARENT, Color.argb(215, 22, 18, 48)),
                null, Shader.TileMode.CLAMP
            )
            val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = grad }
            canvas.drawRect(0f, h * 0.72f, w.toFloat(), h.toFloat(), gradPaint)

            val activeFont = resolveProjectFont(project.references.customFontPath, bengaliTypeface)
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = (min(w, h) * 0.085f).coerceIn(32f, 72f)
                typeface = Typeface.create(activeFont ?: Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(8f, 0f, 3f, Color.BLACK)
            }
            val sl = StaticLayout.Builder.obtain(title, 0, title.length, tp, (w * 0.86f).toInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(2)
                .build()
            canvas.save()
            canvas.translate(w * 0.07f, h - sl.height - h * 0.06f)
            sl.draw(canvas)
            canvas.restore()
        }
        return bmp
    }

    fun renderYoutubeThumbnail(
        project: CartoonProject,
        sceneIndex: Int = 0,
        bengaliTypeface: Typeface? = null
    ): Bitmap {
        val w = 1280
        val h = 720
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val scene = project.scenes.getOrNull(sceneIndex) ?: CartoonScene()
        val dur = scene.effectiveDurationSec(project.settings.secondsPerChar)
        renderFrame(canvas, w, h, project, scene, dur * 0.35f, dur, captionOverride = false, bengaliTypeface = bengaliTypeface)

        // Left-side vibrant gradient + bold thumbnail badge & title
        val grad = LinearGradient(
            0f, 0f, w * 0.65f, 0f,
            intArrayOf(Color.argb(230, 32, 22, 74), Color.argb(120, 32, 22, 74), Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = grad })

        // Badge pill
        val badgeRect = RectF(56f, 64f, 340f, 124f)
        canvas.drawRoundRect(badgeRect, 30f, 30f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF8A2B")
        })
        val activeFont = resolveProjectFont(project.references.customFontPath, bengaliTypeface)
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 30f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(activeFont ?: Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("বাংলা কার্টুন", badgeRect.centerX(), badgeRect.centerY() + 10f, badgePaint)

        // Main title
        val title = project.title.ifBlank { project.name }
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFE169")
            textSize = 76f
            typeface = Typeface.create(activeFont ?: Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(12f, 0f, 5f, Color.BLACK)
        }
        val sl = StaticLayout.Builder.obtain(title, 0, title.length, tp, 680)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(3)
            .build()
        canvas.save()
        canvas.translate(56f, 175f)
        sl.draw(canvas)
        canvas.restore()

        // Subtitle
        val subtitle = project.concept.take(70).ifBlank { "${project.scenes.size} টি দৃশ্য • গল্পকার স্টুডিও" }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 30f
            typeface = Typeface.create(activeFont ?: Typeface.DEFAULT, Typeface.NORMAL)
            setShadowLayer(6f, 0f, 2f, Color.BLACK)
        }
        val subSl = StaticLayout.Builder.obtain(subtitle, 0, subtitle.length, subPaint, 640)
            .setMaxLines(2)
            .build()
        canvas.save()
        canvas.translate(56f, 195f + sl.height + 16f)
        subSl.draw(canvas)
        canvas.restore()

        return bmp
    }

    internal fun resolveActiveDialogue(scene: CartoonScene, t: Float, totalDur: Float): com.example.domain.DialogueLine? =
        scene.resolveActiveDialogueWindow(t, totalDur)?.line

    private fun resolveDialogueProgress(scene: CartoonScene, dialogueId: String, t: Float, totalDur: Float): Float {
        val window = scene.computeDialogueWindows(totalDur).firstOrNull { it.line.id == dialogueId }
            ?: return (t / totalDur.coerceAtLeast(0.1f)).coerceIn(0f, 1f)
        return ((t - window.startSec) / window.speechDurationSec).coerceIn(0f, 1f)
    }

    private fun applyTransition(canvas: Canvas, w: Float, h: Float, transition: String, localTimeSec: Float) {
        val dur = 0.55f
        if (transition == "none" || localTimeSec >= dur) return
        val p = (localTimeSec / dur).coerceIn(0f, 1f)
        when (transition) {
            "slide" -> {
                val eased = 1f - (1f - p) * (1f - p)
                canvas.translate(w * (1f - eased) * 0.22f, 0f)
            }
            "zoom" -> {
                val s = 0.88f + 0.12f * p
                canvas.scale(s, s, w / 2f, h / 2f)
            }
            "fade", "crossfade" -> {
                // Fade/crossfade overlay is rendered cleanly after restoring canvas layer
            }
        }
    }

    private fun applyCameraTransform(
        canvas: Canvas,
        w: Float,
        h: Float,
        scene: CartoonScene,
        p: Float,
        t: Float,
        activeSpeakerFracX: Float? = null,
        castCount: Int = 2
    ) {
        val crowdDamp = if (castCount >= 3) 0.78f else 1.0f
        val angleZoom = when (scene.cameraAngle) {
            "establishing" -> 1.0f
            "medium" -> if (castCount >= 3) 1.05f else 1.12f
            "closeup" -> if (castCount >= 3) 1.10f else 1.32f
            "extreme_closeup" -> if (castCount >= 3) 1.16f else 1.52f
            "top" -> 1.06f
            "side" -> 1.08f
            "front" -> 1.10f
            "front_track" -> 1.16f
            "side_track" -> 1.12f
            "rear_track" -> 1.14f
            "action" -> if (castCount >= 3) 1.04f else 1.14f
            "low_angle" -> 1.04f
            "high_angle" -> 1.04f
            "aerial" -> 1.0f
            else -> 1.0f
        }
        val moveZoom = when (scene.cameraMovement) {
            "zoom_in" -> 1.0f + 0.14f * p * crowdDamp
            "zoom_out" -> 1.0f + 0.14f * (1f - p) * crowdDamp
            "dolly_in" -> 1.0f + 0.20f * p * crowdDamp
            "dolly_out" -> 1.0f + 0.20f * (1f - p) * crowdDamp
            "orbit" -> 1.06f + 0.05f * sin(p * PI.toFloat())
            else -> 1.0f
        }
        val movePanX = when (scene.cameraMovement) {
            "pan_left" -> w * 0.05f * (0.5f - p)
            "pan_right" -> w * 0.05f * (p - 0.5f)
            "tracking", "follow" -> w * 0.035f * sin(p * PI.toFloat())
            "orbit" -> w * 0.055f * sin(p * 2f * PI.toFloat())
            else -> 0f
        }
        val anglePanY = when (scene.cameraAngle) {
            "low_angle" -> h * 0.015f
            "high_angle" -> -h * 0.025f
            "aerial" -> -h * 0.035f
            else -> 0f
        }
        val movePanY = anglePanY + when (scene.cameraMovement) {
            "tilt_up" -> h * 0.045f * (0.5f - p)
            "tilt_down" -> h * 0.045f * (p - 0.5f)
            else -> 0f
        }
        val angleTilt = when (scene.cameraAngle) {
            "action" -> sin(t * 7.5f) * 1.1f
            "side_track" -> -0.8f
            "front_track" -> sin(t * 4.5f) * 0.7f
            "low_angle" -> -1.2f
            else -> 0f
        }
        val isTightShot = scene.cameraAngle == "closeup" || scene.cameraAngle == "extreme_closeup"
        val maxZoomCap = when (scene.cameraAngle) {
            "extreme_closeup" -> if (castCount >= 3) 1.18f else 1.85f
            "closeup" -> if (castCount >= 3) 1.14f else 1.55f
            else -> if (castCount >= 3) 1.16f else 1.55f
        }
        val totalZoom = (angleZoom * moveZoom * scene.cameraZoom).coerceIn(1.0f, maxZoomCap)
        // Frame close-ups gently around the active speaker without slicing neighbors off-screen in group scenes.
        val focusXFrac = if (isTightShot && activeSpeakerFracX != null) {
            val weight = ((totalZoom - 1.0f) / 0.55f).coerceIn(0f, 1f)
            val blended = 0.5f + (activeSpeakerFracX - 0.5f) * weight
            if (castCount >= 3) blended.coerceIn(0.42f, 0.58f) else blended.coerceIn(0.24f, 0.76f)
        } else 0.5f
        val focusY = if (isTightShot) h * 0.48f else h * 0.5f
        val offsetX = (scene.cameraPanX / 100f) * w * 0.15f + movePanX
        // Guarantee edge-safe overscan so pan/follow/tracking/tilt/orbit NEVER expose dark canvas borders!
        val overscanZoom = 1.0f + (abs(offsetX) / w) * 2.15f + (abs(movePanY) / h) * 2.15f + abs(angleTilt) * 0.025f
        val safeZoom = max(totalZoom, overscanZoom)
        canvas.translate(offsetX, movePanY)
        canvas.rotate(angleTilt, w / 2f, h / 2f)
        canvas.scale(safeZoom, safeZoom, w * focusXFrac, focusY)
    }

    private fun drawCenterCropBitmap(canvas: Canvas, bmp: Bitmap, w: Float, h: Float) {
        val scale = max(w / bmp.width, h / bmp.height)
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        val left = (w - dw) / 2f
        val top = (h - dh) / 2f
        canvas.drawBitmap(bmp, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun drawBackground(
        canvas: Canvas,
        w: Float,
        h: Float,
        loc: String,
        mood: String,
        t: Float,
        visualStyle: String,
        parallaxSpeed: Float = 0f
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (loc == "room" || loc == "office") {
            drawInteriorRoom(canvas, w, h, loc == "office", mood, paint)
            return
        }

        // Sky colors by mood
        val (skyTop, skyBot) = when {
            loc == "space" -> Color.parseColor("#080B1C") to Color.parseColor("#1D1942")
            mood == "dawn" -> Color.parseColor("#3E4B8E") to Color.parseColor("#FFB5A7")
            mood == "morning" -> Color.parseColor("#5BB8F5") to Color.parseColor("#FFE8C8")
            mood == "sunset" -> Color.parseColor("#6A2C70") to Color.parseColor("#FF6F59")
            mood == "evening" -> Color.parseColor("#473C8B") to Color.parseColor("#FF9A5C")
            mood == "night" -> Color.parseColor("#0C1433") to Color.parseColor("#24345C")
            mood == "rain" -> Color.parseColor("#4B5B6B") to Color.parseColor("#8A99A8")
            mood == "fog" -> Color.parseColor("#9BA8B4") to Color.parseColor("#E3E8ED")
            mood == "snow" -> Color.parseColor("#6E879E") to Color.parseColor("#D8E6F2")
            else -> Color.parseColor("#3FA9F5") to Color.parseColor("#CFEFFF")
        }
        paint.shader = LinearGradient(0f, 0f, 0f, h * 0.72f, skyTop, skyBot, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        val isEnclosedWorld = loc == "underground" || loc == "lab" || loc == "classroom" || loc == "hospital"
        // Sun / Moon / Stars (skip for enclosed indoor/underground worlds)
        if (!isEnclosedWorld && (loc == "space" || mood == "night")) {
            paint.color = Color.WHITE
            for (i in 0..38) {
                val sx = ((i * 97 + 13) % 100) / 100f * w
                val sy = ((i * 53 + 7) % 58) / 100f * h
                val twinkle = 0.55f + 0.45f * sin(t * 2.5f + i)
                paint.alpha = (twinkle * 255).toInt()
                canvas.drawCircle(sx, sy, if (i % 5 == 0) 3.2f else 1.8f, paint)
            }
            paint.alpha = 255
            paint.color = Color.parseColor("#FFF5CC")
            canvas.drawCircle(w * 0.78f, h * 0.16f, min(w, h) * 0.065f, paint)
        } else if (!isEnclosedWorld && mood != "rain" && mood != "fog" && mood != "snow") {
            val sunColor = when (mood) {
                "sunset" -> Color.parseColor("#FF784F")
                "dawn" -> Color.parseColor("#FFD1A6")
                "evening" -> Color.parseColor("#FFBC5E")
                else -> Color.parseColor("#FFE46B")
            }
            paint.color = sunColor
            val sunY = when (mood) {
                "sunset" -> h * 0.46f
                "dawn" -> h * 0.42f
                "evening" -> h * 0.36f
                else -> h * 0.18f
            }
            canvas.drawCircle(w * 0.78f, sunY, min(w, h) * 0.075f, paint)
        }

        // Drifting clouds (except space and enclosed worlds)
        if (loc != "space" && !isEnclosedWorld) {
            val cloudAlpha = if (mood == "night") 65 else if (mood == "rain" || mood == "snow") 190 else 230
            paint.color = if (mood == "rain") Color.argb(cloudAlpha, 110, 122, 136) else Color.argb(cloudAlpha, 255, 255, 255)
            val drift = (t * 14f) % (w + 260f)
            drawCloud(canvas, ((w * 0.15f + drift) % (w + 180f)) - 90f, h * 0.16f, min(w, h) * 0.06f, paint)
            drawCloud(canvas, ((w * 0.55f + drift * 0.7f) % (w + 180f)) - 90f, h * 0.24f, min(w, h) * 0.048f, paint)
        }
        // Reset alpha so subsequent world background shaders draw at 100% opacity!
        paint.alpha = 255

        val horizon = h * 0.62f

        // Location-specific landmarks
        when (loc) {
            "sylhet", "bandarban", "ctg" -> {
                paint.color = if (loc == "sylhet") Color.parseColor("#2E8B57") else Color.parseColor("#4D6A88")
                drawMountainRange(canvas, w, horizon, h * 0.22f, paint)
                paint.color = if (loc == "sylhet") Color.parseColor("#49A86A") else Color.parseColor("#3B7A57")
                drawMountainRange(canvas, w, horizon + h * 0.04f, h * 0.12f, paint)
                paint.color = Color.parseColor("#6CB359")
                canvas.drawRect(0f, horizon + h * 0.02f, w, h, paint)
                if (loc == "ctg") {
                    paint.color = Color.parseColor("#2980B9")
                    canvas.drawRect(0f, h * 0.68f, w, h * 0.85f, paint)
                    // Ship silhouette
                    paint.color = Color.parseColor("#C0392B")
                    canvas.drawRect(w * 0.56f, h * 0.63f, w * 0.82f, h * 0.69f, paint)
                    paint.color = Color.WHITE
                    canvas.drawRect(w * 0.62f, h * 0.57f, w * 0.76f, h * 0.63f, paint)
                }
            }

            "coxs" -> {
                paint.color = Color.parseColor("#1D8FE1")
                canvas.drawRect(0f, horizon - 10f, w, h * 0.72f, paint)
                paint.color = Color.argb(140, 255, 255, 255)
                for (i in 0..4) {
                    val wy = horizon + i * (h * 0.024f)
                    val shift = sin(t * 2.2f + i) * 14f
                    canvas.drawRoundRect(RectF(w * 0.05f + shift, wy, w * 0.95f + shift, wy + 5f), 4f, 4f, paint)
                }
                paint.color = Color.parseColor("#F5D393")
                canvas.drawRect(0f, h * 0.71f, w, h, paint)
                drawPalmTree(canvas, w * 0.12f, h * 0.73f, h * 0.25f, paint)
            }

            "river", "barishal", "mymen" -> {
                // Distant green bank
                paint.color = Color.parseColor("#4B9957")
                drawMountainRange(canvas, w, horizon - h * 0.02f, h * 0.08f, paint)
                // River water
                val riverTop = horizon
                paint.color = Color.parseColor("#2B8CBE")
                canvas.drawRect(0f, riverTop, w, h * 0.78f, paint)
                paint.color = Color.argb(100, 255, 255, 255)
                for (i in 0..5) {
                    val ry = riverTop + 12f + i * (h * 0.025f)
                    val sx = ((t * 22f + i * 70f) % (w - 80f))
                    canvas.drawRect(sx, ry, sx + 56f, ry + 3f, paint)
                }
                if (loc == "mymen") {
                    // FIXED: Bridge pillars strictly descend from bridge deck into river surface — never floating below or above!
                    val deckY = horizon + h * 0.01f
                    paint.color = Color.parseColor("#B0B8C1")
                    for (px in listOf(0.18f, 0.40f, 0.62f, 0.84f)) {
                        canvas.drawRect(w * px - 10f, deckY, w * px + 10f, h * 0.74f, paint)
                    }
                    paint.color = Color.parseColor("#6E7781")
                    canvas.drawRect(0f, deckY - 12f, w, deckY + 6f, paint)
                    // Truss arches above deck
                    val archPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#4A5568")
                        style = Paint.Style.STROKE
                        strokeWidth = 5f
                    }
                    for (i in 0..2) {
                        val ax = w * (0.18f + i * 0.22f)
                        val aw = w * 0.22f
                        canvas.drawArc(RectF(ax, deckY - h * 0.09f, ax + aw, deckY + h * 0.02f), 180f, 180f, false, archPaint)
                    }
                }
                // Foreground mud/grass bank where characters stand
                paint.color = Color.parseColor("#68B04C")
                canvas.drawRect(0f, h * 0.72f, w, h, paint)
                paint.color = Color.parseColor("#C59D6D")
                canvas.drawRect(0f, h * 0.72f, w, h * 0.76f, paint)
            }

            "city", "croad", "dhaka", "traffic", "market" -> {
                val buildingColors = listOf("#5A6F8C", "#7187A3", "#485C78", "#8C9CB0")
                for (i in 0..6) {
                    val bw = w / 6.2f
                    val bh = h * (0.18f + ((i * 37) % 24) / 100f)
                    val bx = i * (w / 6.5f) - 10f
                    paint.color = Color.parseColor(buildingColors[i % buildingColors.size])
                    canvas.drawRect(bx, horizon - bh + 40f, bx + bw - 6f, horizon + 40f, paint)
                    // Lit windows
                    paint.color = if (mood == "night" || mood == "evening") Color.parseColor("#FFE082") else Color.parseColor("#BFE3F7")
                    var wy = horizon - bh + 54f
                    while (wy < horizon + 18f) {
                        var wx = bx + 8f
                        while (wx < bx + bw - 20f) {
                            canvas.drawRect(wx, wy, wx + 8f, wy + 12f, paint)
                            wx += 16f
                        }
                        wy += 22f
                    }
                }
                if (loc == "dhaka") {
                    // Elevated metro viaduct + train
                    paint.color = Color.parseColor("#7F8C8D")
                    canvas.drawRect(0f, horizon - h * 0.08f, w, horizon - h * 0.06f, paint)
                    for (px in listOf(0.2f, 0.5f, 0.8f)) {
                        canvas.drawRect(w * px - 10f, horizon - h * 0.06f, w * px + 10f, horizon + 40f, paint)
                    }
                    val trainX = ((t * 68f) % (w + 260f)) - 180f
                    paint.color = Color.parseColor("#16A085")
                    canvas.drawRoundRect(RectF(trainX, horizon - h * 0.145f, trainX + 180f, horizon - h * 0.08f), 10f, 10f, paint)
                    paint.color = Color.WHITE
                    canvas.drawRect(trainX + 14f, horizon - h * 0.13f, trainX + 54f, horizon - h * 0.10f, paint)
                    canvas.drawRect(trainX + 68f, horizon - h * 0.13f, trainX + 108f, horizon - h * 0.10f, paint)
                    canvas.drawRect(trainX + 122f, horizon - h * 0.13f, trainX + 162f, horizon - h * 0.10f, paint)
                }
                // Road + footpath
                paint.color = Color.parseColor("#B8BFC6")
                canvas.drawRect(0f, h * 0.65f, w, h * 0.72f, paint)
                paint.color = Color.parseColor("#3B4048")
                canvas.drawRect(0f, h * 0.72f, w, h, paint)
                paint.color = Color.parseColor("#FFD93D")
                for (i in 0..5) {
                    val rx = i * (w / 5f) + 12f
                    canvas.drawRect(rx, h * 0.85f, rx + w * 0.11f, h * 0.865f, paint)
                }
                if (loc == "market") {
                    drawAwning(canvas, w * 0.08f, h * 0.56f, w * 0.24f, h * 0.12f, Color.parseColor("#E74C3C"), paint)
                    drawAwning(canvas, w * 0.68f, h * 0.56f, w * 0.24f, h * 0.12f, Color.parseColor("#2980B9"), paint)
                }
            }

            "school" -> {
                paint.color = Color.parseColor("#6AB04C")
                canvas.drawRect(0f, horizon, w, h, paint)
                // School building
                paint.color = Color.parseColor("#F4D6B0")
                canvas.drawRect(w * 0.12f, horizon - h * 0.24f, w * 0.88f, horizon + 12f, paint)
                paint.color = Color.parseColor("#B03A2E")
                canvas.drawRect(w * 0.09f, horizon - h * 0.27f, w * 0.91f, horizon - h * 0.23f, paint)
                // Door & windows
                paint.color = Color.parseColor("#6E473B")
                canvas.drawRect(w * 0.45f, horizon - h * 0.11f, w * 0.55f, horizon + 12f, paint)
                paint.color = Color.parseColor("#85C1E9")
                for (wx in listOf(0.20f, 0.31f, 0.62f, 0.73f)) {
                    canvas.drawRect(w * wx, horizon - h * 0.15f, w * (wx + 0.07f), horizon - h * 0.07f, paint)
                }
                // Flag pole
                paint.color = Color.parseColor("#5D6D7E")
                canvas.drawRect(w * 0.92f, horizon - h * 0.34f, w * 0.93f, horizon + 16f, paint)
                paint.color = Color.parseColor("#006A4E")
                canvas.drawRect(w * 0.82f, horizon - h * 0.33f, w * 0.92f, horizon - h * 0.26f, paint)
                paint.color = Color.parseColor("#F42A41")
                canvas.drawCircle(w * 0.87f, horizon - h * 0.295f, min(w, h) * 0.018f, paint)
            }

            "space" -> {
                // Distant ringed planet & crater ground
                paint.color = Color.parseColor("#9B59B6")
                canvas.drawCircle(w * 0.22f, h * 0.28f, min(w, h) * 0.09f, paint)
                val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#E8DAEF")
                    style = Paint.Style.STROKE
                    strokeWidth = 6f
                }
                canvas.drawOval(RectF(w * 0.08f, h * 0.25f, w * 0.36f, h * 0.31f), ringPaint)
                paint.color = Color.parseColor("#3B355A")
                canvas.drawRect(0f, h * 0.70f, w, h, paint)
                paint.color = Color.parseColor("#2A2542")
                canvas.drawOval(RectF(w * 0.18f, h * 0.76f, w * 0.36f, h * 0.81f), paint)
                canvas.drawOval(RectF(w * 0.68f, h * 0.80f, w * 0.88f, h * 0.86f), paint)
            }

            "fantasy" -> {
                // Glowing hills & fairytale castle
                paint.color = Color.parseColor("#5B4CE6")
                drawMountainRange(canvas, w, horizon, h * 0.16f, paint)
                paint.color = Color.parseColor("#F5E6FF")
                canvas.drawRect(w * 0.35f, horizon - h * 0.25f, w * 0.65f, horizon + 10f, paint)
                canvas.drawRect(w * 0.28f, horizon - h * 0.18f, w * 0.36f, horizon + 10f, paint)
                canvas.drawRect(w * 0.64f, horizon - h * 0.18f, w * 0.72f, horizon + 10f, paint)
                paint.color = Color.parseColor("#E05263")
                drawTriangle(canvas, w * 0.5f, horizon - h * 0.36f, w * 0.16f, h * 0.12f, paint)
                drawTriangle(canvas, w * 0.32f, horizon - h * 0.26f, w * 0.10f, h * 0.09f, paint)
                drawTriangle(canvas, w * 0.68f, horizon - h * 0.26f, w * 0.10f, h * 0.09f, paint)
                paint.color = Color.parseColor("#38B2AC")
                canvas.drawRect(0f, horizon, w, h, paint)
            }

            "lab", "classroom", "portal", "underground", "rooftop", "observatory",
            "desert", "hospital", "station", "historical", "futuristic" -> {
                AdvancedStoryRenderer.drawWorldBackground(canvas, w, h, loc, mood, horizon, t, paint)
            }

            else -> {
                // Village, vroad, tree, porch, sundarban, rajshahi, rangpur
                paint.color = if (loc == "rangpur") Color.parseColor("#E3C25A") else Color.parseColor("#65B34A")
                canvas.drawRect(0f, horizon, w, h, paint)
                if (loc == "vroad") {
                    paint.color = Color.parseColor("#D4A977")
                    val road = Path().apply {
                        moveTo(w * 0.42f, horizon)
                        lineTo(w * 0.58f, horizon)
                        lineTo(w * 0.88f, h)
                        lineTo(w * 0.12f, h)
                        close()
                    }
                    canvas.drawPath(road, paint)
                }
                if (loc == "village" || loc == "porch") {
                    // Cozy rural hut
                    paint.color = Color.parseColor("#E8C89E")
                    canvas.drawRect(w * 0.08f, horizon - h * 0.12f, w * 0.38f, horizon + 10f, paint)
                    paint.color = Color.parseColor("#B85A34")
                    drawTriangle(canvas, w * 0.23f, horizon - h * 0.22f, w * 0.38f, h * 0.11f, paint)
                    paint.color = Color.parseColor("#6E4427")
                    canvas.drawRect(w * 0.20f, horizon - h * 0.06f, w * 0.26f, horizon + 10f, paint)
                }
                // Multi-layer swaying trees with gentle parallax scrolling in tracking/ride shots
                val trunkColor = Color.parseColor("#6E473B")
                val leafColor = if (loc == "sundarban") Color.parseColor("#1E6B3B") else Color.parseColor("#2E8B57")
                if (parallaxSpeed > 0f) {
                    val midShift = (t * parallaxSpeed * 0.42f) % (w + 180f)
                    for (i in 0..3) {
                        val tx = ((w * (0.18f + i * 0.30f) - midShift) % (w + 180f) + (w + 180f)) % (w + 180f) - 90f
                        val sway = sin(t * 1.8f + i) * 3.5f
                        drawTree(canvas, tx + sway, horizon + 10f, h * (0.20f + (i % 2) * 0.05f), trunkColor, leafColor, paint)
                    }
                } else {
                    val swayR = sin(t * 1.5f) * 3f
                    drawTree(canvas, w * 0.84f + swayR, horizon + 8f, h * 0.24f, trunkColor, leafColor, paint)
                    if (loc == "tree" || loc == "sundarban" || loc == "rajshahi") {
                        drawTree(canvas, w * 0.16f - swayR * 0.8f, horizon + 10f, h * 0.27f, trunkColor, leafColor, paint)
                    }
                }
            }
        }

        // Hand-drawn / Storybook subtle paper tint
        if (visualStyle == "storybook" || visualStyle == "handdrawn") {
            canvas.drawColor(Color.argb(26, 255, 224, 178))
        }
    }

    private fun drawParallaxForeground(
        canvas: Canvas,
        w: Float,
        h: Float,
        loc: String,
        t: Float,
        speed: Float
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val fastShift = (t * speed * 1.15f) % w
        val isRoad = loc in setOf("vroad", "croad", "city", "dhaka", "traffic")
        val noGrassWorld = loc in setOf("desert", "futuristic", "space", "lab", "hospital", "station", "underground", "portal", "rooftop", "observatory", "historical")
        if (isRoad) {
            paint.color = Color.argb(145, 255, 240, 200)
            for (i in 0..5) {
                val sx = ((i * (w / 4f) - fastShift) % (w + 120f) + (w + 120f)) % (w + 120f) - 60f
                canvas.drawRoundRect(RectF(sx, h * 0.84f, sx + w * 0.09f, h * 0.855f), 4f, 4f, paint)
            }
        } else if (loc == "desert") {
            paint.color = Color.argb(115, 212, 160, 88)
            for (i in 0..6) {
                val gx = ((i * (w / 5f) - fastShift) % (w + 80f) + (w + 80f)) % (w + 80f) - 40f
                canvas.drawOval(RectF(gx, h * 0.85f, gx + 28f, h * 0.87f), paint)
            }
        } else if (loc == "futuristic") {
            paint.color = Color.argb(120, 0, 229, 255)
            for (i in 0..5) {
                val gx = ((i * (w / 4.5f) - fastShift) % (w + 90f) + (w + 90f)) % (w + 90f) - 45f
                canvas.drawRect(gx, h * 0.85f, gx + 26f, h * 0.858f, paint)
            }
        } else if (!noGrassWorld) {
            // Passing foreground grass blades/tufts for convincing motion depth
            paint.color = Color.argb(120, 46, 125, 50)
            for (i in 0..7) {
                val gx = ((i * (w / 5.5f) - fastShift) % (w + 80f) + (w + 80f)) % (w + 80f) - 40f
                canvas.drawOval(RectF(gx, h * 0.84f, gx + 24f, h * 0.87f), paint)
            }
        }
        // Subtle wind/speed streaks for energetic riding/chasing shots
        if (speed >= 95f) {
            paint.color = Color.argb(85, 255, 255, 255)
            paint.strokeWidth = 2.6f
            for (i in 0..5) {
                val lx = ((i * 197f - t * speed * 2.2f) % (w + 140f) + (w + 140f)) % (w + 140f) - 70f
                val ly = h * (0.28f + (i % 4) * 0.14f)
                canvas.drawLine(lx, ly, lx + 42f, ly, paint)
            }
        }
    }

    private fun drawDustPuffs(
        canvas: Canvas,
        cx: Float,
        footY: Float,
        scale: Float,
        t: Float,
        action: String
    ) {
        val count = if (action == "ride") 4 else if (action == "run") 3 else 2
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until count) {
            val cycle = (t * (if (action == "ride") 4.2f else 2.8f) + i * 0.33f) % 1f
            val px = cx - (22f + cycle * 48f) * scale
            val py = footY - cycle * 16f * scale
            val r = (5f + cycle * 10f) * scale
            val alpha = ((1f - cycle) * 130f).toInt().coerceIn(0, 140)
            paint.color = Color.argb(alpha, 232, 214, 186)
            canvas.drawCircle(px, py, r, paint)
        }
    }

    private fun applyLightingOverlay(
        canvas: Canvas,
        w: Float,
        h: Float,
        lighting: String,
        isIndoor: Boolean,
        t: Float
    ) {
        when (lighting) {
            "golden" -> {
                canvas.drawColor(Color.argb(20, 255, 195, 110))
                if (!isIndoor) {
                    val beam = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(
                            w * 0.90f, 0f, w * 0.48f, h * 0.56f,
                            intArrayOf(Color.argb(28, 255, 240, 190), Color.TRANSPARENT),
                            null, Shader.TileMode.CLAMP
                        )
                    }
                    val sway = sin(t * 0.8f) * w * 0.02f
                    val path = Path().apply {
                        moveTo(w * 0.72f + sway, 0f)
                        lineTo(w * 0.98f + sway, 0f)
                        lineTo(w * 0.62f, h * 0.62f)
                        lineTo(w * 0.36f, h * 0.62f)
                        close()
                    }
                    canvas.drawPath(path, beam)
                }
            }
            "dramatic" -> {
                val vig = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = android.graphics.RadialGradient(
                        w * 0.5f, h * 0.45f, max(w, h) * 0.68f,
                        intArrayOf(Color.TRANSPARENT, Color.argb(120, 18, 12, 30)),
                        null, Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, w, h, vig)
            }
            "cool" -> canvas.drawColor(Color.argb(28, 110, 175, 255))
            "night_glow" -> {
                canvas.drawColor(Color.argb(46, 16, 26, 68))
                val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = android.graphics.RadialGradient(
                        w * 0.78f, h * 0.18f, min(w, h) * 0.48f,
                        intArrayOf(Color.argb(65, 215, 232, 255), Color.TRANSPARENT),
                        null, Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, w, h, glow)
            }
            "soft" -> canvas.drawColor(Color.argb(22, 255, 248, 236))
        }
    }

    private fun drawInteriorRoom(canvas: Canvas, w: Float, h: Float, isOffice: Boolean, mood: String, paint: Paint) {
        // Warm indoor wall gradient (no outdoor sky gap, no indoor rain!)
        paint.shader = LinearGradient(
            0f, 0f, 0f, h * 0.72f,
            if (isOffice) Color.parseColor("#EEF2F7") else Color.parseColor("#FCF5E8"),
            if (isOffice) Color.parseColor("#D6DEE8") else Color.parseColor("#EADCC5"),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h * 0.72f, paint)
        paint.shader = null

        // Baseboard & wainscot stripe
        paint.color = if (isOffice) Color.parseColor("#B5C0CC") else Color.parseColor("#C7B090")
        canvas.drawRect(0f, h * 0.68f, w, h * 0.72f, paint)
        // Floor with subtle wood planks
        paint.color = if (isOffice) Color.parseColor("#9DA8B5") else Color.parseColor("#C99E6F")
        canvas.drawRect(0f, h * 0.72f, w, h, paint)
        paint.color = Color.argb(38, 70, 44, 22)
        for (i in 1..4) {
            val fy = h * (0.72f + i * 0.056f)
            canvas.drawLine(0f, fy, w, fy, paint)
        }

        // Window showing exterior mood light + curtains
        val winTopColor = when (mood) {
            "night" -> Color.parseColor("#132042")
            "evening" -> Color.parseColor("#6A4C93")
            "rain" -> Color.parseColor("#546678")
            else -> Color.parseColor("#69BCEB")
        }
        val winBotColor = when (mood) {
            "night" -> Color.parseColor("#2A3F6E")
            "evening" -> Color.parseColor("#F7A56B")
            "rain" -> Color.parseColor("#8A9BAE")
            else -> Color.parseColor("#CDEEFF")
        }
        val winRect = RectF(w * 0.62f, h * 0.14f, w * 0.87f, h * 0.44f)
        paint.shader = LinearGradient(0f, winRect.top, 0f, winRect.bottom, winTopColor, winBotColor, Shader.TileMode.CLAMP)
        canvas.drawRect(winRect, paint)
        paint.shader = null
        if (mood == "night") {
            paint.color = Color.parseColor("#FFF5CC")
            canvas.drawCircle(winRect.left + winRect.width() * 0.72f, winRect.top + winRect.height() * 0.30f, min(w, h) * 0.025f, paint)
        } else if (mood == "rain") {
            paint.color = Color.argb(140, 220, 238, 255)
            paint.strokeWidth = 2f
            for (r in 0..7) {
                val rx = winRect.left + 12f + r * (winRect.width() / 8.5f)
                canvas.drawLine(rx, winRect.top + 8f + (r % 2) * 18f, rx - 6f, winRect.top + 32f + (r % 2) * 18f, paint)
            }
        }
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6E4B37")
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        canvas.drawRect(winRect, framePaint)
        canvas.drawLine(winRect.centerX(), winRect.top, winRect.centerX(), winRect.bottom, framePaint)
        canvas.drawLine(winRect.left, winRect.centerY(), winRect.right, winRect.centerY(), framePaint)
        // Soft side curtains
        paint.color = if (isOffice) Color.parseColor("#90A4AE") else Color.parseColor("#C97B63")
        canvas.drawRoundRect(RectF(winRect.left - w * 0.022f, winRect.top - 6f, winRect.left + w * 0.018f, winRect.bottom + 14f), 6f, 6f, paint)
        canvas.drawRoundRect(RectF(winRect.right - w * 0.018f, winRect.top - 6f, winRect.right + w * 0.022f, winRect.bottom + 14f), 6f, 6f, paint)

        // Framed landscape artwork (replaces blank solid red box!)
        val artRect = RectF(w * 0.14f, h * 0.16f, w * 0.40f, h * 0.37f)
        paint.color = if (isOffice) Color.WHITE else Color.parseColor("#9AD0EC")
        canvas.drawRoundRect(artRect, 8f, 8f, paint)
        if (isOffice) {
            paint.color = Color.parseColor("#4A6572")
            for (l in 0..3) {
                val ly = artRect.top + artRect.height() * (0.24f + l * 0.18f)
                canvas.drawRect(artRect.left + 14f, ly, artRect.right - (if (l == 3) 48f else 20f), ly + 5f, paint)
            }
        } else {
            // Simple peaceful village hills inside frame
            paint.color = Color.parseColor("#FFE28A")
            canvas.drawCircle(artRect.left + artRect.width() * 0.72f, artRect.top + artRect.height() * 0.32f, artRect.height() * 0.14f, paint)
            paint.color = Color.parseColor("#4E9F68")
            val hill = Path().apply {
                moveTo(artRect.left, artRect.bottom)
                lineTo(artRect.left + artRect.width() * 0.36f, artRect.top + artRect.height() * 0.48f)
                lineTo(artRect.left + artRect.width() * 0.72f, artRect.top + artRect.height() * 0.68f)
                lineTo(artRect.right, artRect.top + artRect.height() * 0.52f)
                lineTo(artRect.right, artRect.bottom)
                close()
            }
            canvas.drawPath(hill, paint)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = Color.parseColor("#5C4332")
        canvas.drawRoundRect(artRect, 8f, 8f, paint)
        paint.style = Paint.Style.FILL

        // Decorative wall shelf & tiny indoor books
        val shelfY = h * 0.52f
        paint.color = Color.parseColor("#6E4B37")
        canvas.drawRect(w * 0.12f, shelfY, w * 0.36f, shelfY + 6f, paint)
        paint.color = Color.parseColor("#D95D5D"); canvas.drawRect(w * 0.15f, shelfY - 22f, w * 0.18f, shelfY, paint)
        paint.color = Color.parseColor("#3D7EB8"); canvas.drawRect(w * 0.185f, shelfY - 28f, w * 0.215f, shelfY, paint)
        paint.color = Color.parseColor("#4E9F68"); canvas.drawRect(w * 0.22f, shelfY - 19f, w * 0.25f, shelfY, paint)
    }

    private fun drawCloud(canvas: Canvas, cx: Float, cy: Float, r: Float, paint: Paint) {
        canvas.drawCircle(cx, cy, r, paint)
        canvas.drawCircle(cx + r * 0.85f, cy - r * 0.2f, r * 0.85f, paint)
        canvas.drawCircle(cx + r * 1.65f, cy + r * 0.05f, r * 0.72f, paint)
    }

    private fun drawMountainRange(canvas: Canvas, w: Float, baseY: Float, peakH: Float, paint: Paint) {
        val p = Path().apply {
            moveTo(0f, baseY + 24f)
            lineTo(w * 0.22f, baseY - peakH * 0.78f)
            lineTo(w * 0.48f, baseY - peakH * 0.25f)
            lineTo(w * 0.74f, baseY - peakH)
            lineTo(w, baseY - peakH * 0.35f)
            lineTo(w, baseY + 24f)
            close()
        }
        canvas.drawPath(p, paint)
    }

    private fun drawTriangle(canvas: Canvas, cx: Float, topY: Float, width: Float, height: Float, paint: Paint) {
        val p = Path().apply {
            moveTo(cx, topY)
            lineTo(cx - width / 2f, topY + height)
            lineTo(cx + width / 2f, topY + height)
            close()
        }
        canvas.drawPath(p, paint)
    }

    private fun drawTree(canvas: Canvas, x: Float, baseY: Float, h: Float, trunkColor: Int, leafColor: Int, paint: Paint) {
        paint.color = trunkColor
        canvas.drawRect(x - h * 0.07f, baseY - h * 0.48f, x + h * 0.07f, baseY, paint)
        paint.color = leafColor
        canvas.drawCircle(x, baseY - h * 0.62f, h * 0.28f, paint)
        canvas.drawCircle(x - h * 0.16f, baseY - h * 0.50f, h * 0.20f, paint)
        canvas.drawCircle(x + h * 0.16f, baseY - h * 0.50f, h * 0.20f, paint)
    }

    private fun drawPalmTree(canvas: Canvas, x: Float, baseY: Float, h: Float, paint: Paint) {
        paint.color = Color.parseColor("#8D6E63")
        canvas.drawRect(x - 8f, baseY - h, x + 8f, baseY, paint)
        paint.color = Color.parseColor("#2E8B57")
        for (angle in listOf(-40f, -15f, 15f, 40f, 140f, 165f)) {
            canvas.save()
            canvas.translate(x, baseY - h)
            canvas.rotate(angle)
            canvas.drawOval(RectF(0f, -10f, h * 0.45f, 10f), paint)
            canvas.restore()
        }
    }

    private fun drawAwning(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int, paint: Paint) {
        paint.color = Color.parseColor("#D5C4A1")
        canvas.drawRect(x, y + h * 0.35f, x + w, y + h * 1.4f, paint)
        paint.color = color
        canvas.drawRoundRect(RectF(x - 6f, y, x + w + 6f, y + h * 0.42f), 8f, 8f, paint)
    }

    private fun drawForegroundCake(canvas: Canvas, w: Float, h: Float, isIndoor: Boolean, t: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val unit = min(w, h) * 0.08f
        val px = w * 0.50f
        val py = if (isIndoor) h * 0.785f else h * 0.755f
        drawCakeAt(canvas, px, py, unit * 1.08f, t, paint)
    }

    private fun drawCakeAt(canvas: Canvas, px: Float, py: Float, unit: Float, t: Float, paint: Paint) {
        // Table cloth & wooden legs
        paint.color = Color.parseColor("#5C3A21")
        canvas.drawRect(px - unit * 0.92f, py - unit * 0.10f, px - unit * 0.74f, py + unit * 0.34f, paint)
        canvas.drawRect(px + unit * 0.74f, py - unit * 0.10f, px + unit * 0.92f, py + unit * 0.34f, paint)
        paint.color = Color.parseColor("#FFF8F0")
        canvas.drawRoundRect(RectF(px - unit * 1.12f, py - unit * 0.28f, px + unit * 1.12f, py + unit * 0.02f), 8f, 8f, paint)
        paint.color = Color.parseColor("#FF8FAB")
        canvas.drawRect(px - unit * 1.12f, py - unit * 0.06f, px + unit * 1.12f, py + unit * 0.02f, paint)
        // Cake plate + 2 frosted tiers
        paint.color = Color.WHITE
        canvas.drawOval(RectF(px - unit * 0.80f, py - unit * 0.38f, px + unit * 0.80f, py - unit * 0.20f), paint)
        paint.color = Color.parseColor("#FF8FAB")
        canvas.drawRoundRect(RectF(px - unit * 0.62f, py - unit * 0.78f, px + unit * 0.62f, py - unit * 0.28f), 8f, 8f, paint)
        paint.color = Color.parseColor("#FFF0F3")
        canvas.drawRoundRect(RectF(px - unit * 0.64f, py - unit * 0.80f, px + unit * 0.64f, py - unit * 0.60f), 8f, 8f, paint)
        paint.color = Color.parseColor("#FFD166")
        canvas.drawRoundRect(RectF(px - unit * 0.44f, py - unit * 1.12f, px + unit * 0.44f, py - unit * 0.74f), 8f, 8f, paint)
        // 3 flickering birthday candles
        val candleColors = intArrayOf(Color.parseColor("#4D96FF"), Color.parseColor("#FF5E7E"), Color.parseColor("#6BCB77"))
        listOf(-0.22f, 0f, 0.22f).forEachIndexed { ci, dx ->
            val cx = px + unit * dx
            paint.color = candleColors[ci]
            canvas.drawRect(cx - unit * 0.05f, py - unit * 1.40f, cx + unit * 0.05f, py - unit * 1.10f, paint)
            val sway = sin(t * 9f + ci * 2f) * unit * 0.03f
            paint.color = Color.parseColor("#FFA500")
            canvas.drawOval(RectF(cx - unit * 0.08f + sway, py - unit * 1.64f, cx + unit * 0.08f + sway, py - unit * 1.38f), paint)
            paint.color = Color.parseColor("#FFF59D")
            canvas.drawCircle(cx + sway * 0.5f, py - unit * 1.48f, unit * 0.048f, paint)
        }
    }

    private fun drawProps(canvas: Canvas, w: Float, h: Float, props: List<String>, isIndoor: Boolean, t: Float = 0f) {
        if (props.isEmpty()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val unit = min(w, h) * 0.08f
        val hasParty = props.contains("cake") || props.contains("balloon")
        if (hasParty) {
            val confettiColors = intArrayOf(
                Color.parseColor("#FF5E7E"),
                Color.parseColor("#FFD93D"),
                Color.parseColor("#6BCB77"),
                Color.parseColor("#4D96FF"),
                Color.parseColor("#C77DFF")
            )
            for (i in 0..17) {
                val cx = ((i * 97f + sin(t * 2.2f + i) * 18f) % w + w) % w
                val cy = ((i * 63f + t * 58f) % (h * 0.72f))
                paint.color = confettiColors[i % confettiColors.size]
                canvas.save()
                canvas.translate(cx, cy)
                canvas.rotate((t * 110f + i * 35f) % 360f)
                canvas.drawRect(-4f, -7f, 4f, 7f, paint)
                canvas.restore()
            }
        }
        props.distinct().take(6).forEachIndexed { idx, prop ->
            val rawFrac = when {
                prop == "gift" -> 0.14f
                prop == "balloon" -> 0.86f
                prop == "door_mystery" -> 0.50f
                idx % 6 == 0 -> 0.16f
                idx % 6 == 1 -> 0.84f
                idx % 6 == 2 -> 0.25f
                idx % 6 == 3 -> 0.75f
                idx % 6 == 4 -> 0.16f
                else -> 0.84f
            }
            val frac = rawFrac.coerceIn(0.14f, 0.86f)
            val px = w * frac
            val py = if (isIndoor) h * 0.76f else h * 0.70f
            when (prop) {
                "table" -> {
                    paint.color = Color.parseColor("#7C4D33")
                    canvas.drawRoundRect(RectF(px - unit * 1.1f, py - unit * 0.72f, px + unit * 1.1f, py - unit * 0.54f), 6f, 6f, paint)
                    canvas.drawRect(px - unit * 0.92f, py - unit * 0.54f, px - unit * 0.78f, py + unit * 0.08f, paint)
                    canvas.drawRect(px + unit * 0.78f, py - unit * 0.54f, px + unit * 0.92f, py + unit * 0.08f, paint)
                }
                "cake" -> {
                    drawCakeAt(canvas, px, py, unit, t, paint)
                }
                "balloon" -> {
                    val bColors = intArrayOf(Color.parseColor("#FF5E7E"), Color.parseColor("#4D96FF"), Color.parseColor("#FFD93D"))
                    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(160, 120, 120, 140)
                        strokeWidth = 2f
                    }
                    listOf(-0.42f, 0f, 0.42f).forEachIndexed { bi, dx ->
                        val sway = sin(t * 2.4f + bi * 1.4f) * unit * 0.08f
                        val bx = px + unit * dx + sway
                        val by = py - unit * (2.6f + (if (bi == 1) 0.45f else 0f))
                        canvas.drawLine(bx, by + unit * 0.38f, px + unit * dx * 0.4f, py - unit * 0.6f, linePaint)
                        paint.color = bColors[bi]
                        canvas.drawOval(RectF(bx - unit * 0.28f, by - unit * 0.38f, bx + unit * 0.28f, by + unit * 0.36f), paint)
                        paint.color = Color.argb(90, 255, 255, 255)
                        canvas.drawCircle(bx - unit * 0.08f, by - unit * 0.14f, unit * 0.08f, paint)
                    }
                }
                "gift" -> {
                    paint.color = Color.parseColor("#9B5DE5")
                    canvas.drawRoundRect(RectF(px - unit * 0.45f, py - unit * 0.65f, px + unit * 0.45f, py), 6f, 6f, paint)
                    paint.color = Color.parseColor("#FEE440")
                    canvas.drawRect(px - unit * 0.08f, py - unit * 0.65f, px + unit * 0.08f, py, paint)
                    canvas.drawRect(px - unit * 0.45f, py - unit * 0.38f, px + unit * 0.45f, py - unit * 0.24f, paint)
                    canvas.drawCircle(px - unit * 0.12f, py - unit * 0.72f, unit * 0.12f, paint)
                    canvas.drawCircle(px + unit * 0.12f, py - unit * 0.72f, unit * 0.12f, paint)
                }
                "football" -> {
                    val bounce = abs(sin(t * 4.5f)) * unit * 0.35f
                    paint.color = Color.WHITE
                    canvas.drawCircle(px, py - unit * 0.32f - bounce, unit * 0.32f, paint)
                    paint.color = Color.parseColor("#222222")
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 3f
                    canvas.drawCircle(px, py - unit * 0.32f - bounce, unit * 0.32f, paint)
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(px, py - unit * 0.32f - bounce, unit * 0.11f, paint)
                }
                "chair" -> {
                    paint.color = Color.parseColor("#8D5B4C")
                    canvas.drawRect(px - unit * 0.4f, py - unit * 0.6f, px + unit * 0.4f, py - unit * 0.45f, paint)
                    canvas.drawRect(px - unit * 0.35f, py - unit * 0.45f, px - unit * 0.22f, py, paint)
                    canvas.drawRect(px + unit * 0.22f, py - unit * 0.45f, px + unit * 0.35f, py, paint)
                }
                "plant" -> {
                    paint.color = Color.parseColor("#C26A4A")
                    canvas.drawRect(px - unit * 0.25f, py - unit * 0.35f, px + unit * 0.25f, py, paint)
                    paint.color = Color.parseColor("#2E8B57")
                    canvas.drawCircle(px, py - unit * 0.55f, unit * 0.30f, paint)
                }
                "boat", "rickshaw" -> {
                    CharacterMotionAndPropRenderer.drawAnimatedStandaloneProp(canvas, prop, px, py, unit, t, paint)
                }
                "mosque" -> {
                    paint.color = Color.WHITE
                    canvas.drawRect(px - unit * 0.7f, py - unit * 1.1f, px + unit * 0.7f, py, paint)
                    paint.color = Color.parseColor("#16A085")
                    canvas.drawArc(RectF(px - unit * 0.55f, py - unit * 1.65f, px + unit * 0.55f, py - unit * 0.6f), 180f, 180f, true, paint)
                }
                "door_mystery", "key_glow", "book_magic", "telescope", "lantern", "compass" -> {
                    AdvancedStoryRenderer.drawStoryProp(canvas, prop, px, py, unit, t, paint)
                }
                else -> {
                    // Clean stylized label pill for secondary props (cow, goat, tea stall, etc.)
                    paint.color = Color.argb(210, 255, 250, 240)
                    val emoji = when (prop) {
                        "cow" -> "🐄"
                        "goat" -> "🐐"
                        "hen" -> "🐓"
                        "tea" -> "🍵"
                        "well" -> "🪣"
                        "tube" -> "💧"
                        else -> "✨"
                    }
                    paint.textSize = unit * 0.95f
                    paint.textAlign = Paint.Align.CENTER
                    canvas.drawText(emoji, px, py - 4f, paint)
                }
            }
        }
    }

    private fun drawCharacter(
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
        visualStyle: String,
        mouthOpenness: Float = -1f,
        progress: Float = 0.5f
    ) {
        val customImg = loadBitmapCached(character.customImagePath)
        if (customImg == null && CinematicVfxRenderer.isSpecialSilhouette(character.species)) {
            CinematicVfxRenderer.drawSpecialCharacter(
                canvas = canvas,
                character = character,
                cx = cx,
                footY = footY,
                baseScale = baseScale,
                action = action,
                expression = expression,
                lookAtSign = lookAtSign,
                isSpeaking = isSpeaking,
                t = t,
                mouthOpenness = mouthOpenness
            )
            return
        }
        // Full animated moving vehicles (all 14 classes except bicycle handled below)
        if (action in setOf("drive_car", "ride_boat", "ride_rickshaw") || action in ExtendedVehicleRenderer.extendedVehicleActions) {
            CharacterMotionAndPropRenderer.drawMovingVehicle(
                canvas = canvas,
                action = action,
                cx = cx,
                footY = footY,
                s = baseScale,
                t = t,
                flipLeft = character.faceDirection == "left",
                shirtColor = parseColor(character.shirtColorHex, Color.parseColor("#2E9B5F")),
                skinColor = parseColor(character.skinColorHex, Color.parseColor("#E0AC82")),
                hairColor = parseColor(character.hairColorHex, Color.parseColor("#222222")),
                isSpeaking = isSpeaking,
                mouthOpenness = mouthOpenness
            )
            return
        }
        val isRiding = action == "ride"
        val interactionDropY = CharacterMotionAndPropRenderer.computeBodyDropY(action, progress, t, baseScale)
        val bobY = when (action) {
            "jump" -> -abs(sin(t * 6.5f)) * 34f * baseScale
            "dance" -> -abs(sin(t * 9.5f)) * 18f * baseScale
            "laugh" -> -abs(sin(t * 14f)) * 9f * baseScale
            "run" -> -abs(sin(t * 10.5f)) * 15f * baseScale
            "walk" -> -abs(sin(t * 6.5f)) * 8f * baseScale
            "ride" -> -abs(sin(t * 12f)) * 4.5f * baseScale - 24f * baseScale
            "duck" -> 22f * baseScale
            "sit", "stand_up", "pickup", "putdown", "climb_stairs", "climb_stairs_down", "write", "read", "eat", "open_door", "close_door" -> interactionDropY
            "react" -> -abs(sin(t * 8f)) * 8f * baseScale
            else -> sin(t * 2.2f) * 2.5f * baseScale
        }
        val bodyLean = when (action) {
            "run" -> 11f + sin(t * 10.5f) * 2.5f
            "walk" -> 3.5f + sin(t * 6.5f) * 1.4f
            "climb_stairs" -> 9f
            "climb_stairs_down" -> -6f
            "pickup", "putdown" -> sin(progress.coerceIn(0f, 1f) * PI.toFloat()) * 22f
            "open_door" -> 6f * ((progress - 0.1f) / 0.5f).coerceIn(0f, 1f)
            "close_door" -> 6f * (1f - ((progress - 0.1f) / 0.5f).coerceIn(0f, 1f))
            "turn" -> sin(progress.coerceIn(0f, 1f) * PI.toFloat() * 2f) * 8f
            "look" -> sin(t * 2.6f) * 4.5f
            "write" -> 4f + sin(t * 5f) * 1.2f
            "read" -> 3f
            "ride" -> 11f + sin(t * 6f) * 1.8f
            "dance" -> sin(t * 6.5f) * 11f
            "laugh" -> -6f + sin(t * 16f) * 4f
            "duck" -> 16f
            "angry" -> sin(t * 18f) * 2.5f
            "clap" -> sin(t * 9f) * 2f
            "react" -> -4f * sin(t * 5f)
            else -> 0f
        }

        // Original stylized cartoon bicycle beneath character when action == "ride"
        if (isRiding) {
            drawCartoonBicycle(canvas, cx, footY, baseScale, t, character.faceDirection == "left")
        }

        if (customImg != null) {
            val h = 165f * baseScale
            val ratio = customImg.width.toFloat() / customImg.height.coerceAtLeast(1)
            val w = h * ratio
            canvas.save()
            canvas.translate(cx, footY + bobY)
            if (character.faceDirection == "left") canvas.scale(-1f, 1f)
            canvas.rotate(bodyLean)
            canvas.drawBitmap(customImg, null, RectF(-w / 2f, -h, w / 2f, 0f), Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            return
        }

        val skin = parseColor(character.skinColorHex, Color.parseColor("#E0AC82"))
        val hair = parseColor(character.hairColorHex, Color.parseColor("#222222"))
        val shirt = parseColor(character.shirtColorHex, Color.parseColor("#2E9B5F"))
        val pants = parseColor(character.pantsColorHex, Color.parseColor("#3B4A6B"))
        val outlineColor = if (visualStyle == "comic") Color.BLACK else Color.argb(190, 26, 25, 38)

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = outlineColor
            strokeWidth = (if (visualStyle == "comic") 3.5f else 2.2f) * baseScale.coerceAtLeast(0.7f)
        }

        val bodyW = 46f * character.bodyType * baseScale
        val s = baseScale
        val facingSign = when (character.faceDirection) {
            "left" -> -1f
            "right" -> 1f
            else -> lookAtSign
        }

        canvas.save()
        canvas.translate(cx, footY + bobY)
        canvas.rotate(bodyLean)

        // Ground shadow (skip floating shadow when sitting on bicycle)
        if (!isRiding) {
            fill.color = Color.argb(65, 0, 0, 0)
            canvas.drawOval(RectF(-bodyW * 0.72f, -6f * s, bodyW * 0.72f, 8f * s), fill)
        }

        val hipY = -52f * s
        val shoulderY = -108f * s
        val headY = -138f * s
        val headR = 25f * s

        // Articulated two-segment legs (hip -> knee -> ankle -> shoe) for real walk/run/climb/ride/sit cycles!
        val shoeRight = facingSign >= 0f
        val isSeatedPose = action == "sit" || (action == "stand_up" && progress < 0.65f)
        val useSkirt = !isRiding && !isSeatedPose && action !in setOf("run", "climb_stairs", "pickup", "putdown") &&
            (character.outfitType == "lungi" || character.outfitType == "saree" || character.outfitType == "burqa" || character.outfitType == "frock")
        if (useSkirt) {
            val legSwing = if (action == "walk") sin(t * 6.5f) * 10f * s else 0f
            fill.color = pants
            val skirtRect = RectF(-bodyW * 0.56f, hipY - 8f * s, bodyW * 0.56f, -6f * s)
            canvas.drawRoundRect(skirtRect, 14f * s, 14f * s, fill)
            canvas.drawRoundRect(skirtRect, 14f * s, 14f * s, stroke)
            fill.color = Color.parseColor("#2E2B33")
            canvas.drawOval(RectF(-bodyW * 0.44f + legSwing * 0.5f, -8f * s, -2f * s + legSwing * 0.5f, 3f * s), fill)
            canvas.drawOval(RectF(2f * s - legSwing * 0.5f, -8f * s, bodyW * 0.44f - legSwing * 0.5f, 3f * s), fill)
        } else {
            val lHipX = -bodyW * 0.24f
            val rHipX = bodyW * 0.24f
            when (action) {
                "run" -> {
                    val ph = t * 10.5f
                    val sL = sin(ph); val sR = -sL
                    val cL = max(0f, cos(ph)); val cR = max(0f, -cos(ph))
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, lHipX, hipY,
                        lHipX + sL * 15f * s + 5f * s, hipY + 23f * s - cL * 7f * s,
                        lHipX + sL * 24f * s - cL * 8f * s, -3f * s - cL * 14f * s,
                        s, pants, stroke, shoeFacingRight = shoeRight
                    )
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, rHipX, hipY,
                        rHipX + sR * 15f * s + 5f * s, hipY + 23f * s - cR * 7f * s,
                        rHipX + sR * 24f * s - cR * 8f * s, -3f * s - cR * 14f * s,
                        s, pants, stroke, shoeFacingRight = shoeRight
                    )
                }
                "walk" -> {
                    val ph = t * 6.5f
                    val sL = sin(ph); val sR = -sL
                    val liftL = max(0f, cos(ph)); val liftR = max(0f, -cos(ph))
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, lHipX, hipY,
                        lHipX + sL * 11f * s + 2f * s, hipY + 24f * s - liftL * 4f * s,
                        lHipX + sL * 17f * s, -3f * s - liftL * 9f * s,
                        s, pants, stroke, shoeFacingRight = shoeRight
                    )
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, rHipX, hipY,
                        rHipX + sR * 11f * s + 2f * s, hipY + 24f * s - liftR * 4f * s,
                        rHipX + sR * 17f * s, -3f * s - liftR * 9f * s,
                        s, pants, stroke, shoeFacingRight = shoeRight
                    )
                }
                "climb_stairs", "climb_stairs_down" -> {
                    val ph = t * 8.0f
                    val liftL = max(0f, sin(ph)); val liftR = max(0f, -sin(ph))
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, lHipX, hipY,
                        lHipX + 12f * s, hipY + 20f * s - liftL * 14f * s,
                        lHipX + 10f * s * liftL, -3f * s - liftL * 16f * s,
                        s, pants, stroke, shoeFacingRight = true
                    )
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, rHipX, hipY,
                        rHipX + 12f * s, hipY + 20f * s - liftR * 14f * s,
                        rHipX + 10f * s * liftR, -3f * s - liftR * 16f * s,
                        s, pants, stroke, shoeFacingRight = true
                    )
                }
                "ride" -> {
                    // Feet accurately follow rotating bicycle pedal crank!
                    val pAng = t * 10f
                    val crankX = -2f * s
                    val crankY = 4f * s
                    val pLx = crankX + cos(pAng) * 11f * s
                    val pLy = crankY + sin(pAng) * 11f * s
                    val pRx = crankX + cos(pAng + PI.toFloat()) * 11f * s
                    val pRy = crankY + sin(pAng + PI.toFloat()) * 11f * s
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, lHipX, hipY,
                        (lHipX + pLx) * 0.5f + 12f * s, (hipY + pLy) * 0.5f - 6f * s,
                        pLx, pLy,
                        s, pants, stroke, shoeFacingRight = shoeRight
                    )
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, rHipX, hipY,
                        (rHipX + pRx) * 0.5f + 12f * s, (hipY + pRy) * 0.5f - 6f * s,
                        pRx, pRy,
                        s, pants, stroke, shoeFacingRight = shoeRight
                    )
                }
                "sit", "stand_up" -> {
                    val bend = if (action == "sit") 1f else {
                        val rise = ((progress - 0.15f) / 0.65f).coerceIn(0f, 1f)
                        1f - rise * rise * (3f - 2f * rise)
                    }
                    val kOff = 18f * s * bend
                    val kY = hipY + 24f * s - 16f * s * bend
                    val aOff = 22f * s * bend
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, lHipX, hipY, lHipX + kOff, kY, lHipX + aOff, -3f * s,
                        s, pants, stroke, shoeFacingRight = true
                    )
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, rHipX, hipY, rHipX + kOff, kY, rHipX + aOff, -3f * s,
                        s, pants, stroke, shoeFacingRight = true
                    )
                }
                "pickup", "putdown" -> {
                    val crouch = sin(progress.coerceIn(0f, 1f) * PI.toFloat())
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, lHipX, hipY, lHipX + 12f * s * crouch, hipY + 20f * s - 6f * s * crouch, lHipX - 2f * s, -3f * s,
                        s, pants, stroke, shoeFacingRight = true
                    )
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, rHipX, hipY, rHipX + 14f * s * crouch, hipY + 20f * s - 6f * s * crouch, rHipX + 4f * s, -3f * s,
                        s, pants, stroke, shoeFacingRight = true
                    )
                }
                else -> {
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, lHipX, hipY, lHipX, hipY + 25f * s, lHipX, -3f * s,
                        s, pants, stroke, shoeFacingRight = shoeRight
                    )
                    CharacterMotionAndPropRenderer.drawArticulatedLeg(
                        canvas, rHipX, hipY, rHipX, hipY + 25f * s, rHipX, -3f * s,
                        s, pants, stroke, shoeFacingRight = shoeRight
                    )
                }
            }
        }

        // Neck connecting torso and head
        fill.color = skin
        canvas.drawRect(-6f * s, shoulderY - 12f * s, 6f * s, shoulderY + 4f * s, fill)

        // Torso / outfit
        fill.color = shirt
        val torsoBottom = if (character.outfitType == "panjabi" || character.outfitType == "burqa") -22f * s else hipY + 8f * s
        val torsoRect = RectF(-bodyW * 0.56f, shoulderY, bodyW * 0.56f, torsoBottom)
        canvas.drawRoundRect(torsoRect, 14f * s, 14f * s, fill)
        // Subtle 2.5D shoulder highlight
        val hiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(42, 255, 255, 255) }
        canvas.drawRoundRect(RectF(-bodyW * 0.44f, shoulderY + 4f * s, bodyW * 0.14f, torsoBottom - 8f * s), 10f * s, 10f * s, hiPaint)
        canvas.drawRoundRect(torsoRect, 14f * s, 14f * s, stroke)
        // Collar / neckline accent
        val collarP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(145, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 2.0f * s
        }
        canvas.drawArc(RectF(-10f * s, shoulderY - 3f * s, 10f * s, shoulderY + 9f * s), 0f, 180f, false, collarP)

        // Articulated two-segment arms (shoulder -> elbow -> hand) + active handheld props!
        val lShX = -bodyW * 0.52f
        val rShX = bodyW * 0.52f
        val shY = shoulderY + 10f * s
        var activeHandX = rShX + 12f * s
        var activeHandY = shY + 26f * s
        when (action) {
            "write" -> {
                // Teacher writes smoothly on chalkboard with rhythmic sweeping strokes
                val strokeWave = sin(t * 11f) * 14f * s
                val lineStep = ((progress * 4f).toInt().coerceIn(0, 3)) * 11f * s
                activeHandX = rShX + 28f * s + strokeWave + (progress * 18f * s % 18f * s)
                activeHandY = shoulderY - 62f * s + lineStep
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, lShX, shY, lShX - 8f * s, shY + 18f * s, lShX - 4f * s, shY + 34f * s, s, shirt, skin, stroke)
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, rShX, shY, rShX + 18f * s, shY - 6f * s, activeHandX, activeHandY, s, shirt, skin, stroke)
            }
            "read" -> {
                activeHandX = 2f * s
                activeHandY = shY + 22f * s
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, lShX, shY, lShX - 2f * s, shY + 20f * s, activeHandX - 18f * s, activeHandY, s, shirt, skin, stroke)
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, rShX, shY, rShX + 2f * s, shY + 20f * s, activeHandX + 18f * s, activeHandY, s, shirt, skin, stroke)
            }
            "open_door", "close_door" -> {
                val rawReach = ((progress - 0.05f) / 0.5f).coerceIn(0f, 1f)
                val reach = if (action == "close_door") 1f - rawReach else rawReach
                activeHandX = rShX + 18f * s + reach * 28f * s
                activeHandY = shY + 14f * s - reach * 8f * s
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, lShX, shY, lShX - 8f * s, shY + 18f * s, lShX - 6f * s, shY + 34f * s, s, shirt, skin, stroke)
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, rShX, shY, rShX + 14f * s + reach * 12f * s, shY + 10f * s, activeHandX, activeHandY, s, shirt, skin, stroke)
            }
            "pickup", "putdown" -> {
                val lift = if (action == "pickup") ((progress - 0.35f) / 0.45f).coerceIn(0f, 1f) else 1f - ((progress - 0.25f) / 0.45f).coerceIn(0f, 1f)
                val targetY = shY + 48f * s - lift * 32f * s
                activeHandX = rShX + 12f * s
                activeHandY = targetY
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, lShX, shY, lShX + 10f * s, shY + 24f * s - lift * 8f * s, rShX - 4f * s, targetY, s, shirt, skin, stroke)
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, rShX, shY, rShX + 18f * s, shY + 22f * s - lift * 8f * s, activeHandX, activeHandY, s, shirt, skin, stroke)
            }
            "eat" -> {
                val scoop = (sin(t * 5.2f) * 0.5f + 0.5f)
                activeHandX = bodyW * 0.34f - scoop * 20f * s
                activeHandY = shY + 22f * s - scoop * 34f * s
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, lShX, shY, lShX + 4f * s, shY + 20f * s, bodyW * 0.24f, shoulderY + 32f * s, s, shirt, skin, stroke)
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, rShX, shY, rShX + 14f * s, shY + 12f * s, activeHandX, activeHandY, s, shirt, skin, stroke)
            }
            "hold_lantern" -> {
                activeHandX = rShX + 22f * s
                activeHandY = shY + 6f * s + sin(t * 3.4f) * 3f * s
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, lShX, shY, lShX - 6f * s, shY + 20f * s, lShX - 4f * s, shY + 36f * s, s, shirt, skin, stroke)
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, rShX, shY, rShX + 14f * s, shY + 10f * s, activeHandX, activeHandY, s, shirt, skin, stroke)
            }
            "hold_umbrella" -> {
                activeHandX = rShX + 8f * s
                activeHandY = shY - 2f * s
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, lShX, shY, lShX - 6f * s, shY + 18f * s, lShX - 4f * s, shY + 34f * s, s, shirt, skin, stroke)
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, rShX, shY, rShX + 14f * s, shY + 8f * s, activeHandX, activeHandY, s, shirt, skin, stroke)
            }
            "ride" -> {
                // Both hands forward gripping bicycle handlebars
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, lShX, shY, lShX + 12f * s, shY + 12f * s, 26f * s, shY + 20f * s, s, shirt, skin, stroke)
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, rShX, shY, rShX + 16f * s, shY + 10f * s, 32f * s, shY + 20f * s, s, shirt, skin, stroke)
            }
            "walk", "run", "climb_stairs", "climb_stairs_down" -> {
                val freq = if (action == "run") 10.5f else if (action in setOf("climb_stairs", "climb_stairs_down")) 8.0f else 6.5f
                val amp = if (action == "run") 20f * s else 14f * s
                val sw = sin(t * freq) * amp
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, lShX, shY, lShX - sw * 0.6f - 4f * s, shY + 18f * s, lShX - sw, shY + 34f * s - abs(sw) * 0.25f, s, shirt, skin, stroke)
                CharacterMotionAndPropRenderer.drawArticulatedArm(canvas, rShX, shY, rShX + sw * 0.6f + 4f * s, shY + 18f * s, rShX + sw, shY + 34f * s - abs(sw) * 0.25f, s, shirt, skin, stroke)
            }
            else -> {
                val armAngle = when (action) {
                    "wave" -> -115f + sin(t * 10f) * 28f
                    "dance" -> -95f + sin(t * 9.5f) * 48f
                    "laugh" -> -35f + sin(t * 14f) * 14f
                    "point" -> -80f
                    "clap" -> -65f + sin(t * 10f) * 20f
                    "duck" -> -105f
                    "jump" -> -125f
                    "react" -> -95f + sin(t * 8f) * 14f
                    else -> if (isSpeaking) -16f + sin(t * 7f) * 12f else 6f
                }
                drawArm(canvas, lShX, shY, if (action == "wave") 8f else if (action == "dance") 95f + sin(t * 9.5f) * 48f else -armAngle * 0.4f, s, shirt, skin, stroke)
                drawArm(canvas, rShX, shY, armAngle, s, shirt, skin, stroke)
            }
        }
        // Attach active interactive hand prop directly to moving hand coordinates!
        if (action in setOf("read", "eat", "hold_lantern", "hold_umbrella", "write")) {
            CharacterMotionAndPropRenderer.drawActionHandProp(
                canvas = canvas,
                action = action,
                handX = activeHandX,
                handY = activeHandY,
                headY = headY,
                headR = headR,
                bodyW = bodyW,
                shoulderY = shoulderY,
                s = s,
                t = t,
                stroke = stroke
            )
        }

        // Animal ears if species == animal
        if (character.species == "animal") {
            fill.color = skin
            canvas.drawOval(RectF(-headR * 0.9f, headY - headR * 1.65f, -headR * 0.35f, headY - headR * 0.7f), fill)
            canvas.drawOval(RectF(headR * 0.35f, headY - headR * 1.65f, headR * 0.9f, headY - headR * 0.7f), fill)
        }

        // Head / Burqa hood (animated face turn/gaze shift for 'turn' and 'look'!)
        val faceShiftX = when (action) {
            "turn" -> sin(progress.coerceIn(0f, 1f) * PI.toFloat() * 2f) * headR * 0.42f
            "look" -> sin(t * 2.4f) * headR * 0.34f
            else -> facingSign * headR * 0.22f
        }
        if (character.outfitType == "burqa") {
            fill.color = shirt
            canvas.drawCircle(0f, headY, headR * 1.16f, fill)
            canvas.drawCircle(0f, headY, headR * 1.16f, stroke)
            fill.color = skin
            canvas.drawOval(
                RectF(
                    faceShiftX - headR * 0.68f,
                    headY - headR * 0.58f,
                    faceShiftX + headR * 0.68f,
                    headY + headR * 0.66f
                ),
                fill
            )
        } else {
            fill.color = skin
            canvas.drawCircle(0f, headY, headR, fill)
            canvas.drawCircle(0f, headY, headR, stroke)
            drawHair(canvas, character.hairStyle, hair, headY, headR, s, fill, stroke)
        }

        // Expressive eyebrows
        val browY = headY - headR * 0.34f
        val browPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hair
            style = Paint.Style.STROKE
            strokeWidth = 2.4f * s
            strokeCap = Paint.Cap.ROUND
        }
        when (expression) {
            "angry" -> {
                canvas.drawLine(faceShiftX - headR * 0.44f, browY - 3f * s, faceShiftX - headR * 0.10f, browY + 3f * s, browPaint)
                canvas.drawLine(faceShiftX + headR * 0.10f, browY + 3f * s, faceShiftX + headR * 0.44f, browY - 3f * s, browPaint)
            }
            "serious" -> {
                // Calm, focused slightly lowered brows (distinct from angry V-brows!)
                canvas.drawLine(faceShiftX - headR * 0.43f, browY + 0.5f * s, faceShiftX - headR * 0.11f, browY + 1.5f * s, browPaint)
                canvas.drawLine(faceShiftX + headR * 0.11f, browY + 1.5f * s, faceShiftX + headR * 0.43f, browY + 0.5f * s, browPaint)
            }
            "surprise", "scared", "excited" -> {
                canvas.drawLine(faceShiftX - headR * 0.44f, browY - 5f * s, faceShiftX - headR * 0.10f, browY - 7f * s, browPaint)
                canvas.drawLine(faceShiftX + headR * 0.10f, browY - 7f * s, faceShiftX + headR * 0.44f, browY - 5f * s, browPaint)
            }
            "sad", "emotional" -> {
                canvas.drawLine(faceShiftX - headR * 0.44f, browY + 2f * s, faceShiftX - headR * 0.10f, browY - 4f * s, browPaint)
                canvas.drawLine(faceShiftX + headR * 0.10f, browY - 4f * s, faceShiftX + headR * 0.44f, browY + 2f * s, browPaint)
            }
            "confused" -> {
                canvas.drawLine(faceShiftX - headR * 0.44f, browY - 5f * s, faceShiftX - headR * 0.10f, browY - 2f * s, browPaint)
                canvas.drawLine(faceShiftX + headR * 0.10f, browY + 1f * s, faceShiftX + headR * 0.44f, browY + 1f * s, browPaint)
            }
            else -> {
                canvas.drawLine(faceShiftX - headR * 0.42f, browY, faceShiftX - headR * 0.12f, browY - 1f * s, browPaint)
                canvas.drawLine(faceShiftX + headR * 0.12f, browY - 1f * s, faceShiftX + headR * 0.42f, browY, browPaint)
            }
        }

        // Eyes & Blink (closed happy ^^ arcs when laughing!)
        val blink = ((t % 3.8f) > 3.65f)
        fill.color = Color.parseColor("#1D1D24")
        val eyeY = headY - headR * 0.10f
        if (action == "laugh") {
            canvas.drawArc(RectF(faceShiftX - headR * 0.40f, eyeY - 4f * s, faceShiftX - headR * 0.10f, eyeY + 6f * s), 190f, 160f, false, stroke)
            canvas.drawArc(RectF(faceShiftX + headR * 0.10f, eyeY - 4f * s, faceShiftX + headR * 0.40f, eyeY + 6f * s), 190f, 160f, false, stroke)
        } else if (blink) {
            canvas.drawLine(faceShiftX - headR * 0.36f, eyeY, faceShiftX - headR * 0.12f, eyeY, stroke)
            canvas.drawLine(faceShiftX + headR * 0.12f, eyeY, faceShiftX + headR * 0.36f, eyeY, stroke)
        } else {
            val eyeR = when (expression) {
                "surprise", "scared", "excited" -> 4.9f * s
                "funny" -> 4.0f * s
                "serious" -> 2.9f * s
                else -> 3.4f * s
            }
            canvas.drawCircle(faceShiftX - headR * 0.28f, eyeY, eyeR, fill)
            canvas.drawCircle(faceShiftX + headR * 0.28f, eyeY, eyeR, fill)
            // Eye catchlight sparkle for lively acting
            fill.color = Color.WHITE
            canvas.drawCircle(faceShiftX - headR * 0.28f + 1.1f * s, eyeY - 1.1f * s, eyeR * 0.3f, fill)
            canvas.drawCircle(faceShiftX + headR * 0.28f + 1.1f * s, eyeY - 1.1f * s, eyeR * 0.3f, fill)
        }

        // Sweat drop cue for scared / nervous reaction
        if (expression == "scared" || expression == "confused") {
            fill.color = Color.parseColor("#74B9FF")
            val dropX = faceShiftX + headR * 0.72f
            val dropY = headY - headR * 0.25f + (t * 14f) % (10f * s)
            canvas.drawOval(RectF(dropX - 3f * s, dropY - 5f * s, dropX + 3f * s, dropY + 5f * s), fill)
        }
        // Tears cue for crying / emotional
        if (expression == "crying" || expression == "emotional") {
            fill.color = Color.parseColor("#5EC8FF")
            val tearOff = (t * 22f) % (12f * s)
            canvas.drawOval(RectF(faceShiftX - headR * 0.34f, eyeY + 4f * s + tearOff, faceShiftX - headR * 0.22f, eyeY + 11f * s + tearOff), fill)
            if (expression == "crying") {
                canvas.drawOval(RectF(faceShiftX + headR * 0.22f, eyeY + 6f * s + tearOff * 0.8f, faceShiftX + headR * 0.34f, eyeY + 13f * s + tearOff * 0.8f), fill)
            }
        }
        // Subtle blush for happy / excited / funny
        if (expression == "happy" || expression == "excited" || expression == "funny") {
            fill.color = Color.argb(90, 255, 118, 138)
            canvas.drawOval(RectF(faceShiftX - headR * 0.60f, eyeY + 5f * s, faceShiftX - headR * 0.28f, eyeY + 11f * s), fill)
            canvas.drawOval(RectF(faceShiftX + headR * 0.28f, eyeY + 5f * s, faceShiftX + headR * 0.60f, eyeY + 11f * s), fill)
        }

        // Accessories: glasses, mustache, beard
        if (character.hasGlasses) {
            val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#222222")
                style = Paint.Style.STROKE
                strokeWidth = 2.0f * s
            }
            canvas.drawCircle(faceShiftX - headR * 0.28f, eyeY, 7.2f * s, gp)
            canvas.drawCircle(faceShiftX + headR * 0.28f, eyeY, 7.2f * s, gp)
            canvas.drawLine(faceShiftX - headR * 0.28f + 7f * s, eyeY, faceShiftX + headR * 0.28f - 7f * s, eyeY, gp)
        }
        if (character.hasMustache) {
            fill.color = hair
            canvas.drawOval(RectF(faceShiftX - 10f * s, headY + 3f * s, faceShiftX + 10f * s, headY + 9f * s), fill)
        }
        if (character.hasBeard) {
            fill.color = hair
            canvas.drawArc(RectF(faceShiftX - 15f * s, headY + 4f * s, faceShiftX + 15f * s, headY + 26f * s), 0f, 180f, true, fill)
        }

        // Real waveform/amplitude lip-sync when audio clip envelope is available;
        // falls back cleanly to speaking cadence when no audio file is attached yet.
        val mouthY = headY + headR * 0.42f
        val shouldOpenMouth = if (mouthOpenness >= 0f) {
            isSpeaking && mouthOpenness > 0.05f
        } else {
            isSpeaking && sin(t * 16f) > -0.1f
        }
        if (action == "laugh" && !shouldOpenMouth) {
            fill.color = Color.parseColor("#9B2226")
            val lh = (7f + abs(sin(t * 14f)) * 4f) * s
            canvas.drawArc(RectF(faceShiftX - 10f * s, mouthY - lh * 0.45f, faceShiftX + 10f * s, mouthY + lh), 0f, 180f, true, fill)
        } else if (shouldOpenMouth) {
            fill.color = Color.parseColor("#9B2226")
            val openH = if (mouthOpenness >= 0f) {
                (2.2f + mouthOpenness.coerceIn(0f, 1f) * 9.5f) * s
            } else {
                (4f + abs(sin(t * 16f)) * 5.8f) * s
            }
            val openW = if (mouthOpenness >= 0f) {
                (5.2f + mouthOpenness.coerceIn(0f, 1f) * 3.2f) * s
            } else {
                7f * s
            }
            canvas.drawOval(RectF(faceShiftX - openW, mouthY - openH * 0.5f, faceShiftX + openW, mouthY + openH * 0.5f), fill)
        } else {
            val mp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#5C2A2A")
                style = Paint.Style.STROKE
                strokeWidth = 2.2f * s
                strokeCap = Paint.Cap.ROUND
            }
            when (expression) {
                "happy", "excited", "funny", "laughing" -> canvas.drawArc(RectF(faceShiftX - 9f * s, mouthY - 6f * s, faceShiftX + 9f * s, mouthY + 6f * s), 10f, 160f, false, mp)
                "sad", "angry", "emotional", "crying" -> canvas.drawArc(RectF(faceShiftX - 9f * s, mouthY - 1f * s, faceShiftX + 9f * s, mouthY + 9f * s), 190f, 160f, false, mp)
                "surprise", "scared", "fear", "shouting" -> canvas.drawCircle(faceShiftX, mouthY, 4.6f * s, mp)
                "confused", "nervous" -> canvas.drawLine(faceShiftX - 7f * s, mouthY + 2f * s, faceShiftX + 7f * s, mouthY - 2f * s, mp)
                else -> canvas.drawLine(faceShiftX - 7f * s, mouthY, faceShiftX + 7f * s, mouthY, mp)
            }
        }

        // Hand item
        if (character.handItem != "none" && !isRiding) {
            if (character.handItem == "umbrella") {
                // Crisp vector open umbrella held overhead (protects character cleanly in rain)
                val shaftX = bodyW * 0.62f
                val canopyTopY = headY - headR * 2.25f
                val canopyBaseY = headY - headR * 1.15f
                val canopyHalfW = headR * 2.15f
                val umbStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#3E2723")
                    style = Paint.Style.STROKE
                    strokeWidth = 3.2f * s
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawLine(shaftX, shoulderY + 26f * s, shaftX, canopyTopY + 6f * s, umbStroke)
                canvas.drawArc(
                    RectF(shaftX - 10f * s, shoulderY + 20f * s, shaftX, shoulderY + 34f * s),
                    0f, 180f, false, umbStroke
                )
                val canopyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#7E57C2")
                    style = Paint.Style.FILL
                }
                val domeRect = RectF(shaftX - canopyHalfW * 0.92f, canopyTopY, shaftX + canopyHalfW * 0.58f, canopyBaseY + (canopyBaseY - canopyTopY) * 0.95f)
                canvas.drawArc(domeRect, 180f, 180f, true, canopyPaint)
                canopyPaint.style = Paint.Style.STROKE
                canopyPaint.strokeWidth = 2.6f * s
                canopyPaint.color = Color.parseColor("#311B92")
                canvas.drawArc(domeRect, 180f, 180f, true, canopyPaint)
                // Center highlight rib
                val ribPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#B39DDB")
                    style = Paint.Style.STROKE
                    strokeWidth = 2f * s
                }
                canvas.drawLine(shaftX - canopyHalfW * 0.17f, canopyTopY + 4f * s, shaftX - canopyHalfW * 0.17f, canopyBaseY, ribPaint)
            } else if (character.handItem == "stick") {
                // Grounded vector wooden walking cane (never a floating detached emoji!)
                val caneX = bodyW * 0.72f
                val caneTopY = shoulderY + 34f * s
                val caneP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#6D4C41")
                    style = Paint.Style.STROKE
                    strokeWidth = 4.2f * s
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawLine(caneX, caneTopY, caneX + 2f * s, -2f * s, caneP)
                canvas.drawArc(RectF(caneX - 10f * s, caneTopY - 8f * s, caneX, caneTopY + 6f * s), 180f, 180f, false, caneP)
            } else if (character.handItem == "book") {
                val bx = bodyW * 0.62f
                val by = shoulderY + 26f * s
                val bFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2471A3") }
                canvas.drawRoundRect(RectF(bx - 8f * s, by - 10f * s, bx + 10f * s, by + 12f * s), 3f * s, 3f * s, bFill)
                bFill.color = Color.parseColor("#FDFEFE")
                canvas.drawRect(bx - 5f * s, by - 8f * s, bx + 7f * s, by + 10f * s, bFill)
                canvas.drawRoundRect(RectF(bx - 8f * s, by - 10f * s, bx + 10f * s, by + 12f * s), 3f * s, 3f * s, stroke)
            } else {
                val itemEmoji = when (character.handItem) {
                    "phone" -> "📱"
                    "bag" -> "👜"
                    else -> ""
                }
                if (itemEmoji.isNotEmpty()) {
                    fill.textSize = 20f * s
                    fill.textAlign = Paint.Align.CENTER
                    canvas.drawText(itemEmoji, bodyW * 0.72f, shoulderY + 34f * s, fill)
                }
            }
        }

        canvas.restore()
    }

    private fun drawCartoonBicycle(
        canvas: Canvas,
        cx: Float,
        footY: Float,
        s: Float,
        t: Float,
        flipLeft: Boolean
    ) {
        canvas.save()
        canvas.translate(cx, footY)
        if (flipLeft) canvas.scale(-1f, 1f)

        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(65, 0, 0, 0) }
        canvas.drawOval(RectF(-66f * s, -6f * s, 66f * s, 10f * s), shadow)

        val wheelR = 24f * s
        val rearX = -38f * s
        val frontX = 38f * s
        val wheelY = -wheelR

        val tirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#242730")
            style = Paint.Style.STROKE
            strokeWidth = 5f * s
        }
        val spokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CFD8DC")
            strokeWidth = 1.6f * s
        }
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E74C3C")
            style = Paint.Style.STROKE
            strokeWidth = 4.5f * s
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        // Spinning spoked wheels
        for (wx in listOf(rearX, frontX)) {
            canvas.drawCircle(wx, wheelY, wheelR, tirePaint)
            val rot = t * 8f
            for (k in 0..3) {
                val a = rot + k * (PI / 4f).toFloat()
                canvas.drawLine(
                    wx + cos(a) * wheelR * 0.9f, wheelY + sin(a) * wheelR * 0.9f,
                    wx - cos(a) * wheelR * 0.9f, wheelY - sin(a) * wheelR * 0.9f,
                    spokePaint
                )
            }
        }

        // Original cartoon bicycle frame
        val crankX = -2f * s
        val crankY = -20f * s
        val seatX = -14f * s
        val seatY = -52f * s
        val stemX = 28f * s
        val stemY = -58f * s
        canvas.drawLine(rearX, wheelY, crankX, crankY, framePaint)
        canvas.drawLine(rearX, wheelY, seatX, seatY, framePaint)
        canvas.drawLine(crankX, crankY, seatX, seatY, framePaint)
        canvas.drawLine(seatX, seatY, stemX, stemY, framePaint)
        canvas.drawLine(crankX, crankY, stemX, stemY, framePaint)
        canvas.drawLine(stemX, stemY, frontX, wheelY, framePaint)

        // Handlebars & seat
        framePaint.color = Color.parseColor("#2D3436")
        canvas.drawLine(stemX - 8f * s, stemY - 8f * s, stemX + 12f * s, stemY - 6f * s, framePaint)
        canvas.drawLine(seatX - 10f * s, seatY - 2f * s, seatX + 10f * s, seatY - 2f * s, framePaint)

        // Spinning pedal crank
        val pAngle = t * 10f
        canvas.drawLine(crankX, crankY, crankX + cos(pAngle) * 11f * s, crankY + sin(pAngle) * 11f * s, framePaint)
        canvas.restore()
    }

    private fun drawArm(
        canvas: Canvas,
        x: Float,
        y: Float,
        deg: Float,
        s: Float,
        sleeveColor: Int,
        skinColor: Int,
        stroke: Paint
    ) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(deg)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sleeveColor }
        val r = RectF(-6f * s, 0f, 6f * s, 36f * s)
        canvas.drawRoundRect(r, 6f * s, 6f * s, fill)
        canvas.drawRoundRect(r, 6f * s, 6f * s, stroke)
        fill.color = skinColor
        canvas.drawCircle(0f, 38f * s, 6f * s, fill)
        canvas.restore()
    }

    private fun drawHair(
        canvas: Canvas,
        style: String,
        color: Int,
        headY: Float,
        headR: Float,
        s: Float,
        fill: Paint,
        stroke: Paint
    ) {
        fill.color = color
        when (style) {
            "bald" -> Unit
            "cap" -> {
                fill.color = Color.WHITE
                canvas.drawArc(RectF(-headR * 1.02f, headY - headR * 1.15f, headR * 1.02f, headY + headR * 0.1f), 180f, 180f, true, fill)
                canvas.drawArc(RectF(-headR * 1.02f, headY - headR * 1.15f, headR * 1.02f, headY + headR * 0.1f), 180f, 180f, true, stroke)
            }
            "hijab" -> {
                fill.color = Color.parseColor("#8E44AD")
                canvas.drawArc(RectF(-headR * 1.15f, headY - headR * 1.18f, headR * 1.15f, headY + headR * 1.05f), 155f, 230f, true, fill)
            }
            "bun" -> {
                canvas.drawArc(RectF(-headR * 1.05f, headY - headR * 1.08f, headR * 1.05f, headY + headR * 0.1f), 180f, 180f, true, fill)
                canvas.drawCircle(0f, headY - headR * 1.12f, headR * 0.42f, fill)
            }
            "long" -> {
                canvas.drawArc(RectF(-headR * 1.08f, headY - headR * 1.08f, headR * 1.08f, headY + headR * 0.25f), 180f, 180f, true, fill)
                canvas.drawRect(-headR * 1.08f, headY - headR * 0.2f, -headR * 0.72f, headY + headR * 1.1f, fill)
                canvas.drawRect(headR * 0.72f, headY - headR * 0.2f, headR * 1.08f, headY + headR * 1.1f, fill)
            }
            "curly" -> {
                for (a in listOf(-0.8f, -0.4f, 0f, 0.4f, 0.8f)) {
                    canvas.drawCircle(headR * a, headY - headR * 0.85f, headR * 0.36f, fill)
                }
            }
            else -> {
                canvas.drawArc(RectF(-headR * 1.04f, headY - headR * 1.1f, headR * 1.04f, headY + headR * 0.12f), 180f, 180f, true, fill)
            }
        }
    }

    private fun drawRain(canvas: Canvas, w: Float, h: Float, t: Float) {
        val rp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(140, 210, 232, 255)
            strokeWidth = 2.2f
        }
        for (i in 0..48) {
            val rx = ((i * 73f + t * 180f) % (w + 40f)) - 20f
            val ry = ((i * 119f + t * 520f) % (h + 40f)) - 20f
            canvas.drawLine(rx, ry, rx - 8f, ry + 22f, rp)
        }
    }

    private fun drawFog(canvas: Canvas, w: Float, h: Float, t: Float) {
        val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(72, 238, 242, 246)
        }
        for (i in 0..4) {
            val fx = ((t * 16f + i * 180f) % (w + 260f)) - 130f
            val fy = h * (0.45f + i * 0.10f)
            canvas.drawOval(RectF(fx, fy, fx + w * 0.55f, fy + h * 0.16f), fp)
        }
    }

    private fun drawSnow(canvas: Canvas, w: Float, h: Float, t: Float) {
        val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 245, 250, 255)
        }
        // Subtle frosted ground sheen
        canvas.drawRect(0f, h * 0.72f, w, h, Paint().apply { color = Color.argb(65, 235, 245, 255) })
        for (i in 0..44) {
            val sway = sin(t * 1.9f + i * 0.7f) * 18f
            val sx = ((i * 89f + sway + t * 24f) % (w + 40f) + (w + 40f)) % (w + 40f) - 20f
            val sy = ((i * 67f + t * (55f + (i % 4) * 16f)) % (h + 30f)) - 15f
            val r = if (i % 5 == 0) 4.2f else if (i % 2 == 0) 2.8f else 2.0f
            canvas.drawCircle(sx, sy, r, sp)
        }
    }

    private fun drawStickers(canvas: Canvas, w: Float, h: Float, scene: CartoonScene, unitScale: Float) {
        if (scene.stickers.isEmpty()) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        scene.stickers.forEach { st ->
            p.textSize = st.size * unitScale * 0.72f
            canvas.drawText(st.emoji, st.x * w, st.y * h, p)
        }
    }

    private fun applyFilterOverlay(canvas: Canvas, w: Float, h: Float, filter: String, visualStyle: String) {
        when (filter) {
            "warm" -> canvas.drawColor(Color.argb(38, 255, 165, 65))
            "cool" -> canvas.drawColor(Color.argb(38, 70, 145, 255))
            "vintage" -> canvas.drawColor(Color.argb(56, 168, 128, 72))
            "vivid" -> canvas.drawColor(Color.argb(18, 255, 80, 140))
            "bw" -> {
                // Real grayscale desaturation applied via saveLayer ColorMatrixColorFilter in renderFrame
            }
        }
        if (visualStyle == "comic") {
            val border = Paint().apply {
                color = Color.BLACK
                style = Paint.Style.STROKE
                strokeWidth = max(6f, min(w, h) * 0.015f)
            }
            canvas.drawRect(0f, 0f, w, h, border)
        }
    }

    private fun drawCaption(
        canvas: Canvas,
        w: Float,
        h: Float,
        speakerName: String?,
        fullText: String,
        localProgress: Float,
        project: CartoonProject,
        scene: CartoonScene,
        typeface: Typeface?
    ) {
        val words = fullText.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        // Show the full readable clause/sentence (never just 1 lone word!) and highlight active spoken word
        val activeWordIdx = if (words.isNotEmpty()) {
            (words.size * localProgress.coerceIn(0f, 0.999f)).toInt().coerceIn(0, words.lastIndex)
        } else -1
        val windowSize = 10
        val winStart = if (words.size <= windowSize) 0 else (activeWordIdx / windowSize) * windowSize
        val winEnd = min(words.size, winStart + windowSize)
        val visibleWords = if (words.isNotEmpty()) words.subList(winStart, winEnd) else emptyList()
        val displayed = if (visibleWords.isNotEmpty()) visibleWords.joinToString(" ") else fullText

        val isLandscape = w > h
        val scale = min(w, h) / 420f
        val fontSize = (project.settings.captionSize * scale * (if (isLandscape) 0.72f else 0.85f)).coerceIn(min(15f, h * 0.14f).coerceAtLeast(6f), 52f)
        val capHex = scene.captionColorHex.ifBlank { project.settings.captionColorHex }
        val highlightColor = parseColor(capHex, Color.parseColor("#FFD93D"))
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = fontSize
            this.typeface = Typeface.create(typeface ?: Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(4f, 0f, 2f, Color.BLACK)
        }

        val maxBoxW = (w * 0.86f).toInt().coerceAtLeast(100)
        val prefix = if (!speakerName.isNullOrBlank()) "$speakerName: " else ""
        val label = "$prefix$displayed"
        val styled = android.text.SpannableString(label)
        if (prefix.isNotEmpty()) {
            styled.setSpan(
                android.text.style.ForegroundColorSpan(Color.parseColor("#7CE8FF")),
                0,
                prefix.length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        if (project.settings.captionWordByWord && visibleWords.isNotEmpty() && activeWordIdx in winStart until winEnd) {
            val relIdx = activeWordIdx - winStart
            var activeStart = prefix.length
            for (i in 0 until relIdx) activeStart += visibleWords[i].length + 1
            val activeEnd = (activeStart + visibleWords[relIdx].length).coerceAtMost(label.length)
            if (activeStart in 0 until activeEnd) {
                styled.setSpan(
                    android.text.style.ForegroundColorSpan(highlightColor),
                    activeStart,
                    activeEnd,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                styled.setSpan(
                    android.text.style.RelativeSizeSpan(1.08f),
                    activeStart,
                    activeEnd,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        val layout = StaticLayout.Builder.obtain(styled, 0, styled.length, tp, maxBoxW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(3)
            .build()

        // Measure tightest line width so the pill box hugs the text cleanly
        var maxLineW = 0f
        for (i in 0 until layout.lineCount) {
            maxLineW = max(maxLineW, layout.getLineWidth(i))
        }
        val padH = 18f * scale
        val padV = (if (isLandscape) 7f else 10f) * scale
        val boxW = min(maxBoxW + padH * 2f, maxLineW + padH * 2f)
        val boxH = layout.height + padV * 2f

        val baseYFrac = if (scene.captionOffsetY > 0f) {
            (scene.captionOffsetY / 640f).coerceIn(0.15f, 0.94f)
        } else {
            (project.settings.captionY / 640f).coerceIn(0.45f, 0.94f)
        }
        val topY = if (isLandscape && scene.captionOffsetY <= 0f) {
            (h - boxH - 8f * scale).coerceAtLeast(0f)
        } else {
            val maxTop = (h - boxH - 10f).coerceAtLeast(0f)
            val minTop = 14f.coerceAtMost(maxTop)
            (h * baseYFrac - boxH / 2f).coerceIn(minTop, maxTop)
        }
        val leftX = (w - boxW) / 2f

        if (project.settings.captionBox) {
            val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(195, 16, 15, 28)
            }
            canvas.drawRoundRect(RectF(leftX, topY, leftX + boxW, topY + boxH), 16f * scale, 16f * scale, boxPaint)
        }

        canvas.save()
        canvas.translate((w - maxBoxW) / 2f, topY + padV)
        layout.draw(canvas)
        canvas.restore()
    }
}
