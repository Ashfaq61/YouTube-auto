package com.example.domain.freeai

import com.example.domain.cartoon.CharacterSpriteLibrary
import com.example.domain.cartoon.CharacterSpriteRig
import com.example.domain.cartoon.ComicExpression
import com.example.domain.cartoon.GagBeatSpec
import com.example.domain.cartoon.SilentGagScriptJson
import java.security.MessageDigest
import java.util.Locale

data class CharacterReferenceSpec(
    val characterKey: String,
    val displayName: String,
    val consistencySeed: Long,
    val identityToken: String,
    val styleDescriptor: String,
    val views: List<String>, // front, side, three_quarter
    val expressions: List<ComicExpression>,
    val referencePrompt: String,
    val negativePrompt: String
)

data class BackgroundPlateSpec(
    val plateKey: String,
    val setting: String,
    val paletteHint: String,
    val prompt: String
)

data class SceneShotPlanSpec(
    val gagNumber: Int,
    val shotIndex: Int,
    val shotType: String, // WIDE_ESTABLISHING, MEDIUM_ACTION, NOTICE_CLOSEUP, IMPACT_CLOSEUP
    val targetCharHeightPct: Int, // 25..38 wide, 40..50 medium, 55..70 close-up
    val durationWindowSec: Float,
    val backgroundPlateKey: String,
    val requiredProps: List<String>,
    val prompt: String
)

data class HybridProductionPlan(
    val modeUsed: String, // FREE_AI_KEYFRAME or RIG_SILENT
    val fallbackReason: String,
    val imageModelId: String,
    val videoModelId: String,
    val characterSheets: List<CharacterReferenceSpec>,
    val backgroundPlates: List<BackgroundPlateSpec>,
    val shotPlans: List<SceneShotPlanSpec>
)

/**
 * Hybrid AI Illustrated Animation Engine:
 * 1. AI Character Artist -> turnaround & 9-expression reference sheets
 * 2. AI Background Artist -> >=3 distinct painterly background plates per video
 * 3. AI Scene Artist -> gag keyframe prompts + 4-shot pacing (cut/zoom every 2-4s)
 * 4. Character Consistency Manager -> deterministic seed + identity hash lock
 */
object HybridAiCartoonEngine {

    private const val SHARED_STYLE =
        "hand-painted 2D cartoon illustration, clean dark ink linework, warm storybook cel shading, expressive big-head comedy proportions, zero text, no subtitles, no watermarks"

    private const val SHARED_NEGATIVE =
        "text, watermark, signature, blurry, photorealistic 3d, deformed hands, extra limbs, duplicate face, cropped head, letterbox bars"

    fun seedForCharacter(characterKey: String): Long {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(characterKey.trim().lowercase(Locale.ROOT).toByteArray())
        var acc = 0L
        for (i in 0 until 8) {
            acc = (acc shl 8) or (digest[i].toLong() and 0xFFL)
        }
        return (acc and 0x7FFFFFFFL).coerceAtLeast(101L)
    }

    fun buildCharacterReferenceSheet(rig: CharacterSpriteRig): CharacterReferenceSpec {
        val seed = seedForCharacter(rig.characterKey)
        val primaryHex = String.format(Locale.US, "#%06X", rig.primaryColorRgb and 0xFFFFFF)
        val secondaryHex = String.format(Locale.US, "#%06X", rig.secondaryColorRgb and 0xFFFFFF)
        val identityToken = "TPCHAR_${rig.characterKey.uppercase(Locale.ROOT)}_${seed % 10000}"
        val outfitDesc = when (rig.outfitStyle.uppercase(Locale.ROOT)) {
            "HOODIE_DENIM_SNEAKERS" -> "expressive 10-year-old cartoon boy with tousled chestnut hair, rosy cheeks, bright cobalt hoodie ($primaryHex) with warm cream collar stripe, rolled blue denim shorts, and yellow high-top sneakers ($secondaryHex)"
            "FROCK_DUPATTA" -> "bright frock ($primaryHex) with teal scarf ($secondaryHex), ${rig.headgearStyle.lowercase()} hair accessory"
            "FUR_MANE" -> "cartoon lion with warm mane ($primaryHex) and golden trim ($secondaryHex)"
            "FUR_STRIPES" -> "playful cartoon cat ($primaryHex) with ${rig.headgearStyle.lowercase()} collar ($secondaryHex)"
            else -> "traditional tunic outfit ($primaryHex) with accent vest ($secondaryHex), ${rig.headgearStyle.lowercase()}"
        }
        val prompt = buildString {
            append("$identityToken character reference turnaround sheet, ")
            append("front view, side profile view, 3/4 dynamic pose, and facial expression grid ")
            append("(neutral, happy, shocked, angry, sad, sleepy, smug, scared, dizzy), ")
            append("$outfitDesc, $SHARED_STYLE, plain studio white background")
        }
        return CharacterReferenceSpec(
            characterKey = rig.characterKey,
            displayName = rig.displayNameUrdu,
            consistencySeed = seed,
            identityToken = identityToken,
            styleDescriptor = "$outfitDesc, $SHARED_STYLE",
            views = listOf("front", "side", "three_quarter"),
            expressions = ComicExpression.entries,
            referencePrompt = prompt,
            negativePrompt = SHARED_NEGATIVE
        )
    }

