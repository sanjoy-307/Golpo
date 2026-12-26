package com.example.engine

import com.example.domain.CharacterProfile
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp

/**
 * 12 distinct demographic character voice bands (beyond generic Male/Female/Child/Elder).
 * Combined with subtle natural vocal-tract scaling, personality, emotion, context, and a
 * deterministic per-character fingerprint so two characters of the same age/gender never
 * share an identical voice profile.
 */
enum class VoiceAgeBand(
    val id: String,
    val labelBn: String,
    val baseVoiceType: String,
    val defaultPitch: Float,
    val defaultSpeed: Float,
    val defaultToneWarmth: Float,
    val defaultResonance: Float,
    val defaultEnergy: Float,
    val defaultBreathPauseMs: Int,
    val defaultArticulation: Float
) {
    YOUNG_BOY("young_boy", "ছোট ছেলে শিশু", "child", 1.32f, 1.07f, 0.25f, 0.86f, 1.08f, 200, 0.94f),
    OLDER_BOY("older_boy", "বড় ছেলে শিশু", "child", 1.22f, 1.04f, 0.14f, 0.91f, 1.05f, 220, 1.00f),
    TEEN_BOY("teen_boy", "কিশোর ছেলে", "male", 1.05f, 1.02f, 0.02f, 0.97f, 1.04f, 240, 1.02f),
    YOUNG_MAN("young_man", "তরুণ পুরুষ", "male", 0.96f, 1.00f, -0.10f, 1.04f, 1.02f, 250, 1.04f),
    MIDDLE_AGED_MAN("middle_aged_man", "মধ্যবয়স্ক পুরুষ", "male", 0.89f, 0.96f, -0.22f, 1.12f, 0.98f, 290, 1.06f),
    ELDER_MAN("elder_man", "বৃদ্ধ পুরুষ", "elder", 0.78f, 0.86f, -0.34f, 1.18f, 0.88f, 380, 0.92f),
    YOUNG_GIRL("young_girl", "ছোট মেয়ে শিশু", "child", 1.40f, 1.08f, 0.36f, 0.82f, 1.08f, 205, 0.96f),
    OLDER_GIRL("older_girl", "বড় মেয়ে শিশু", "child", 1.30f, 1.05f, 0.26f, 0.87f, 1.04f, 225, 1.02f),
    TEEN_GIRL("teen_girl", "কিশোরী", "female", 1.21f, 1.03f, 0.18f, 0.93f, 1.02f, 245, 1.04f),
    YOUNG_WOMAN("young_woman", "তরুণী", "female", 1.15f, 1.00f, 0.12f, 0.98f, 1.00f, 255, 1.05f),
    MIDDLE_AGED_WOMAN("middle_aged_woman", "মধ্যবয়স্ক নারী", "female", 1.08f, 0.96f, -0.02f, 1.06f, 0.96f, 295, 1.06f),
    ELDER_WOMAN("elder_woman", "বৃদ্ধা", "elder", 0.96f, 0.85f, -0.18f, 1.12f, 0.86f, 395, 0.91f)
}

enum class VoiceEmotion(
    val id: String,
    val labelBn: String,
    val pitchDelta: Float,
    val speedMul: Float,
    val energyMul: Float,
    val toneDelta: Float,
    val pauseMul: Float,
    val gainScale: Float
) {
    NORMAL("normal", "স্বাভাবিক", 0.00f, 1.00f, 1.00f, 0.00f, 1.00f, 1.00f),
    HAPPY("happy", "খুশি", 0.06f, 1.06f, 1.10f, 0.16f, 0.90f, 1.04f),
    SAD("sad", "দুঃখিত", -0.07f, 0.86f, 0.82f, -0.22f, 1.32f, 0.88f),
    ANGRY("angry", "রাগান্বিত", -0.03f, 1.10f, 1.24f, 0.10f, 0.78f, 1.12f),
    FEAR("fear", "ভীত", 0.09f, 1.12f, 0.94f, 0.14f, 0.86f, 0.95f),
    SURPRISE("surprise", "অবাক", 0.11f, 1.08f, 1.14f, 0.18f, 0.88f, 1.06f),
    EXCITED("excited", "উচ্ছ্বসিত", 0.10f, 1.14f, 1.20f, 0.22f, 0.80f, 1.09f),
    NERVOUS("nervous", "নার্ভাস", 0.05f, 1.08f, 0.90f, 0.08f, 1.18f, 0.92f),
    SERIOUS("serious", "গম্ভীর", -0.05f, 0.92f, 1.02f, -0.18f, 1.15f, 1.00f),
    EMOTIONAL("emotional", "আবেগঘন", -0.04f, 0.88f, 0.92f, -0.14f, 1.28f, 0.94f),
    WHISPER("whisper", "ফিসফিস", -0.02f, 0.90f, 0.68f, -0.30f, 1.22f, 0.56f),
    SHOUTING("shouting", "চিৎকার", 0.12f, 1.06f, 1.30f, 0.24f, 0.75f, 1.18f),
    CRYING("crying", "কান্নারত", 0.04f, 0.82f, 0.86f, -0.26f, 1.42f, 0.90f),
    LAUGHING("laughing", "হাসিরত", 0.09f, 1.11f, 1.16f, 0.24f, 0.84f, 1.06f)
}

