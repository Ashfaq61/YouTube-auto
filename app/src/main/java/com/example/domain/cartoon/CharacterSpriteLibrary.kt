package com.example.domain.cartoon

import com.example.data.local.AssetLicenseEntity
import com.example.data.local.CartoonCharacterEntity

enum class MouthViseme {
    CLOSED,
    SMALL_OPEN,
    WIDE_OPEN,
    SMILE,
    O_SHAPE
}

enum class EyeExpression {
    NORMAL,
    BLINK,
    HAPPY,
    SURPRISED,
    SAD,
    WISE
}

enum class CharacterPose {
    IDLE,
    WALKING,
    TALKING,
    WAVING,
    JUMPING
}

data class CharacterSpriteRig(
    val characterKey: String,
    val displayNameUrdu: String,
    val role: String,
    val primaryColorRgb: Int,
    val secondaryColorRgb: Int,
    val skinOrFurRgb: Int,
    val outfitStyle: String,
    val headgearStyle: String,
    val isAnimal: Boolean,
    val defaultVoicePitch: Float,
    val defaultVoiceRate: Float,
    val licenseType: String = "TOON_PILOT_ORIGINAL_CC0",
    val cheekTintRgb: Int = 0xFFFF8A80.toInt(),
    val noseTintRgb: Int = 0xFFE57373.toInt(),
    val layerNames: List<String> = listOf(
        "shadow",
        "back_arm_or_tail",
        "legs",
        "torso_outfit",
        "head",
        "ears_or_beard",
        "eyes_brows",
        "mouth_viseme",
        "front_arm",
        "headgear"
    )
)

object CharacterSpriteLibrary {
    const val LICENSE_ORIGINAL = "TOON_PILOT_ORIGINAL_CC0"
    val silentComedyDefaultTrio = listOf("ali_kid", "sara_kid", "chacha_mian")

    val builtInRigs: List<CharacterSpriteRig> = listOf(
        CharacterSpriteRig(
            characterKey = "chacha_mian",
            displayNameUrdu = "چچا میاں",
            role = "Elder",
            primaryColorRgb = 0xFF2E7D32.toInt(),
            secondaryColorRgb = 0xFFFFCA28.toInt(),
            skinOrFurRgb = 0xFFFFDBAC.toInt(),
            outfitStyle = "KURTA_WAISTCOAT",
            headgearStyle = "PAGRI",
            isAnimal = false,
            defaultVoicePitch = 0.88f,
            defaultVoiceRate = 0.90f
        ),
        CharacterSpriteRig(
            characterKey = "ali_kid",
            displayNameUrdu = "علی",
            role = "Kid",
            primaryColorRgb = 0xFF1565C0.toInt(),
            secondaryColorRgb = 0xFFFF7043.toInt(),
            skinOrFurRgb = 0xFFFFE0BD.toInt(),
            outfitStyle = "KURTA_WAISTCOAT",
            headgearStyle = "TOPI",
            isAnimal = false,
            defaultVoicePitch = 1.18f,
            defaultVoiceRate = 1.0f
        ),
        CharacterSpriteRig(
            characterKey = "sara_kid",
            displayNameUrdu = "سارہ",
            role = "Kid",
            primaryColorRgb = 0xFFC2185B.toInt(),
            secondaryColorRgb = 0xFF26A69A.toInt(),
            skinOrFurRgb = 0xFFFFE0BD.toInt(),
            outfitStyle = "FROCK_DUPATTA",
            headgearStyle = "BOW",
            isAnimal = false,
            defaultVoicePitch = 1.24f,
            defaultVoiceRate = 1.0f
        ),
        CharacterSpriteRig(
            characterKey = "sheru_lion",
            displayNameUrdu = "شیرو",
            role = "Animal",
            primaryColorRgb = 0xFFE65100.toInt(),
            secondaryColorRgb = 0xFFFFB300.toInt(),
            skinOrFurRgb = 0xFFFFCC80.toInt(),
            outfitStyle = "FUR_MANE",
            headgearStyle = "NONE",
            isAnimal = true,
            defaultVoicePitch = 0.85f,
            defaultVoiceRate = 0.92f
        ),
        CharacterSpriteRig(
            characterKey = "billo_cat",
            displayNameUrdu = "بلو بلی",
            role = "Animal",
            primaryColorRgb = 0xFF7B1FA2.toInt(),
            secondaryColorRgb = 0xFFE1BEE7.toInt(),
            skinOrFurRgb = 0xFFF5F5F5.toInt(),
            outfitStyle = "FUR_STRIPES",
            headgearStyle = "BOW",
            isAnimal = true,
            defaultVoicePitch = 1.30f,
            defaultVoiceRate = 1.05f
        ),
        CharacterSpriteRig(
            characterKey = "mithu_parrot",
            displayNameUrdu = "مٹھو طوطا",
            role = "Animal",
            primaryColorRgb = 0xFF43A047.toInt(),
            secondaryColorRgb = 0xFFE53935.toInt(),
            skinOrFurRgb = 0xFF66BB6A.toInt(),
            outfitStyle = "FEATHERS",
            headgearStyle = "CREST",
            isAnimal = true,
            defaultVoicePitch = 1.35f,
            defaultVoiceRate = 1.08f
        ),
        CharacterSpriteRig(
            characterKey = "original_boy_hero",
            displayNameUrdu = "نیو بوائے (Hero Boy)",
            role = "Kid",
            primaryColorRgb = 0xFF1E56A0.toInt(),
            secondaryColorRgb = 0xFFFBC02D.toInt(),
            skinOrFurRgb = 0xFFFAD3B2.toInt(),
            outfitStyle = "HOODIE_DENIM_SNEAKERS",
            headgearStyle = "TOUSLED_CHESTNUT_HAIR",
            isAnimal = false,
            defaultVoicePitch = 1.15f,
            defaultVoiceRate = 1.0f
        )
    )