    fun buildBackgroundPlatesForScript(script: SilentGagScriptJson): List<BackgroundPlateSpec> {
        val distinctSettings = script.gags.map { it.backgroundSetting.lowercase(Locale.ROOT) }.distinct().toMutableList()
        val fallbackCycle = listOf("street", "park", "home", "office")
        for (candidate in fallbackCycle) {
            if (distinctSettings.size >= 3) break
            if (candidate !in distinctSettings) distinctSettings.add(candidate)
        }
        return distinctSettings.mapIndexed { idx, setting ->
            val (plateKey, desc, palette) = when (setting) {
                "park" -> Triple(
                    "plate_park_${idx + 1}",
                    "sunny cartoon city park walkway, wooden park bench, lush bushes, soft fountain plaza, dappled foliage",
                    "soft sage green, warm cream sky, muted teal shadows"
                )
                "home" -> Triple(
                    "plate_home_${idx + 1}",
                    "cozy cartoon living room and kitchen table interior, sunlit window, patterned rug, warm wooden floorboards",
                    "warm cream, soft terracotta, honey oak"
                )
                "office" -> Triple(
                    "plate_office_${idx + 1}",
                    "quirky cartoon office hallway and swivel desk corner, tall windows, stacked folders, potted plant",
                    "cool slate blue, soft warm paper cream, muted brass"
                )
                else -> Triple(
                    "plate_street_${idx + 1}",
                    "charming cartoon neighborhood cobblestone sidewalk, bakery awning, curbstone, warm lamppost",
                    "desaturated sky blue, warm sandstone, soft charcoal curb"
                )
            }
            BackgroundPlateSpec(
                plateKey = plateKey,
                setting = setting,
                paletteHint = palette,
                prompt = "$desc, empty background plate with zero characters, vertical 9:16 framing, painterly 2D cartoon background art, $palette"
            )
        }
    }

    fun buildSceneShotPlans(
        script: SilentGagScriptJson,
        plates: List<BackgroundPlateSpec>,
        characterSheets: List<CharacterReferenceSpec>
    ): List<SceneShotPlanSpec> {
        val leadMap = characterSheets.associateBy { it.characterKey }
        val out = mutableListOf<SceneShotPlanSpec>()
        script.gags.forEachIndexed { idx, gag ->
            val plate = plates.firstOrNull { it.setting.equals(gag.backgroundSetting, ignoreCase = true) }
                ?: plates[idx % plates.size]
            val leadActor = gag.actors.firstOrNull()
            val charDesc = leadActor?.let { leadMap[it.characterKey]?.identityToken } ?: "TPCHAR_HERO"
            val props = gag.props.map { it.propType }.ifEmpty { listOf("banana_peel") }
            val propPrompt = props.joinToString(", ") { prop ->
                if (prop.contains("banana", ignoreCase = true)) {
                    "recognizable curved yellow banana peel with dark brown stem and black tips on ground"
                } else prop.replace('_', ' ')
            }
            val segDur = (gag.durationSeconds / 4f).coerceIn(1.5f, 3.8f)

            val shots = listOf(
                Triple("WIDE_ESTABLISHING", 30, "${gag.setupSummary}, wide establishing shot character fills 30% height, $propPrompt"),
                Triple("MEDIUM_ACTION", 45, "${gag.buildUpSummary}, medium action shot, approaching $propPrompt"),
                Triple("NOTICE_CLOSEUP", 62, "notice reaction close-up (62% frame height), wide shocked eyes spotting $propPrompt"),
                Triple("IMPACT_CLOSEUP", 66, "${gag.twistSummary} then ${gag.reactionSummary}, comedic close-up 66% frame height")
            )
            shots.forEachIndexed { sIdx, (shotType, heightPct, actionDesc) ->
                out.add(
                    SceneShotPlanSpec(
                        gagNumber = gag.gagNumber,
                        shotIndex = sIdx + 1,
                        shotType = shotType,
                        targetCharHeightPct = heightPct,
                        durationWindowSec = segDur,
                        backgroundPlateKey = plate.plateKey,
                        requiredProps = props,
                        prompt = "$charDesc in ${plate.setting} (${plate.plateKey}), $actionDesc, $SHARED_STYLE"
                    )
                )
            }
        }
        return out
    }