enum class VoiceContext(
    val id: String,
    val labelBn: String,
    val speedMul: Float,
    val gainScale: Float,
    val lowpassCutoffHz: Float,
    val earlyReflectionMix: Float,
    val earlyReflectionDelayMs: Int,
    val pauseMul: Float
) {
    INDOOR("indoor", "ঘরের ভেতর", 0.98f, 0.96f, 6800f, 0.14f, 22, 1.02f),
    OUTDOOR("outdoor", "বাইরে খোলা জায়গা", 1.01f, 1.03f, 9400f, 0.00f, 0, 0.98f),
    DISTANT("distant", "দূর থেকে কথা বলা", 0.97f, 0.52f, 2200f, 0.24f, 58, 1.08f),
    SLOW("slow", "ধীরে কথা বলা", 0.82f, 0.97f, 7600f, 0.04f, 18, 1.28f),
    FAST("fast", "দ্রুত কথা বলা", 1.18f, 1.02f, 8400f, 0.00f, 0, 0.76f),
    EXCITED("excited", "উত্তেজিত পরিবেশ", 1.12f, 1.06f, 8800f, 0.00f, 0, 0.82f),
    FEARFUL("fearful", "ভয়ানক পরিবেশ", 1.05f, 0.92f, 5600f, 0.10f, 30, 1.15f),
    SAD("sad", "দুঃখঘন পরিবেশ", 0.88f, 0.90f, 5200f, 0.12f, 34, 1.26f),
    DIALOGUE("dialogue", "স্বাভাবিক কথোপকথন", 1.00f, 1.00f, 8200f, 0.03f, 16, 1.00f),
    NARRATION("narration", "বর্ণনা / ন্যারেশন", 0.94f, 1.02f, 7800f, 0.08f, 20, 1.16f)
}

data class CharacterVoiceProfile(
    val voiceId: String,
    val characterId: String,
    val characterName: String,
    val ageBand: VoiceAgeBand,
    val baseVoiceType: String,
    val pitch: Float,
    val toneWarmth: Float,
    val resonance: Float,
    val speed: Float,
    val energy: Float,
    val breathPauseMs: Int,
    val articulation: Float,
    val speakingStyle: String,
    val personalityHint: String,
    val fingerprintSeed: Int
)

data class VoiceDeliveryPlan(
    val profile: CharacterVoiceProfile,
    val emotion: VoiceEmotion,
    val context: VoiceContext,
    val effectivePitch: Float,
    val effectiveSpeed: Float,
    val effectiveEnergy: Float,
    val effectiveToneWarmth: Float,
    val effectiveResonance: Float,
    val breathPauseMs: Int,
    val articulation: Float,
    val gainScale: Float,
    val lowpassCutoffHz: Float,
    val earlyReflectionMix: Float,
    val earlyReflectionDelayMs: Int
)

object VoiceProfileResolver {

    private val femaleNameHints = listOf(
        "মা", "মাআ", "দাদি", "নানি", "খালা", "ফুফু", "রিনি", "ময়না", "সালমা", "তানিয়া",
        "নাদিয়া", "নীলা", "মিম", "তিশা", "শিক্ষিকা", "মেয়ে", "রিয়া", "সুমাইয়া", "জাহান", "বেগম"
    )

