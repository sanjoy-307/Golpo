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
    YOUNG_BOY("young_boy", "ছোট ছেলে শিশু", "child", 1.42f, 1.09f, 0.24f, 0.84f, 1.09f, 180, 0.94f),
    OLDER_BOY("older_boy", "বড় ছেলে শিশু", "child", 1.24f, 1.05f, 0.08f, 0.94f, 1.06f, 210, 1.02f),
    TEEN_BOY("teen_boy", "কিশোর ছেলে", "male", 1.08f, 1.03f, 0.00f, 0.99f, 1.04f, 235, 1.04f),
    YOUNG_MAN("young_man", "তরুণ পুরুষ", "male", 0.98f, 1.04f, -0.02f, 1.04f, 1.06f, 235, 1.10f),
    MIDDLE_AGED_MAN("middle_aged_man", "মধ্যবয়স্ক পুরুষ", "male", 0.81f, 0.90f, -0.38f, 1.24f, 0.96f, 325, 1.02f),
    ELDER_MAN("elder_man", "বৃদ্ধ পুরুষ", "elder", 0.70f, 0.80f, -0.48f, 1.32f, 0.86f, 415, 0.86f),
    YOUNG_GIRL("young_girl", "ছোট মেয়ে শিশু", "child", 1.56f, 1.12f, 0.50f, 0.74f, 1.08f, 190, 0.98f),
    OLDER_GIRL("older_girl", "বড় মেয়ে শিশু", "child", 1.41f, 1.07f, 0.36f, 0.80f, 1.04f, 215, 1.05f),
    TEEN_GIRL("teen_girl", "কিশোরী", "female", 1.28f, 1.05f, 0.28f, 0.88f, 1.03f, 225, 1.09f),
    YOUNG_WOMAN("young_woman", "তরুণী", "female", 1.19f, 1.01f, 0.20f, 0.93f, 1.01f, 245, 1.09f),
    MIDDLE_AGED_WOMAN("middle_aged_woman", "মধ্যবয়স্ক নারী", "female", 1.07f, 0.92f, -0.08f, 1.08f, 0.95f, 315, 1.04f),
    ELDER_WOMAN("elder_woman", "বৃদ্ধা", "elder", 0.99f, 0.79f, -0.28f, 1.16f, 0.85f, 435, 0.84f)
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
        "নাদিয়া", "নীলা", "মিম", "তিশা", "শিক্ষিকা", "মেয়ে", "রিয়া", "সুমাইয়া", "জাহান", "বেগম",
        "খুকি", "পরী", "রাজকন্যা", "রানী", "নাতনি", "বোন", "আপা", "মাসী", "পিসি", "মহিলা", "নারী",
        "বৃদ্ধা", "কিশোরী", "তরুণী", "girl", "woman", "female", "queen", "princess", "grandma", "mother", "sister", "aunt"
    )

    private val maleNameHints = listOf(
        "বাবা", "দাদা", "নানা", "চাচা", "মামা", "খোকা", "ছেলে", "রাজু", "রাফি", "রহিম", "করিম",
        "তপু", "সজল", "রনি", "শিক্ষক", "রাজা", "বৃদ্ধ", "কিশোর", "পুরুষ",
        "boy", "man", "male", "king", "prince", "grandpa", "father", "brother", "uncle"
    )

    fun resolveAgeBand(character: CharacterProfile): VoiceAgeBand {
        val g = character.gender.trim().lowercase(Locale.ROOT)
        val n = character.name.trim().lowercase(Locale.ROOT)
        val meta = "$n ${character.description} ${character.personality}".lowercase(Locale.ROOT)
        val isFemale = when {
            g == "female" -> true
            g == "male" -> false
            character.voiceType == "female" -> true
            character.voiceType == "male" -> false
            character.outfitType in setOf("saree", "frock", "burqa") -> true
            character.outfitType in setOf("lungi", "panjabi") -> false
            character.hairStyle in setOf("hijab", "bun") -> true
            "beard" in character.accessories || "mustache" in character.accessories -> false
            femaleNameHints.any { n.contains(it) } -> true
            maleNameHints.any { n.contains(it) } -> false
            femaleNameHints.any { meta.contains(it) } && maleNameHints.none { meta.contains(it) } -> true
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

        // Personality & speaking style cues (expanded for real same-age personality contrast)
        val pText = "${character.personality} ${character.speakingStyle}".lowercase(Locale.ROOT)
        val calmCue = pText.contains("শান্ত") || pText.contains("ধীর") || pText.contains("জ্ঞানী") || pText.contains("calm") || pText.contains("wise") || pText.contains("soft")
        val energeticCue = pText.contains("চঞ্চল") || pText.contains("উদ্যমী") || pText.contains("উচ্ছ্ব") || pText.contains("energetic") || pText.contains("সাহসী") || pText.contains("brave") || pText.contains("playful") || pText.contains("দুষ্টু")
        val warmCue = pText.contains("মমতা") || pText.contains("স্নেহ") || pText.contains("কোমল") || pText.contains("warm") || pText.contains("gentle") || pText.contains("kind") || pText.contains("দয়ালু")
        val crispCue = pText.contains("স্পষ্ট") || pText.contains("গম্ভীর") || pText.contains("দৃঢ়") || pText.contains("serious") || pText.contains("strict") || pText.contains("কঠোর") || pText.contains("confident") || pText.contains("আত্মবিশ্বাস")
        val shyNervousCue = pText.contains("লাজুক") || pText.contains("ভীত") || pText.contains("নার্ভাস") || pText.contains("shy") || pText.contains("nervous") || pText.contains("timid")
        val angryCue = pText.contains("রাগ") || pText.contains("ক্ষিপ্ত") || pText.contains("angry") || pText.contains("fierce")
        val robotCue = pText.contains("রোবট") || pText.contains("robot") || character.species.equals("robot", true)

        val personalityPitch = when {
            angryCue -> -0.06f
            shyNervousCue -> 0.06f
            energeticCue -> 0.05f
            crispCue -> -0.03f
            calmCue -> -0.02f
            else -> 0f
        }
        val personalitySpeed = when {
            calmCue -> -0.08f
            energeticCue -> 0.09f
            shyNervousCue -> -0.04f
            angryCue -> 0.07f
            crispCue -> 0.02f
            robotCue -> -0.03f
            else -> 0f
        }
        val personalityEnergy = when {
            energeticCue || angryCue -> 0.14f
            crispCue -> 0.08f
            calmCue || shyNervousCue -> -0.12f
            else -> 0f
        }
        val personalityWarmth = when {
            warmCue -> 0.20f
            crispCue || angryCue -> -0.18f
            robotCue -> -0.26f
            shyNervousCue -> 0.10f
            energeticCue -> 0.14f
            else -> 0f
        }

        val explicitPitch = character.voicePitch.takeIf { it.isFinite() }
        val pitch = (if (explicitPitch != null && abs(explicitPitch - 1.0f) > 0.01f) {
            explicitPitch + u1 * 0.012f
        } else {
            band.defaultPitch + bodyPitchOffset + personalityPitch + u1 * 0.025f
        }).coerceIn(0.65f, 1.65f)

        val explicitSpeed = character.voiceSpeed.takeIf { it.isFinite() }
        val speed = (if (explicitSpeed != null && abs(explicitSpeed - 1.0f) > 0.01f) {
            explicitSpeed + u2 * 0.015f
        } else {
            band.defaultSpeed + personalitySpeed + u2 * 0.025f
        }).coerceIn(0.68f, 1.38f)

        val toneWarmth = (band.defaultToneWarmth + personalityWarmth + u3 * 0.08f).coerceIn(-0.68f, 0.68f)
        val resonance = (band.defaultResonance + bodyResOffset + (if (angryCue || crispCue) 0.05f else if (shyNervousCue) -0.04f else 0f) + u2 * 0.025f)
            .coerceIn(0.74f, 1.35f)
        val energy = (band.defaultEnergy + personalityEnergy + u1 * 0.03f).coerceIn(0.66f, 1.28f)
        val breathPauseMs = (band.defaultBreathPauseMs + (u3 * 18f).toInt() + if (calmCue || shyNervousCue) 40 else if (energeticCue || angryCue) -30 else 0)
            .coerceIn(130, 500)
        val articulation = (band.defaultArticulation + (if (crispCue || robotCue) 0.10f else if (shyNervousCue) -0.05f else 0f) + u2 * 0.025f)
            .coerceIn(0.76f, 1.25f)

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
            "happy", "smile", "joy", "joyful", "খুশি", "আনন্দ" -> VoiceEmotion.HAPPY
            "sad", "unhappy", "দুঃখিত", "দুঃখ" -> VoiceEmotion.SAD
            "angry", "mad", "furious", "রাগ", "রাগান্বিত" -> VoiceEmotion.ANGRY
            "fear", "scared", "afraid", "frightened", "ভীত", "ভয়" -> VoiceEmotion.FEAR
            "surprise", "surprised", "অবাক" -> VoiceEmotion.SURPRISE
            "excited", "উচ্ছ্বসিত" -> VoiceEmotion.EXCITED
            "nervous", "confused", "anxious", "shy", "নার্ভাস", "বিভ্রান্ত", "লাজুক" -> VoiceEmotion.NERVOUS
            "serious", "stern", "গম্ভীর" -> VoiceEmotion.SERIOUS
            "emotional", "আবেগঘন", "আবেগ" -> VoiceEmotion.EMOTIONAL
            "whisper", "murmur", "ফিসফিস" -> VoiceEmotion.WHISPER
            "shouting", "shout", "yell", "screaming", "চিৎকার" -> VoiceEmotion.SHOUTING
            "crying", "cry", "weeping", "কান্না", "কান্নারত" -> VoiceEmotion.CRYING
            "laughing", "laugh", "funny", "giggling", "হাসি", "হাসিরত" -> VoiceEmotion.LAUGHING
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

        // Scale emotion pitch delta (0.45x) so speaker identity stays strictly locked across all 14 emotions
        val effPitch = (profile.pitch + emotion.pitchDelta * 0.45f).coerceIn(0.60f, 1.75f)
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

    private val femaleVoiceTokenRegex = Regex("(^|[-_\\s])(female|woman|girl|f|w|sfg|bnf|iol|tpc|rjs|tpd|tpf)([-_\\s]|$)")
    private val maleVoiceTokenRegex = Regex("(^|[-_\\s])(male|man|boy|m|bnm|iom|iog|tpd-male|enc|end)([-_\\s]|$)")

    /**
     * Picks a deterministic distinct Android TTS voice name when a device exposes multiple
     * installed voices for the target locale (e.g., bn-BD / bn-IN male/female variants).
     * Uses token-based matching so substrings like "bnm" or "sfg" don't falsely match "-m"/"-f".
     */
    fun pickDistinctAndroidVoice(
        availableVoiceNames: List<String>,
        profile: CharacterVoiceProfile,
        avoidVoiceNames: Set<String> = emptySet()
    ): String? {
        if (availableVoiceNames.isEmpty()) return null
        val sorted = availableVoiceNames.distinct().sorted()
        val preferFemale = profile.baseVoiceType == "female" ||
            profile.ageBand in setOf(
                VoiceAgeBand.YOUNG_GIRL, VoiceAgeBand.OLDER_GIRL, VoiceAgeBand.TEEN_GIRL,
                VoiceAgeBand.YOUNG_WOMAN, VoiceAgeBand.MIDDLE_AGED_WOMAN, VoiceAgeBand.ELDER_WOMAN
            )
        val genderMatched = sorted.filter { raw ->
            val v = raw.lowercase(Locale.ROOT)
            val isExplicitFemale = femaleVoiceTokenRegex.containsMatchIn(v) && !v.contains("male") || v.contains("female")
            val isExplicitMale = (maleVoiceTokenRegex.containsMatchIn(v) && !v.contains("female"))
            if (preferFemale) isExplicitFemale else isExplicitMale
        }
        val basePool = if (genderMatched.isNotEmpty()) genderMatched else sorted
        val unusedPool = basePool.filter { it !in avoidVoiceNames }
        val pool = if (unusedPool.isNotEmpty()) unusedPool else basePool
        val idx = abs(profile.fingerprintSeed) % pool.size
        return pool[idx]
    }

    /**
     * Assigns collision-free Android TTS voice names across a full cast whenever enough
     * installed voices are available on the device.
     */
    fun assignDistinctAndroidVoices(
        availableVoiceNames: List<String>,
        profiles: List<CharacterVoiceProfile>
    ): Map<String, String> {
        if (availableVoiceNames.isEmpty() || profiles.isEmpty()) return emptyMap()
        val used = mutableSetOf<String>()
        val assigned = mutableMapOf<String, String>()
        profiles.sortedBy { it.characterId }.forEach { profile ->
            val chosen = pickDistinctAndroidVoice(availableVoiceNames, profile, avoidVoiceNames = used)
            if (chosen != null) {
                assigned[profile.voiceId] = chosen
                used += chosen
            }
        }
        return assigned
    }
}

/**
 * Normalizes spoken text for Bangla, Banglish, English, mixed scripts, Bengali digits,
 * abbreviations, and natural punctuation breath pauses BEFORE sending text to TTS.
 */
object VoiceTextNormalizer {
    private val banglaDigits = "০১২৩৪৫৬৭৮৯"
    private val multiWsRegex = Regex("\\s+")
    private val repeatedPunctRegex = Regex("([।!?,;:]){2,}")
    private val mixedBoundaryBnToEn = Regex("([\u0980-\u09FF])([A-Za-z])")
    private val mixedBoundaryEnToBn = Regex("([A-Za-z])([\u0980-\u09FF])")
    private val anyDigitsRegex = Regex("(\\d{1,4})")

    private val bangla0To99 = arrayOf(
        "শূন্য", "এক", "দুই", "তিন", "চার", "পাঁচ", "ছয়", "সাত", "আট", "নয়",
        "দশ", "এগারো", "বারো", "তেরো", "চৌদ্দ", "পনেরো", "ষোলো", "সতেরো", "আঠারো", "উনিশ",
        "বিশ", "একুশ", "বাইশ", "তেইশ", "চব্বিশ", "পঁচিশ", "ছাব্বিশ", "সাতাশ", "আটাশ", "ঊনত্রিশ",
        "ত্রিশ", "একত্রিশ", "বত্রিশ", "তেত্রিশ", "চৌত্রিশ", "পঁয়ত্রিশ", "ছত্রিশ", "সাঁইত্রিশ", "আটত্রিশ", "ঊনচল্লিশ",
        "চল্লিশ", "একচল্লিশ", "বিয়াল্লিশ", "তেতাল্লিশ", "চুয়াল্লিশ", "পঁয়তাল্লিশ", "ছেচল্লিশ", "সাতচল্লিশ", "আটচল্লিশ", "ঊনপঞ্চাশ",
        "পঞ্চাশ", "একান্ন", "বায়ান্ন", "তিপ্পান্ন", "চুয়ান্ন", "পঞ্চান্ন", "ছাপ্পান্ন", "সাতান্ন", "আটান্ন", "ঊনষাট",
        "ষাট", "একষট্টি", "বাষট্টি", "তেষট্টি", "চৌষট্টি", "পঁয়ষট্টি", "ছেষট্টি", "সাতষট্টি", "আটষট্টি", "ঊনসত্তর",
        "সত্তর", "একাত্তর", "বাহাত্তর", "তিয়াত্তর", "চুয়াত্তর", "পঁচাত্তর", "ছিয়াত্তর", "সাতাত্তর", "আটাত্তর", "ঊনআশি",
        "আশি", "একাশি", "বিরাশি", "তিরাশি", "চুরাশি", "পঁচাশি", "ছিয়াশি", "সাতাশি", "আটাশি", "ঊননব্বই",
        "নব্বই", "একানব্বই", "বিরানব্বই", "তিরানব্বই", "চুরানব্বই", "পঁচানব্বই", "ছিয়ানব্বই", "সাতানব্বই", "আটানব্বই", "নিরানব্বই"
    )

    internal fun numberToBanglaWords(n: Int): String = when {
        n < 0 -> n.toString()
        n < 100 -> bangla0To99[n]
        n < 1000 -> {
            val h = n / 100
            val rem = n % 100
            val hWord = if (h == 1) "একশ" else "${bangla0To99[h]}শ"
            if (rem == 0) hWord else "$hWord ${bangla0To99[rem]}"
        }
        n < 10000 -> {
            val th = n / 1000
            val rem = n % 1000
            val thWord = "${bangla0To99[th]} হাজার"
            if (rem == 0) thWord else "$thWord ${numberToBanglaWords(rem)}"
        }
        else -> n.toString()
    }

    private val commonBanglishToBangla = listOf(
        "ami" to "আমি", "tumi" to "তুমি", "apni" to "আপনি", "amra" to "আমরা", "ora" to "ওরা",
        "amar" to "আমার", "tomar" to "তোমার", "apnar" to "আপনার", "amader" to "আমাদের",
        "kemon" to "কেমন", "acho" to "আছো", "achen" to "আছেন", "achi" to "আছি",
        "bhalo" to "ভালো", "valo" to "ভালো", "kharap" to "খারাপ", "golpo" to "গল্প",
        "cholo" to "চলো", "jabo" to "যাবো", "jacchi" to "যাচ্ছি", "asche" to "আসছে",
        "ekta" to "একটা", "duita" to "দুইটা", "tinta" to "তিনটা", "shono" to "শোনো",
        "bhai" to "ভাই", "apu" to "আপু", "dadu" to "দাদু", "dadi" to "দাদি",
        "dada" to "দাদা", "ma" to "মা", "baba" to "বাবা", "khub" to "খুব",
        "sundor" to "সুন্দর", "shobai" to "সবাই", "bondhu" to "বন্ধু", "ajke" to "আজকে",
        "kal" to "কাল", "ekhon" to "এখন", "kothay" to "কোথায়", "keno" to "কেন",
        "korbo" to "করবো", "korchi" to "করছি", "parbo" to "পারবো", "lagbe" to "লাগবে",
        "dhonnobad" to "ধন্যবাদ", "na" to "না", "ha" to "হ্যাঁ", "ki" to "কী",
        "school" to "স্কুল", "gram" to "গ্রাম", "nodi" to "নদী", "bari" to "বাড়ি",
        "brishti" to "বৃষ্টি", "rat" to "রাত", "din" to "দিন", "sokal" to "সকাল"
    )

    fun normalizeForTts(raw: String, language: String, emotion: VoiceEmotion = VoiceEmotion.NORMAL): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val langLower = language.trim().lowercase(Locale.ROOT)
        var text = trimmed
            .replace("\u200C", "")
            .replace("\u200D", "")
            .replace("...", "… ")
            .replace(repeatedPunctRegex, "$1")
            .replace(mixedBoundaryBnToEn, "$1 $2")
            .replace(mixedBoundaryEnToBn, "$1 $2")

        // Convert high-frequency Banglish words cleanly when targeting Bangla/Banglish TTS
        val hasBanglaScript = text.any { it in '\u0980'..'\u09FF' }
        if (langLower == "banglish" || (!hasBanglaScript && langLower == "bangla")) {
            commonBanglishToBangla.forEach { (latin, bn) ->
                text = Regex("\\b${Regex.escape(latin)}\\b", RegexOption.IGNORE_CASE).replace(text, bn)
            }
        }

        // Normalize Bengali/English integers (0-9999) INCLUDING Bangla-attached suffixes ("৫টি", "১০জন", "৩টায়")
        val nowHasBangla = text.any { it in '\u0980'..'\u09FF' }
        if (langLower == "bangla" || langLower == "banglish" || (nowHasBangla && langLower != "english")) {
            val asciiDigits = buildString(text.length) {
                for (ch in text) {
                    val idx = banglaDigits.indexOf(ch)
                    append(if (idx >= 0) ('0' + idx) else ch)
                }
            }
            text = anyDigitsRegex.replace(asciiDigits) { m ->
                val n = m.groupValues[1].toIntOrNull()
                if (n != null && n in 0..9999) numberToBanglaWords(n) else m.value
            }
            text = text.replace(mixedBoundaryBnToEn, "$1 $2").replace(mixedBoundaryEnToBn, "$1 $2")
        }

        // Clean whitespace and ensure natural sentence-ending punctuation for intonation contour
        text = text.replace(multiWsRegex, " ").trim()
        if (text.isNotEmpty() && text.last() !in setOf('।', '.', '!', '?', '…')) {
            text += when (emotion) {
                VoiceEmotion.SHOUTING, VoiceEmotion.EXCITED, VoiceEmotion.SURPRISE -> "!"
                VoiceEmotion.NERVOUS, VoiceEmotion.FEAR -> "…"
                else -> if (text.any { it in '\u0980'..'\u09FF' }) "।" else "."
            }
        }
        // Genuine breath pause marker on commas for slow/emotional delivery (won't collapse under whitespace cleanup!)
        when (emotion) {
            VoiceEmotion.SAD, VoiceEmotion.CRYING, VoiceEmotion.EMOTIONAL ->
                text = text.replace(", ", "… ").replace(",", "… ")
            VoiceEmotion.SERIOUS, VoiceEmotion.NERVOUS ->
                text = text.replace(", ", " — ").replace(",", " — ")
            else -> Unit
        }
        return text.replace(multiWsRegex, " ").trim()
    }
}