    fun buildPlan(
        script: SilentGagScriptJson,
        preferredImageModelId: String = "Tongyi-MAI/Z-Image-Turbo",
        preferredVideoModelId: String = "Wan-AI/Wan2.2-TI2V-5B",
        gpuAvailability: List<FreeQuotaStatus> = emptyList(),
        freeAiModeEnabled: Boolean = true
    ): HybridProductionPlan {
        val rigs = script.characters.map { CharacterSpriteLibrary.findRig(it) }
            .ifEmpty { CharacterSpriteLibrary.silentComedyDefaultTrio.map { CharacterSpriteLibrary.findRig(it) } }
        val sheets = rigs.map { buildCharacterReferenceSheet(it) }
        val plates = buildBackgroundPlatesForScript(script)
        val shotPlans = buildSceneShotPlans(script, plates, sheets)

        val onlineFreeGpu = gpuAvailability.firstOrNull { it.available && it.provider != FreeGpuProviderType.LOCAL_RIG_SILENT }
        val modeUsed: String
        val fallbackReason: String
        if (!freeAiModeEnabled) {
            modeUsed = "LEGACY_VECTOR_RIG"
            fallbackReason = "Explicitly switched to Legacy 2D Vector Rig Mode"
        } else if (onlineFreeGpu != null) {
            modeUsed = "FREE_AI_KEYFRAME"
            fallbackReason = ""
        } else {
            modeUsed = "FREE_AI_FAILED"
            val quotaHit = gpuAvailability.firstOrNull { it.quotaExhausted }
            fallbackReason = when {
                quotaHit != null -> ZeroSpendGuard.formatQuotaExhaustedNotice(quotaHit.provider, quotaHit.retryAfterSeconds)
                else -> "No free GPU endpoint (ComfyUI / HF ZeroGPU / Kaggle / Colab Bridge) connected — AI generation blocked (legacy fallback disabled)"
            }
        }

        val resolvedImageModel = FreeAiModelCatalog.selectBestFreeModel(
            category = AiModelCategory.IMAGE_GENERATION,
            preferredModelId = preferredImageModelId
        )?.modelId ?: "Tongyi-MAI/Z-Image-Turbo"

        val resolvedVideoModel = FreeAiModelCatalog.selectBestFreeModel(
            category = AiModelCategory.VIDEO_GENERATION,
            preferredModelId = preferredVideoModelId
        )?.modelId ?: "Wan-AI/Wan2.2-TI2V-5B"

        return HybridProductionPlan(
            modeUsed = modeUsed,
            fallbackReason = fallbackReason,
            imageModelId = resolvedImageModel,
            videoModelId = resolvedVideoModel,
            characterSheets = sheets,
            backgroundPlates = plates,
            shotPlans = shotPlans
        )
    }

    /**
     * Checks character identity consistency across gags (every gag uses registered character keys
     * with deterministic consistency seeds and valid reference sheets).
     */
    fun verifyCharacterConsistency(script: SilentGagScriptJson, plan: HybridProductionPlan): Boolean {
        val sheetKeys = plan.characterSheets.map { it.characterKey }.toSet()
        val seedsUnique = plan.characterSheets.map { it.consistencySeed }.distinct().size == plan.characterSheets.size
        val allGagActorsRegistered = script.gags.flatMap { it.actors }.all { it.characterKey in sheetKeys }
        return seedsUnique && allGagActorsRegistered && plan.backgroundPlates.size >= 3
    }
}