    fun resolveAgeBand(character: CharacterProfile): VoiceAgeBand {
        val g = character.gender.trim().lowercase(Locale.ROOT)
        val n = character.name.trim().lowercase(Locale.ROOT)
        val isFemale = when {
            g == "female" -> true
            g == "male" -> false
            character.voiceType == "female" -> true
            character.outfitType in setOf("saree", "frock", "burqa") -> true
            femaleNameHints.any { n.contains(it) } -> true
            else -> false
        }
        val age = character.age.coerceIn(1, 120)
        return when {
            age <= 9 -> if (isFemale) VoiceAgeBand.YOUNG_GIRL else VoiceAgeBand.YOUNG_BOY
            age <= 12 -> if (isFemale) VoiceAgeBand.OLDER_GIRL else VoiceAgeBand.OLDER_BOY
            age <= 17 -> if (isFemale) VoiceAgeBand.TEEN_GIRL else VoiceAgeBand.TEEN_BOY
            age <= 34 -> if (isFemale) VoiceAgeBand.YOUNG_WOMAN else VoiceAgeBand.YOUNG_MAN
            age <= 59 -> if (isFemale) VoiceAgeBand.MIDDLE_AGED_WOMAN else VoiceAgeBand.MIDDLE_AGED_MAN
            else -> if (isFemale) VoiceAgeBand.ELDER_WOMAN else VoiceAgeBand.ELDER_MAN
        }
    }

    /**
     * Generates a stable, unique 6-hex-char fingerprint for a character so two characters
     * of the exact same age & gender receive distinct timbre/cadence/resonance profiles.
     */
    private fun fingerprintFor(key: String): Int {
        var h = 0x811c9dc5.toInt()
        for (ch in key) {
            h = h xor ch.code
            h *= 0x01000193
        }
        return h and 0x7FFFFFFF
    }

    fun buildDeterministicVoiceId(character: CharacterProfile): String {
        val band = resolveAgeBand(character)
        val fp = fingerprintFor("${character.id}|${character.name}|${band.id}")
        val hex = (fp and 0xFFFFFF).toString(16).padStart(6, '0')
        return "vp_${band.id}_$hex"
    }

    fun resolveUniqueVoiceId(character: CharacterProfile, alreadyUsed: Set<String>): String {
        val base = character.voiceId.trim().takeIf { it.isNotBlank() && it !in alreadyUsed }
        if (base != null) return base
        val generated = buildDeterministicVoiceId(character)
        if (generated !in alreadyUsed) return generated
        var salt = 2
        while ("${generated}_$salt" in alreadyUsed) salt++
        return "${generated}_$salt"
    }