/**
 * Pure JVM-testable acoustic/context DSP processor applied either during TTS WAV baking
 * OR during audio mixing (never both, guarded by DialogueLine.audioHasBakedVoice).
 * Uses strictly sample-rate-invariant filters, age-band formant/body shaping, emotion-specific
 * acoustic envelopes (whisper breath, laughing bounce, crying tremolo, shouting grit, fear flutter),
 * natural dual-harmonic phrase prosody (zero robotic AM sine wah-wah), feed-forward reflections,
 * and soft saturation headroom.
 */
object VoiceDspProcessor {

    private fun onePoleAlpha(cutoffHz: Float, sampleRate: Int): Float {
        val safeCutoff = cutoffHz.coerceIn(40f, sampleRate * 0.46f).toDouble()
        val rc = 1.0 / (2.0 * PI * safeCutoff)
        val dt = 1.0 / sampleRate.toDouble()
        return (dt / (rc + dt)).toFloat().coerceIn(0.005f, 1.0f)
    }

    private data class FormantSpec(
        val bodyCenterHz: Float,
        val f1Hz: Float,
        val f1GainDb: Float,
        val f2Hz: Float,
        val f2GainDb: Float
    )

    private class PeakingBiquad(
        private val b0: Float,
        private val b1: Float,
        private val b2: Float,
        private val a1: Float,
        private val a2: Float
    ) {
        private var z1 = 0f
        private var z2 = 0f

        fun process(x: Float): Float {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return if (y.isFinite()) y else x
        }

        companion object {
            fun create(freqHz: Float, gainDb: Float, q: Float, sampleRate: Int): PeakingBiquad {
                val safeFreq = freqHz.coerceIn(80f, sampleRate * 0.44f).toDouble()
                val a = Math.pow(10.0, gainDb.toDouble() / 40.0)
                val w0 = 2.0 * PI * safeFreq / sampleRate.toDouble()
                val cosW0 = kotlin.math.cos(w0)
                val alpha = kotlin.math.sin(w0) / (2.0 * q.coerceIn(0.4f, 6.0f).toDouble())
                val b0 = 1.0 + alpha * a
                val b1 = -2.0 * cosW0
                val b2 = 1.0 - alpha * a
                val a0 = 1.0 + alpha / a
                val a1 = -2.0 * cosW0
                val a2 = 1.0 - alpha / a
                return PeakingBiquad(
                    b0 = (b0 / a0).toFloat(),
                    b1 = (b1 / a0).toFloat(),
                    b2 = (b2 / a0).toFloat(),
                    a1 = (a1 / a0).toFloat(),
                    a2 = (a2 / a0).toFloat()
                )
            }
        }
    }