    fun findRig(key: String): CharacterSpriteRig {
        val clean = key.trim().lowercase()
        return builtInRigs.firstOrNull { it.characterKey == clean } ?: builtInRigs.first()
    }

    fun fromEntity(entity: CartoonCharacterEntity): CharacterSpriteRig {
        val base = builtInRigs.firstOrNull { it.characterKey == entity.characterKey }
        val primary = parseHexColorOrDefault(entity.primaryColorHex, base?.primaryColorRgb ?: 0xFF1565C0.toInt())
        val secondary = parseHexColorOrDefault(entity.secondaryColorHex, base?.secondaryColorRgb ?: 0xFFFFCA28.toInt())
        return CharacterSpriteRig(
            characterKey = entity.characterKey,
            displayNameUrdu = entity.displayNameUrdu,
            role = entity.role,
            primaryColorRgb = primary,
            secondaryColorRgb = secondary,
            skinOrFurRgb = base?.skinOrFurRgb ?: 0xFFFFE0BD.toInt(),
            outfitStyle = entity.outfitStyle.ifBlank { base?.outfitStyle ?: "KURTA_WAISTCOAT" },
            headgearStyle = entity.headgearStyle.ifBlank { base?.headgearStyle ?: "NONE" },
            isAnimal = entity.role.equals("Animal", ignoreCase = true),
            defaultVoicePitch = entity.voicePitch,
            defaultVoiceRate = entity.voiceRate,
            licenseType = entity.licenseType
        )
    }

    fun defaultEntities(channelId: Long = 0L): List<CartoonCharacterEntity> {
        return builtInRigs.map { rig ->
            CartoonCharacterEntity(
                channelId = channelId,
                characterKey = rig.characterKey,
                displayNameUrdu = rig.displayNameUrdu,
                role = rig.role,
                primaryColorHex = String.format("#%08X", rig.primaryColorRgb),
                secondaryColorHex = String.format("#%08X", rig.secondaryColorRgb),
                outfitStyle = rig.outfitStyle,
                headgearStyle = rig.headgearStyle,
                voicePitch = rig.defaultVoicePitch,
                voiceRate = rig.defaultVoiceRate,
                licenseType = rig.licenseType,
                isBuiltIn = true
            )
        }
    }