    fun resolveProfile(character: CharacterProfile): CharacterVoiceProfile {
        val band = resolveAgeBand(character)
        val fp = fingerprintFor("${character.id}|${character.name}|${character.speakingStyle}")

        // Subtle deterministic uniqueness offsets (no stereotypes, bounded tightly!)
        val u1 = (((fp and 0xFF) / 255f) - 0.5f) * 2f             // -1..+1
        val u2 = ((((fp ushr 8) and 0xFF) / 255f) - 0.5f) * 2f   // -1..+1
        val u3 = ((((fp ushr 16) and 0xFF) / 255f) - 0.5f) * 2f  // -1..+1

        // Subtle natural vocal-tract scaling from bodyType (strictly bounded ±5%, non-caricatured)
        val bodyNorm = ((character.bodyType.takeIf { it.isFinite() } ?: 1.0f) - 1.0f).coerceIn(-0.35f, 0.45f)
        val bodyPitchOffset = (-bodyNorm * 0.06f).coerceIn(-0.04f, 0.04f)
        val bodyResOffset = (bodyNorm * 0.12f).coerceIn(-0.05f, 0.06f)

        // Personality & speaking style cues
        val pText = "${character.personality} ${character.speakingStyle}".lowercase(Locale.ROOT)
        val calmCue = pText.contains("শান্ত") || pText.contains("ধীর") || pText.contains("জ্ঞানী") || pText.contains("calm") || pText.contains("wise")
        val energeticCue = pText.contains("চঞ্চল") || pText.contains("উদ্যমী") || pText.contains("উচ্ছ্ব") || pText.contains("energetic") || pText.contains("সাহসী")
        val warmCue = pText.contains("মমতা") || pText.contains("স্নেহ") || pText.contains("কোমল") || pText.contains("warm") || pText.contains("gentle")
        val crispCue = pText.contains("স্পষ্ট") || pText.contains("গম্ভীর") || pText.contains("দৃঢ়") || pText.contains("serious")

        val personalitySpeed = when {
            calmCue -> -0.04f
            energeticCue -> 0.04f
            else -> 0f
        }
        val personalityEnergy = when {
            energeticCue -> 0.06f
            calmCue -> -0.05f
            else -> 0f
        }
        val personalityWarmth = when {
            warmCue -> 0.10f
            crispCue -> -0.08f
            else -> 0f
        }

        val explicitPitch = character.voicePitch.takeIf { it.isFinite() }
        val useExplicitPitch = explicitPitch != null && abs(explicitPitch - 1.0f) > 0.01f
        val pitch = (if (useExplicitPitch) explicitPitch!! + u1 * 0.012f else band.defaultPitch + bodyPitchOffset + u1 * 0.03f)
            .coerceIn(0.65f, 1.65f)

        val explicitSpeed = character.voiceSpeed.takeIf { it.isFinite() }
        val useExplicitSpeed = explicitSpeed != null && abs(explicitSpeed - 1.0f) > 0.01f
        val speed = (if (useExplicitSpeed) explicitSpeed!! + u2 * 0.015f else band.defaultSpeed + personalitySpeed + u2 * 0.035f)
            .coerceIn(0.68f, 1.35f)

        val toneWarmth = (band.defaultToneWarmth + personalityWarmth + u3 * 0.11f).coerceIn(-0.65f, 0.65f)
        val resonance = (band.defaultResonance + bodyResOffset + u2 * 0.055f).coerceIn(0.75f, 1.32f)
        val energy = (band.defaultEnergy + personalityEnergy + u1 * 0.05f).coerceIn(0.70f, 1.25f)
        val breathPauseMs = (band.defaultBreathPauseMs + (u3 * 36f).toInt() + if (calmCue) 25 else if (energeticCue) -20 else 0)
            .coerceIn(140, 480)
        val articulation = (band.defaultArticulation + (if (crispCue) 0.06f else 0f) + u2 * 0.05f)
            .coerceIn(0.78f, 1.22f)

        val voiceId = character.voiceId.trim().ifBlank { buildDeterministicVoiceId(character) }

        return CharacterVoiceProfile(
            voiceId = voiceId,
            characterId = character.id,
            characterName = character.name,
            ageBand = band,
            baseVoiceType = if (character.voiceType.isNotBlank() && character.voiceType != "auto") {
                character.voiceType
            } else band.baseVoiceType,
            pitch = pitch,
            toneWarmth = toneWarmth,
            resonance = resonance,
            speed = speed,
            energy = energy,
            breathPauseMs = breathPauseMs,
            articulation = articulation,
            speakingStyle = character.speakingStyle.ifBlank { band.labelBn },
            personalityHint = character.personality.ifBlank { "স্বাভাবিক" },
            fingerprintSeed = fp
        )
    }

    fun resolveEmotion(raw: String): VoiceEmotion {
        val key = raw.trim().lowercase(Locale.ROOT)
        return when (key) {
            "happy", "smile", "joy", "খুশি", "আনন্দ" -> VoiceEmotion.HAPPY
            "sad", "unhappy", "দুঃখিত", "দুঃখ" -> VoiceEmotion.SAD
            "angry", "mad", "রাগ", "রাগান্বিত" -> VoiceEmotion.ANGRY
            "fear", "scared", "afraid", "ভীত", "ভয়" -> VoiceEmotion.FEAR
            "surprise", "surprised", "অবাক" -> VoiceEmotion.SURPRISE
            "excited", "উচ্ছ্বসিত" -> VoiceEmotion.EXCITED
            "nervous", "confused", "anxious", "নার্ভাস", "বিভ্রান্ত" -> VoiceEmotion.NERVOUS
            "serious", "stern", "গম্ভীর" -> VoiceEmotion.SERIOUS
            "emotional", "আবেগঘন", "আবেগ" -> VoiceEmotion.EMOTIONAL
            "whisper", "ফিসফিস" -> VoiceEmotion.WHISPER
            "shouting", "shout", "yell", "চিৎকার" -> VoiceEmotion.SHOUTING
            "crying", "cry", "কান্না", "কান্নারত" -> VoiceEmotion.CRYING
            "laughing", "laugh", "funny", "হাসি", "হাসিরত" -> VoiceEmotion.LAUGHING
            else -> VoiceEmotion.NORMAL
        }
    }