    fun applyDeliveryDsp(
        pcm: FloatArray,
        sampleRate: Int,
        plan: VoiceDeliveryPlan
    ): FloatArray {
        if (pcm.isEmpty() || sampleRate <= 0) return pcm
        val out = FloatArray(pcm.size)
        val filtered = FloatArray(pcm.size)
        val dt = 1.0 / sampleRate.toDouble()
        val totalSec = (pcm.size.toDouble() / sampleRate.toDouble()).coerceAtLeast(0.05)

        // 1. Sample-rate-invariant low-pass cutoff for distance / whisper / mood warmth
        val emotionLpCap = when (plan.emotion) {
            VoiceEmotion.WHISPER -> 4000f
            VoiceEmotion.SAD, VoiceEmotion.CRYING -> 5200f
            VoiceEmotion.SERIOUS, VoiceEmotion.EMOTIONAL -> 6400f
            VoiceEmotion.SHOUTING, VoiceEmotion.ANGRY, VoiceEmotion.EXCITED -> 9600f
            else -> plan.lowpassCutoffHz
        }
        val alphaLp = onePoleAlpha(minOf(plan.lowpassCutoffHz, emotionLpCap), sampleRate)

        // 2. Sample-rate-invariant vocal-tract body shelf + 2-band formant EQ (F1 chest + F2 mouth)
        val resNorm = (plan.effectiveResonance - 1.0f).coerceIn(-0.28f, 0.38f)
        val (bodyCenterHz, f1Hz, f1GainDb, f2Hz, f2GainDb) = when (plan.profile.ageBand) {
            VoiceAgeBand.ELDER_MAN -> FormantSpec(190f, 220f, 4.5f, 760f, -3.5f)
            VoiceAgeBand.MIDDLE_AGED_MAN -> FormantSpec(210f, 260f, 4.0f, 940f, -2.5f)
            VoiceAgeBand.YOUNG_MAN -> FormantSpec(265f, 420f, 1.8f, 1520f, 2.2f)
            VoiceAgeBand.TEEN_BOY -> FormantSpec(300f, 480f, 1.4f, 1680f, 2.0f)
            VoiceAgeBand.OLDER_BOY -> FormantSpec(385f, 560f, 1.2f, 1880f, 2.4f)
            VoiceAgeBand.YOUNG_BOY -> FormantSpec(430f, 640f, 1.5f, 2120f, 3.0f)
            VoiceAgeBand.ELDER_WOMAN -> FormantSpec(275f, 320f, 3.2f, 1080f, -2.5f)
            VoiceAgeBand.MIDDLE_AGED_WOMAN -> FormantSpec(305f, 390f, 2.0f, 1420f, 0.8f)
            VoiceAgeBand.YOUNG_WOMAN -> FormantSpec(345f, 520f, 1.2f, 1880f, 2.4f)
            VoiceAgeBand.TEEN_GIRL -> FormantSpec(380f, 590f, 1.5f, 2080f, 2.8f)
            VoiceAgeBand.OLDER_GIRL -> FormantSpec(445f, 700f, 1.6f, 2340f, 3.4f)
            VoiceAgeBand.YOUNG_GIRL -> FormantSpec(490f, 790f, 1.8f, 2580f, 4.0f)
        }
        val bodyAlpha = onePoleAlpha(bodyCenterHz, sampleRate)
        val f1Filter = PeakingBiquad.create(f1Hz, f1GainDb, 1.4f, sampleRate)
        val f2Filter = PeakingBiquad.create(f2Hz, f2GainDb, 1.6f, sampleRate)

        // 3. Articulation & emotion presence band (sample-rate-invariant!)
        val emotionPresenceBoost = when (plan.emotion) {
            VoiceEmotion.SHOUTING -> 0.24f
            VoiceEmotion.ANGRY -> 0.20f
            VoiceEmotion.EXCITED, VoiceEmotion.HAPPY, VoiceEmotion.SURPRISE, VoiceEmotion.LAUGHING -> 0.14f
            VoiceEmotion.SAD, VoiceEmotion.CRYING, VoiceEmotion.WHISPER -> -0.18f
            VoiceEmotion.SERIOUS -> -0.05f
            else -> 0f
        }
        val artDelta = ((plan.articulation - 1.0f) + emotionPresenceBoost).coerceIn(-0.34f, 0.42f)
        val presenceAlpha = onePoleAlpha(2200f, sampleRate)

        // 4. Sample-rate-invariant warmth/brightness tilt (~650 Hz pivot, identical across 8k/22k/48kHz!)
        val tiltLpAlpha = onePoleAlpha(650f, sampleRate)
        val toneTilt = plan.effectiveToneWarmth.coerceIn(-0.9f, 0.9f)

        // 5. Emotion- & character-specific texture (NOT a single robotic sine wave!)
        val isElder = plan.profile.ageBand in setOf(VoiceAgeBand.ELDER_MAN, VoiceAgeBand.ELDER_WOMAN)
        val isCrying = plan.emotion == VoiceEmotion.CRYING
        val isWhisper = plan.emotion == VoiceEmotion.WHISPER
        val isLaughing = plan.emotion == VoiceEmotion.LAUGHING
        val isFearNervous = plan.emotion in setOf(VoiceEmotion.FEAR, VoiceEmotion.NERVOUS)
        val isShoutAngry = plan.emotion in setOf(VoiceEmotion.SHOUTING, VoiceEmotion.ANGRY)
        val isRobot = plan.profile.personalityHint.contains("রোবট") ||
            plan.profile.personalityHint.contains("robot", ignoreCase = true) ||
            plan.profile.voiceId.contains("robot", ignoreCase = true)

        val breathNoiseGain = if (isWhisper) 0.055f else if (isCrying) 0.015f else 0f
        val gritDrive = when (plan.emotion) {
            VoiceEmotion.SHOUTING -> 1.45f
            VoiceEmotion.ANGRY -> 1.25f
            else -> 1.0f
        }

        // 6. Feed-forward early reflection delay tap (zero recursive ringing)
        val reflMix = plan.earlyReflectionMix.coerceIn(0f, 0.28f)
        val reflDelaySamples = if (reflMix > 0.001f && plan.earlyReflectionDelayMs > 0) {
            ((plan.earlyReflectionDelayMs / 1000f) * sampleRate).toInt().coerceIn(1, sampleRate / 4)
        } else 0

        var lpState = 0f
        var tiltState = 0f
        var bodyState = 0f
        var presenceState = 0f
        var breathLp = 0f
        val breathAlpha = onePoleAlpha(2800f, sampleRate)
        var rng = (plan.profile.fingerprintSeed xor 0x5A3C9E1) and 0x7FFFFFFF
        val gain = (plan.gainScale * (0.86f + 0.14f * plan.effectiveEnergy)).coerceIn(0.28f, 1.32f)
        val phraseSeedPhase = (abs(plan.profile.fingerprintSeed % 11) * 0.23)

        for (i in pcm.indices) {
            val raw = pcm[i].takeIf { it.isFinite() } ?: 0f

            // 2-band vocal-tract formant shaping (age/gender timbre identity independent of pitch)
            val formanted = f2Filter.process(f1Filter.process(raw))

            // Low-mid resonance body
            bodyState += (formanted - bodyState) * bodyAlpha
            val withBody = formanted + bodyState * (resNorm * 0.55f)

            // Presence / articulation crispness
            presenceState += (withBody - presenceState) * presenceAlpha
            val presenceBand = withBody - presenceState
            val withArt = withBody + presenceBand * (artDelta * 0.42f)

            // Tone warmth tilt (sample-rate invariant)
            tiltState += (withArt - tiltState) * tiltLpAlpha
            val highs = withArt - tiltState
            val tilted = withArt + highs * (toneTilt * 0.28f) - tiltState * (toneTilt * 0.16f)

            // Optional controlled vocal grit for angry/shouting delivery
            val driven = if (gritDrive > 1.01f) {
                val x = tilted * gritDrive
                kotlin.math.tanh(x.toDouble()).toFloat()
            } else tilted

            // Low-pass distance / whisper / sad shaping
            lpState += (driven - lpState) * alphaLp

            // Optional whisper / tearful air layer modulated by input envelope
            val breathLayer = if (breathNoiseGain > 0f) {
                rng = (rng * 1103515245 + 12345) and 0x7FFFFFFF
                val white = (rng.toFloat() / 0x3FFFFFFF.toFloat()) - 1f
                breathLp += (white - breathLp) * breathAlpha
                breathLp * breathNoiseGain * (0.28f + abs(raw) * 1.35f).coerceAtMost(1.25f)
            } else 0f

            val tSec = i.toDouble() * dt
            val frac = (tSec / totalSec).coerceIn(0.0, 1.0)

            // Natural phrase-arc prosody (gentle rise + mid-flow + taper; flat ONLY for robot!)
            val phraseEnv = if (isRobot) {
                1f
            } else {
                val arch = 0.94 + 0.08 * kotlin.math.sin(frac * PI)
                val drift = 0.025 * kotlin.math.sin(2.0 * PI * 0.85 * tSec + phraseSeedPhase)
                (arch + drift).toFloat()
            }

            // Emotion / age texture envelopes
            val textureMul = when {
                isCrying -> (1.0 + 0.16 * kotlin.math.sin(2.0 * PI * 5.4 * tSec) - 0.07 * kotlin.math.sin(2.0 * PI * 1.9 * tSec)).toFloat()
                isLaughing -> (0.86 + 0.24 * kotlin.math.abs(kotlin.math.sin(2.0 * PI * 2.6 * tSec))).toFloat()
                isFearNervous -> (1.0 + 0.09 * kotlin.math.sin(2.0 * PI * 6.8 * tSec) * kotlin.math.sin(2.0 * PI * 2.3 * tSec)).toFloat()
                isElder -> (1.0 + 0.065 * kotlin.math.sin(2.0 * PI * 4.3 * tSec)).toFloat()
                isShoutAngry -> 1.04f
                else -> 1f
            }

            filtered[i] = (lpState + breathLayer) * gain * phraseEnv * textureMul
        }

        for (i in filtered.indices) {
            var shaped = filtered[i]
            if (reflDelaySamples > 0 && i >= reflDelaySamples) {
                shaped += filtered[i - reflDelaySamples] * reflMix
            }
            out[i] = when {
                shaped > 0.92f -> 0.92f + 0.07f * (1f - exp(-(shaped - 0.92f)))
                shaped < -0.92f -> -0.92f - 0.07f * (1f - exp(-(-shaped - 0.92f)))
                else -> shaped
            }.coerceIn(-0.99f, 0.99f)
        }
        return out
    }