    fun defaultAssetLicenses(channelId: Long = 0L): List<AssetLicenseEntity> {
        val rigLicenses = builtInRigs.map { rig ->
            AssetLicenseEntity(
                channelId = channelId,
                assetKey = "rig:${rig.characterKey}",
                assetType = "CHARACTER_RIG",
                licenseType = LICENSE_ORIGINAL,
                ownerVerified = true,
                attributionNotes = "Original Toon Pilot procedural 2D layered vector rig (${rig.displayNameUrdu})"
            )
        }
        val engineLicenses = listOf(
            AssetLicenseEntity(
                channelId = channelId,
                assetKey = "audio:speech_formant_synth",
                assetType = "VOICE_TTS",
                licenseType = LICENSE_ORIGINAL,
                ownerVerified = true,
                attributionNotes = "On-device procedural audio / Android system TextToSpeech"
            ),
            AssetLicenseEntity(
                channelId = channelId,
                assetKey = "bg:procedural_2d_scenes",
                assetType = "BACKGROUND",
                licenseType = LICENSE_ORIGINAL,
                ownerVerified = true,
                attributionNotes = "Original Toon Pilot procedural parallax 2D backdrops"
            ),
            AssetLicenseEntity(
                channelId = channelId,
                assetKey = "sfx:chime_chimes",
                assetType = "SFX",
                licenseType = LICENSE_ORIGINAL,
                ownerVerified = true,
                attributionNotes = "Original Toon Pilot synthesized chime/transition SFX"
            )
        )
        return rigLicenses + engineLicenses
    }

    fun silentComedyAssetLicenses(channelId: Long = 0L): List<AssetLicenseEntity> {
        val base = builtInRigs.filter { it.characterKey in silentComedyDefaultTrio }.map { rig ->
            AssetLicenseEntity(
                channelId = channelId,
                assetKey = "rig:${rig.characterKey}",
                assetType = "CHARACTER_RIG",
                licenseType = LICENSE_ORIGINAL,
                ownerVerified = true,
                attributionNotes = "Original Toon Pilot 2D comedic rig (${rig.displayNameUrdu}) | Author: Toon Pilot Studio | URL: app://toon-pilot/CharacterSpriteLibrary | Date: 2026-12-06 | Monetized YouTube: ALLOWED"
            )
        }
        return base + listOf(
            AssetLicenseEntity(
                channelId = channelId,
                assetKey = "music:procedural_comedy_loops_v1",
                assetType = "MUSIC",
                licenseType = LICENSE_ORIGINAL,
                ownerVerified = true,
                attributionNotes = "Author: Toon Pilot Procedural Audio Synth | URL: app://toon-pilot/SilentComedyAudioEngine | Date: 2026-12-06 | Monetized YouTube: ALLOWED"
            ),
            AssetLicenseEntity(
                channelId = channelId,
                assetKey = "sfx:procedural_slapstick_pack_v1",
                assetType = "SFX",
                licenseType = LICENSE_ORIGINAL,
                ownerVerified = true,
                attributionNotes = "Author: Toon Pilot Procedural Audio Synth | URL: app://toon-pilot/SilentComedyAudioEngine | Date: 2026-12-06 | Monetized YouTube: ALLOWED"
            ),
            AssetLicenseEntity(
                channelId = channelId,
                assetKey = "bg:painterly_desaturated_2d",
                assetType = "BACKGROUND",
                licenseType = LICENSE_ORIGINAL,
                ownerVerified = true,
                attributionNotes = "Original Toon Pilot painterly desaturated 2D backdrops | Date: 2026-12-06 | Monetized YouTube: ALLOWED"
            )
        )
    }

    private fun parseHexColorOrDefault(hex: String, fallback: Int): Int {
        return try {
            val clean = hex.trim().removePrefix("#")
            when (clean.length) {
                6 -> (0xFF000000L or clean.toLong(16)).toInt()
                8 -> clean.toLong(16).toInt()
                else -> fallback
            }
        } catch (_: Exception) {
            fallback
        }
    }
}