    fun resolveContext(
        locationId: String,
        narrationMode: String = "dialogue",
        rawContext: String = "",
        emotion: VoiceEmotion = VoiceEmotion.NORMAL
    ): VoiceContext {
        val c = rawContext.trim().lowercase(Locale.ROOT)
        when (c) {
            "indoor", "room", "ঘরে" -> return VoiceContext.INDOOR
            "outdoor", "outside", "বাইরে" -> return VoiceContext.OUTDOOR
            "distant", "far", "দূর" -> return VoiceContext.DISTANT
            "slow", "ধীরে" -> return VoiceContext.SLOW
            "fast", "দ্রুত" -> return VoiceContext.FAST
            "excited", "উত্তেজিত" -> return VoiceContext.EXCITED
            "fearful", "ভয়" -> return VoiceContext.FEARFUL
            "sad", "দুঃখ" -> return VoiceContext.SAD
            "narration", "বর্ণনা" -> return VoiceContext.NARRATION
            "dialogue", "সংলাপ" -> return VoiceContext.DIALOGUE
        }
        if (narrationMode == "narration") return VoiceContext.NARRATION
        if (emotion == VoiceEmotion.FEAR) return VoiceContext.FEARFUL
        if (emotion == VoiceEmotion.SAD || emotion == VoiceEmotion.CRYING) return VoiceContext.SAD
        if (emotion == VoiceEmotion.EXCITED || emotion == VoiceEmotion.SHOUTING) return VoiceContext.EXCITED
        return when (locationId.lowercase(Locale.ROOT)) {
            "room", "office", "classroom", "lab", "observatory", "underground" -> VoiceContext.INDOOR
            "village", "vroad", "river", "tree", "coxs", "sundarban", "bandarban", "rangpur", "city", "croad", "rooftop", "porch", "school" -> VoiceContext.OUTDOOR
            else -> VoiceContext.DIALOGUE
        }
    }

    fun buildDeliveryPlan(
        character: CharacterProfile,
        emotionRaw: String = "normal",
        locationId: String = "village",
        narrationMode: String = "dialogue",
        deliveryContextRaw: String = "auto"
    ): VoiceDeliveryPlan {
        val profile = resolveProfile(character)
        val emotion = resolveEmotion(emotionRaw)
        val context = resolveContext(locationId, narrationMode, deliveryContextRaw, emotion)

        val effPitch = (profile.pitch + emotion.pitchDelta).coerceIn(0.60f, 1.75f)
        val effSpeed = (profile.speed * emotion.speedMul * context.speedMul).coerceIn(0.60f, 1.50f)
        val effEnergy = (profile.energy * emotion.energyMul).coerceIn(0.50f, 1.45f)
        val effTone = (profile.toneWarmth + emotion.toneDelta).coerceIn(-0.90f, 0.90f)
        val effRes = profile.resonance.coerceIn(0.75f, 1.35f)
        val effPause = (profile.breathPauseMs * emotion.pauseMul * context.pauseMul).toInt().coerceIn(110, 650)

        // Combined attenuation: whisper + distant stay genuinely softer; shouting stays controlled
        val gainScale = (emotion.gainScale * context.gainScale).coerceIn(0.35f, 1.25f)
        val lowpassHz = when (emotion) {
            VoiceEmotion.WHISPER -> minOf(context.lowpassCutoffHz, 4200f)
            VoiceEmotion.CRYING -> minOf(context.lowpassCutoffHz, 5400f)
            else -> context.lowpassCutoffHz
        }

        return VoiceDeliveryPlan(
            profile = profile,
            emotion = emotion,
            context = context,
            effectivePitch = effPitch,
            effectiveSpeed = effSpeed,
            effectiveEnergy = effEnergy,
            effectiveToneWarmth = effTone,
            effectiveResonance = effRes,
            breathPauseMs = effPause,
            articulation = profile.articulation,
            gainScale = gainScale,
            lowpassCutoffHz = lowpassHz,
            earlyReflectionMix = context.earlyReflectionMix,
            earlyReflectionDelayMs = context.earlyReflectionDelayMs
        )
    }