    /**
     * Reads a synthesized 16-bit PCM WAV file (mono or stereo), applies [applyDeliveryDsp],
     * and atomically rewrites it preserving sample rate so real-device TTS WAV playback
     * immediately carries distinct character resonance, articulation, emotion, and context.
     */
    fun applyDeliveryDspToWavFile(wavFile: java.io.File, plan: VoiceDeliveryPlan): Result<Float> = runCatching {
        require(wavFile.exists() && wavFile.length() > 44L) { "WAV file missing or empty" }
        val bytes = wavFile.readBytes()
        require(
            bytes.size > 44 &&
                String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE"
        ) { "Unsupported WAV container" }
        val bb = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var channels = 1
        var sampleRate = 22050
        var bitsPerSample = 16
        var audioFormat = 1
        var dataOffset = -1
        var dataSize = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val sz = bb.getInt(pos + 4).toLong() and 0xFFFFFFFFL
            val body = pos + 8
            if (id == "fmt " && body + 16 <= bytes.size) {
                audioFormat = bb.getShort(body).toInt() and 0xFFFF
                channels = (bb.getShort(body + 2).toInt() and 0xFFFF).coerceAtLeast(1)
                sampleRate = bb.getInt(body + 4).coerceAtLeast(8000)
                bitsPerSample = bb.getShort(body + 14).toInt() and 0xFFFF
            } else if (id == "data") {
                dataOffset = body
                dataSize = if (sz > 0L && body + sz <= bytes.size) sz.toInt() else (bytes.size - body).coerceAtLeast(0)
                break
            }
            val next = body + sz + (sz and 1L)
            if (next <= pos || next > bytes.size) break
            pos = next.toInt()
        }
        require(audioFormat == 1 && bitsPerSample == 16 && dataOffset >= 0 && dataSize >= 2) {
            "Only 16-bit PCM WAV supported for voice DSP baking"
        }
        val frameCount = dataSize / (2 * channels)
        val mono = FloatArray(frameCount)
        for (i in 0 until frameCount) {
            var sum = 0f
            for (c in 0 until channels) {
                val sampleIdx = dataOffset + (i * channels + c) * 2
                sum += bb.getShort(sampleIdx).toFloat() / 32768f
            }
            mono[i] = sum / channels
        }
        val processed = applyDeliveryDsp(mono, sampleRate, plan)
        val outSize = 44 + processed.size * 2
        val outBuf = java.nio.ByteBuffer.allocate(outSize).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        outBuf.put("RIFF".toByteArray(Charsets.US_ASCII))
        outBuf.putInt(outSize - 8)
        outBuf.put("WAVE".toByteArray(Charsets.US_ASCII))
        outBuf.put("fmt ".toByteArray(Charsets.US_ASCII))
        outBuf.putInt(16)
        outBuf.putShort(1.toShort())
        outBuf.putShort(1.toShort())
        outBuf.putInt(sampleRate)
        outBuf.putInt(sampleRate * 2)
        outBuf.putShort(2.toShort())
        outBuf.putShort(16.toShort())
        outBuf.put("data".toByteArray(Charsets.US_ASCII))
        outBuf.putInt(processed.size * 2)
        for (s in processed) {
            val v = (s * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            outBuf.putShort(v.toShort())
        }
        val tmp = java.io.File(wavFile.parentFile, "${wavFile.name}.dsp.tmp")
        tmp.writeBytes(outBuf.array())
        if (!tmp.renameTo(wavFile)) {
            wavFile.writeBytes(outBuf.array())
            tmp.delete()
        }
        (processed.size.toFloat() / sampleRate.toFloat()).coerceAtLeast(0.1f)
    }
}