    /**
     * Picks a deterministic distinct Android TTS voice name when a device exposes multiple
     * installed voices for the target locale (e.g., bn-BD / bn-IN male/female variants).
     */
    fun pickDistinctAndroidVoice(
        availableVoiceNames: List<String>,
        profile: CharacterVoiceProfile
    ): String? {
        if (availableVoiceNames.isEmpty()) return null
        val sorted = availableVoiceNames.sorted()
        val preferFemale = profile.baseVoiceType == "female" ||
            profile.ageBand in setOf(
                VoiceAgeBand.YOUNG_GIRL, VoiceAgeBand.OLDER_GIRL, VoiceAgeBand.TEEN_GIRL,
                VoiceAgeBand.YOUNG_WOMAN, VoiceAgeBand.MIDDLE_AGED_WOMAN, VoiceAgeBand.ELDER_WOMAN
            )
        val genderMatched = sorted.filter { raw ->
            val v = raw.lowercase(Locale.ROOT)
            if (preferFemale) v.contains("female") || v.contains("woman") || v.contains("w-") || v.contains("-f")
            else v.contains("male") || v.contains("man") || v.contains("-m")
        }
        val pool = if (genderMatched.isNotEmpty()) genderMatched else sorted
        val idx = abs(profile.fingerprintSeed) % pool.size
        return pool[idx]
    }
}

/**
 * Pure JVM-testable acoustic/context DSP processor applied after pitch/speed normalization.
 * Shapes warmth/tone tilt, indoor/distant early reflections, low-pass distance roll-off,
 * whisper softness, and shouting headroom without clipping.
 */
object VoiceDspProcessor {

    fun applyDeliveryDsp(
        pcm: FloatArray,
        sampleRate: Int,
        plan: VoiceDeliveryPlan
    ): FloatArray {
        if (pcm.isEmpty() || sampleRate <= 0) return pcm
        val out = FloatArray(pcm.size)

        // 1. One-pole low-pass cutoff for distance / whisper / warm interior shaping
        val cutoff = plan.lowpassCutoffHz.coerceIn(1200f, sampleRate * 0.45f)
        val rc = 1.0 / (2.0 * PI * cutoff.toDouble())
        val dt = 1.0 / sampleRate.toDouble()
        val alphaLp = (dt / (rc + dt)).toFloat().coerceIn(0.05f, 1.0f)

        // 2. Subtle warmth/brightness shelving tilt controlled by profile + emotion toneWarmth
        val tiltLpAlpha = 0.08f
        val toneTilt = plan.effectiveToneWarmth.coerceIn(-0.9f, 0.9f)

        // 3. Early reflection delay buffer for indoor / distant acoustic realism
        val reflMix = plan.earlyReflectionMix.coerceIn(0f, 0.35f)
        val reflDelaySamples = if (reflMix > 0.001f && plan.earlyReflectionDelayMs > 0) {
            ((plan.earlyReflectionDelayMs / 1000f) * sampleRate).toInt().coerceIn(1, sampleRate / 4)
        } else 0

        var lpState = 0f
        var tiltState = 0f
        val gain = plan.gainScale.coerceIn(0.30f, 1.30f)

        for (i in pcm.indices) {
            val raw = pcm[i].takeIf { it.isFinite() } ?: 0f
            tiltState += (raw - tiltState) * tiltLpAlpha
            val highs = raw - tiltState
            // Positive toneWarmth lifts clarity slightly; negative toneWarmth warms lower body
            val tilted = raw + highs * (toneTilt * 0.24f) - tiltState * (toneTilt * 0.14f)

            lpState += (tilted - lpState) * alphaLp
            var shaped = lpState * gain

            if (reflDelaySamples > 0 && i >= reflDelaySamples) {
                shaped += out[i - reflDelaySamples] * reflMix
            }

            // Soft saturation knee prevents hard digital clipping on shouting/excited peaks
            out[i] = when {
                shaped > 0.92f -> 0.92f + 0.07f * (1f - exp(-(shaped - 0.92f)))
                shaped < -0.92f -> -0.92f - 0.07f * (1f - exp(-(-shaped - 0.92f)))
                else -> shaped
            }.coerceIn(-0.99f, 0.99f)
        }
        return out
    }
}
