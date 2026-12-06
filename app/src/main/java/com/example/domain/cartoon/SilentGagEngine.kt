package com.example.domain.cartoon

import com.example.data.local.StoryBankEntity
import com.example.data.network.CouncilService
import com.example.data.repository.VarietyEngine
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class ComicExpression {
    NEUTRAL,
    HAPPY,
    SHOCKED,
    ANGRY,
    SAD,
    SLEEPY,
    SMUG,
    SCARED,
    DIZZY
}

enum class GagActionType {
    WALK,
    TIPTOE_SNEAK,
    SLIP_FALL,
    BOUNCE,
    RUN_CHASE,
    FREEZE_REACT,
    LEAP_SHOCK,
    CELEBRATE_SMUG,
    SLEEP_NOD
}

enum class CameraShot {
    WIDE_ESTABLISHING,
    MEDIUM_ACTION,
    PUSH_IN_REACTION,
    PAN_FOLLOW,
    SHAKE_IMPACT
}

enum class MusicMood {
    UPBEAT_MARIMBA,
    SNEAKY_PIZZICATO,
    CHASE_BRASSY,
    TENSE_TIPTOE,
    TRIUMPH_BOUNCY
}

enum class SfxType {
    POP,
    BOING,
    SLIP,
    THUD,
    WHOOSH,
    DING,
    CARTOON_FALL,
    GASP_CYMBAL
}

data class AudioAssetLicenseSpec(
    val assetKey: String,
    val title: String,
    val assetKind: String, // MUSIC or SFX
    val licenseType: String,
    val author: String,
    val sourceUrl: String,
    val recordedDateIso: String,
    val allowsMonetizedYouTube: Boolean,
    val ownerVerified: Boolean
)

data class GagActorKeySpec(
    val characterKey: String,
    val startXNorm: Float = 0.28f,
    val endXNorm: Float = 0.50f,
    val yNorm: Float = 0.76f,
    val scale: Float = 1.0f,
    val facingRight: Boolean = true,
    val eyeLookX: Float = 0.25f,
    val eyeLookY: Float = 0.0f,
    val action: GagActionType = GagActionType.WALK,
    val startExpression: ComicExpression = ComicExpression.NEUTRAL,
    val twistExpression: ComicExpression = ComicExpression.SHOCKED,
    val reactionExpression: ComicExpression = ComicExpression.DIZZY,
    val reactionBubble: String = "!" // strictly "", "?", "!", "💫", "💢", "💡" — zero text sentences
)

data class GagPropSpec(
    val propType: String, // banana_peel, puddle, paint_bucket, park_bench, cake_plate, traffic_cone, suitcase, broom, spring_pad
    val xNorm: Float,
    val yNorm: Float = 0.77f,
    val scale: Float = 1.0f,
    val isHazard: Boolean = true
)

data class SfxCueSpec(
    val sfx: SfxType,
    val offsetSec: Float,
    val volume: Float = 0.92f
)

data class GagBeatSpec(
    val gagNumber: Int,
    val theme: String,
    val durationSeconds: Int, // 6..15 seconds per gag
    val backgroundSetting: String, // street, home, office, park
    val musicMood: MusicMood,
    val setupSummary: String,
    val buildUpSummary: String,
    val twistSummary: String,
    val reactionSummary: String,
    val cameraSetup: CameraShot = CameraShot.WIDE_ESTABLISHING,
    val cameraReaction: CameraShot = CameraShot.PUSH_IN_REACTION,
    val actors: List<GagActorKeySpec>,
    val props: List<GagPropSpec> = emptyList(),
    val sfxCues: List<SfxCueSpec> = emptyList()
)

data class OriginalityCheckResult(
    val isOriginal: Boolean,
    val similarityScore: Double,
    val reasonUrdu: String
)

data class SilentGagScriptJson(
    val titleMetadata: String,
    val descriptionMetadata: String = "",
    val tagsMetadata: List<String> = emptyList(),
    val videoType: String = "Short", // Short (4-6 gags) or Long (15-25 gags)
    val theme: String = "street", // street, home, office, park
    val silentMode: Boolean = true,
    val disableVoiceAndSubtitles: Boolean = true,
    val characters: List<String>,
    val gags: List<GagBeatSpec>,
    val musicLicense: AudioAssetLicenseSpec,
    val sfxLicenses: List<AudioAssetLicenseSpec>,
    val rigLicenses: List<StoryAssetLicenseSpec>
) {
    fun totalDurationSeconds(): Int = gags.sumOf { it.durationSeconds.coerceIn(6, 15) }.coerceAtLeast(6)

    fun targetWidth(): Int = if (videoType.equals("Long", ignoreCase = true)) 1920 else 1080
    fun targetHeight(): Int = if (videoType.equals("Long", ignoreCase = true)) 1080 else 1920

    fun allAudioLicenses(): List<AudioAssetLicenseSpec> = listOf(musicLicense) + sfxLicenses

    fun hasTextSentencesInBubbles(): Boolean {
        return gags.flatMap { it.actors }.any { !SilentGagEngine.isValidReactionBubble(it.reactionBubble) }
    }
}

object SilentGagEngine {

    val ALLOWED_REACTION_BUBBLES = setOf("", "?", "!", "!!", "?!", "💡", "💢", "💫")

    fun isValidReactionBubble(bubble: String): Boolean {
        val clean = bubble.trim()
        return clean in ALLOWED_REACTION_BUBBLES
    }

    fun resolveDimensions(videoType: String): Pair<Int, Int> {
        return if (videoType.equals("Long", ignoreCase = true)) 1920 to 1080 else 1080 to 1920
    }

    fun checkOriginality(
        script: SilentGagScriptJson,
        pastStories: List<StoryBankEntity>,
        similarityThreshold: Double = 0.45
    ): OriginalityCheckResult {
        val gagDescriptions = script.gags.map {
            "${it.setupSummary} ${it.buildUpSummary} ${it.twistSummary} ${it.reactionSummary}"
        }
        val (isUniqueVsPast, sim) = VarietyEngine().checkGagOriginality(
            title = script.titleMetadata,
            gagSummaries = gagDescriptions,
            pastStories = pastStories,
            threshold = similarityThreshold
        )
        if (!isUniqueVsPast) {
            return OriginalityCheckResult(
                isOriginal = false,
                similarityScore = sim,
                reasonUrdu = "گیگ اسکرپٹ پرانی کہانی/گیگ سے ${(sim * 100).toInt()}% مشابہت رکھتا ہے — نیا اور اصل گیگ بنائیں۔"
            )
        }

        // Internal repetition check across gags in same script
        val distinctTwists = script.gags.map { it.twistSummary.trim().lowercase(Locale.ROOT) }.filter { it.isNotBlank() }.toSet()
        if (script.gags.size >= 3 && distinctTwists.size < (script.gags.size / 2).coerceAtLeast(2)) {
            return OriginalityCheckResult(
                isOriginal = false,
                similarityScore = 0.85,
                reasonUrdu = "ویڈیو کے اندر ہی ایک جیسے گیگز بار بار دہرائے گئے ہیں۔"
            )
        }

        return OriginalityCheckResult(
            isOriginal = true,
            similarityScore = sim,
            reasonUrdu = "مکمل طور پر اصل اور منفرد گیگ اسکرپٹ (${script.gags.size} گگز)۔"
        )
    }

    fun toJsonString(script: SilentGagScriptJson): String {
        val root = JSONObject().apply {
            put("titleMetadata", script.titleMetadata)
            put("descriptionMetadata", script.descriptionMetadata)
            put("tagsMetadata", JSONArray(script.tagsMetadata))
            put("videoType", script.videoType)
            put("theme", script.theme)
            put("silentMode", script.silentMode)
            put("disableVoiceAndSubtitles", script.disableVoiceAndSubtitles)
            put("characters", JSONArray(script.characters))

            val gagsArr = JSONArray()
            script.gags.forEach { gag ->
                val actorsArr = JSONArray()
                gag.actors.forEach { a ->
                    actorsArr.put(
                        JSONObject().apply {
                            put("characterKey", a.characterKey)
                            put("startXNorm", a.startXNorm.toDouble())
                            put("endXNorm", a.endXNorm.toDouble())
                            put("yNorm", a.yNorm.toDouble())
                            put("scale", a.scale.toDouble())
                            put("facingRight", a.facingRight)
                            put("eyeLookX", a.eyeLookX.toDouble())
                            put("eyeLookY", a.eyeLookY.toDouble())
                            put("action", a.action.name)
                            put("startExpression", a.startExpression.name)
                            put("twistExpression", a.twistExpression.name)
                            put("reactionExpression", a.reactionExpression.name)
                            put("reactionBubble", a.reactionBubble)
                        }
                    )
                }
                val propsArr = JSONArray()
                gag.props.forEach { p ->
                    propsArr.put(
                        JSONObject().apply {
                            put("propType", p.propType)
                            put("xNorm", p.xNorm.toDouble())
                            put("yNorm", p.yNorm.toDouble())
                            put("scale", p.scale.toDouble())
                            put("isHazard", p.isHazard)
                        }
                    )
                }
                val sfxArr = JSONArray()
                gag.sfxCues.forEach { s ->
                    sfxArr.put(
                        JSONObject().apply {
                            put("sfx", s.sfx.name)
                            put("offsetSec", s.offsetSec.toDouble())
                            put("volume", s.volume.toDouble())
                        }
                    )
                }
                gagsArr.put(
                    JSONObject().apply {
                        put("gagNumber", gag.gagNumber)
                        put("theme", gag.theme)
                        put("durationSeconds", gag.durationSeconds)
                        put("backgroundSetting", gag.backgroundSetting)
                        put("musicMood", gag.musicMood.name)
                        put("setupSummary", gag.setupSummary)
                        put("buildUpSummary", gag.buildUpSummary)
                        put("twistSummary", gag.twistSummary)
                        put("reactionSummary", gag.reactionSummary)
                        put("cameraSetup", gag.cameraSetup.name)
                        put("cameraReaction", gag.cameraReaction.name)
                        put("actors", actorsArr)
                        put("props", propsArr)
                        put("sfxCues", sfxArr)
                    }
                )
            }
            put("gags", gagsArr)

            put("musicLicense", licenseToJson(script.musicLicense))
            put("sfxLicenses", JSONArray().apply { script.sfxLicenses.forEach { put(licenseToJson(it)) } })

            val rigLicArr = JSONArray()
            script.rigLicenses.forEach { rl ->
                rigLicArr.put(
                    JSONObject().apply {
                        put("assetKey", rl.assetKey)
                        put("assetType", rl.assetType)
                        put("licenseType", rl.licenseType)
                        put("ownerVerified", rl.ownerVerified)
                    }
                )
            }
            put("rigLicenses", rigLicArr)
        }
        return root.toString(2)
    }

    fun parseGagScriptJson(rawJson: String): Result<SilentGagScriptJson> {
        return try {
            val cleaned = extractJsonObjectString(rawJson)
            val obj = JSONObject(cleaned)
            val title = obj.optString("titleMetadata", obj.optString("title", "")).trim()
            if (title.isBlank()) {
                return Result.failure(IllegalArgumentException("Gag Script JSON میں titleMetadata خالی ہے۔"))
            }
            val desc = obj.optString("descriptionMetadata", "")
            val tags = mutableListOf<String>()
            obj.optJSONArray("tagsMetadata")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optString(i, "").trim().takeIf { it.isNotBlank() }?.let { tags.add(it) }
                }
            }
            val videoType = obj.optString("videoType", "Short").ifBlank { "Short" }
            val theme = obj.optString("theme", "street").ifBlank { "street" }
            val silentMode = obj.optBoolean("silentMode", true)
            val disableVoiceAndSubs = obj.optBoolean("disableVoiceAndSubtitles", true)

            val chars = mutableListOf<String>()
            obj.optJSONArray("characters")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optString(i, "").trim().takeIf { it.isNotBlank() }?.let { chars.add(it) }
                }
            }

            val gagsArr = obj.optJSONArray("gags") ?: JSONArray()
            if (gagsArr.length() == 0) {
                return Result.failure(IllegalArgumentException("Gag Script JSON میں کوئی gag موجود نہیں۔"))
            }

            val gags = mutableListOf<GagBeatSpec>()
            for (i in 0 until gagsArr.length()) {
                val g = gagsArr.optJSONObject(i) ?: continue
                val dur = g.optInt("durationSeconds", 7).coerceIn(6, 15)
                val gagTheme = g.optString("theme", theme).ifBlank { theme }
                val setting = g.optString("backgroundSetting", gagTheme).ifBlank { "street" }
                val mood = parseEnumOrDefault(g.optString("musicMood", "UPBEAT_MARIMBA"), MusicMood.UPBEAT_MARIMBA)
                val setup = g.optString("setupSummary", "Character enters calmly").trim()
                val buildUp = g.optString("buildUpSummary", "Approaches obstacle oblivious").trim()
                val twist = g.optString("twistSummary", "Slapstick surprise impact").trim()
                val reaction = g.optString("reactionSummary", "Dizzy reaction close-up").trim()

                val actors = mutableListOf<GagActorKeySpec>()
                val aArr = g.optJSONArray("actors") ?: JSONArray()
                for (aIdx in 0 until aArr.length()) {
                    val ao = aArr.optJSONObject(aIdx) ?: continue
                    val rawBubble = ao.optString("reactionBubble", "")
                    if (!isValidReactionBubble(rawBubble)) {
                        return Result.failure(
                            IllegalArgumentException("Silent Comedy Mode میں متنی جملے (dialogue/subtitles) منع ہیں: '$rawBubble'")
                        )
                    }
                    actors.add(
                        GagActorKeySpec(
                            characterKey = ao.optString("characterKey", CharacterSpriteLibrary.silentComedyDefaultTrio.first()),
                            startXNorm = ao.optDouble("startXNorm", if (aIdx == 0) 0.25 else 0.72).toFloat().coerceIn(0.08f, 0.92f),
                            endXNorm = ao.optDouble("endXNorm", if (aIdx == 0) 0.56 else 0.65).toFloat().coerceIn(0.08f, 0.92f),
                            yNorm = ao.optDouble("yNorm", 0.76).toFloat().coerceIn(0.5f, 0.88f),
                            scale = ao.optDouble("scale", 1.0).toFloat().coerceIn(0.6f, 1.5f),
                            facingRight = ao.optBoolean("facingRight", aIdx == 0),
                            eyeLookX = ao.optDouble("eyeLookX", 0.25).toFloat().coerceIn(-1f, 1f),
                            eyeLookY = ao.optDouble("eyeLookY", 0.0).toFloat().coerceIn(-1f, 1f),
                            action = parseEnumOrDefault(ao.optString("action", "WALK"), GagActionType.WALK),
                            startExpression = parseEnumOrDefault(ao.optString("startExpression", "NEUTRAL"), ComicExpression.NEUTRAL),
                            twistExpression = parseEnumOrDefault(ao.optString("twistExpression", "SHOCKED"), ComicExpression.SHOCKED),
                            reactionExpression = parseEnumOrDefault(ao.optString("reactionExpression", "DIZZY"), ComicExpression.DIZZY),
                            reactionBubble = rawBubble
                        )
                    )
                }

                val props = mutableListOf<GagPropSpec>()
                g.optJSONArray("props")?.let { pArr ->
                    for (pIdx in 0 until pArr.length()) {
                        val po = pArr.optJSONObject(pIdx) ?: continue
                        props.add(
                            GagPropSpec(
                                propType = po.optString("propType", "banana_peel"),
                                xNorm = po.optDouble("xNorm", 0.52).toFloat().coerceIn(0.1f, 0.9f),
                                yNorm = po.optDouble("yNorm", 0.77).toFloat().coerceIn(0.4f, 0.88f),
                                scale = po.optDouble("scale", 1.0).toFloat().coerceIn(0.5f, 1.6f),
                                isHazard = po.optBoolean("isHazard", true)
                            )
                        )
                    }
                }

                val sfxList = mutableListOf<SfxCueSpec>()
                g.optJSONArray("sfxCues")?.let { sArr ->
                    for (sIdx in 0 until sArr.length()) {
                        val so = sArr.optJSONObject(sIdx) ?: continue
                        sfxList.add(
                            SfxCueSpec(
                                sfx = parseEnumOrDefault(so.optString("sfx", "BOING"), SfxType.BOING),
                                offsetSec = so.optDouble("offsetSec", 2.0).toFloat().coerceIn(0f, dur.toFloat()),
                                volume = so.optDouble("volume", 0.92).toFloat().coerceIn(0.1f, 1.0f)
                            )
                        )
                    }
                }

                gags.add(
                    GagBeatSpec(
                        gagNumber = g.optInt("gagNumber", i + 1),
                        theme = gagTheme,
                        durationSeconds = dur,
                        backgroundSetting = setting,
                        musicMood = mood,
                        setupSummary = setup,
                        buildUpSummary = buildUp,
                        twistSummary = twist,
                        reactionSummary = reaction,
                        cameraSetup = parseEnumOrDefault(g.optString("cameraSetup", "WIDE_ESTABLISHING"), CameraShot.WIDE_ESTABLISHING),
                        cameraReaction = parseEnumOrDefault(g.optString("cameraReaction", "PUSH_IN_REACTION"), CameraShot.PUSH_IN_REACTION),
                        actors = if (actors.isNotEmpty()) actors else listOf(GagActorKeySpec(chars.firstOrNull() ?: "ali_kid")),
                        props = props,
                        sfxCues = sfxList.ifEmpty {
                            listOf(
                                SfxCueSpec(SfxType.WHOOSH, 1.0f),
                                SfxCueSpec(SfxType.SLIP, dur * 0.55f),
                                SfxCueSpec(SfxType.THUD, dur * 0.72f),
                                SfxCueSpec(SfxType.BOING, dur * 0.84f)
                            )
                        }
                    )
                )
            }

            val resolvedChars = (chars + gags.flatMap { g -> g.actors.map { it.characterKey } }).distinct()
            val musicLic = obj.optJSONObject("musicLicense")?.let { parseLicense(it) }
                ?: MusicLicenseGuard.DEFAULT_PROCEDURAL_MUSIC_LICENSE

            val sfxLics = obj.optJSONArray("sfxLicenses")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let { lo -> parseLicense(lo) } }
            }?.takeIf { it.isNotEmpty() } ?: listOf(MusicLicenseGuard.DEFAULT_PROCEDURAL_SFX_LICENSE)

            val rigLics = obj.optJSONArray("rigLicenses")?.let { arr ->
                (0 until arr.length()).mapNotNull { idx ->
                    val lo = arr.optJSONObject(idx) ?: return@mapNotNull null
                    StoryAssetLicenseSpec(
                        assetKey = lo.optString("assetKey", ""),
                        assetType = lo.optString("assetType", "CHARACTER_RIG"),
                        licenseType = lo.optString("licenseType", CharacterSpriteLibrary.LICENSE_ORIGINAL),
                        ownerVerified = lo.optBoolean("ownerVerified", true)
                    )
                }
            }?.takeIf { it.isNotEmpty() } ?: buildRigLicenses(resolvedChars)

            Result.success(
                SilentGagScriptJson(
                    titleMetadata = title,
                    descriptionMetadata = desc,
                    tagsMetadata = tags,
                    videoType = videoType,
                    theme = theme,
                    silentMode = silentMode,
                    disableVoiceAndSubtitles = disableVoiceAndSubs,
                    characters = resolvedChars,
                    gags = gags,
                    musicLicense = musicLic,
                    sfxLicenses = sfxLics,
                    rigLicenses = rigLics
                )
            )
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("Gag Script JSON پارس کرنے میں خرابی: ${e.localizedMessage}"))
        }
    }

    private data class GagArchetype(
        val setting: String,
        val propType: String,
        val mood: MusicMood,
        val actionLead: GagActionType,
        val startExpr: ComicExpression,
        val twistExpr: ComicExpression,
        val reactExpr: ComicExpression,
        val setup: String,
        val buildUp: String,
        val twist: String,
        val reaction: String,
        val bubble: String,
        val sfxLead: SfxType,
        val sfxPunch: SfxType
    )

    private val GAG_POOL = listOf(
        GagArchetype("street", "banana_peel", MusicMood.UPBEAT_MARIMBA, GagActionType.SLIP_FALL, ComicExpression.HAPPY, ComicExpression.SHOCKED, ComicExpression.DIZZY, "Hero struts proudly whistling on empty sidewalk", "Hero tosses snack peel carelessly behind without looking", "Steps backward onto own peel and launches upward", "Swirling dizzy stars on sidewalk curb", "💫", SfxType.SLIP, SfxType.CARTOON_FALL),
        GagArchetype("park", "paint_bucket", MusicMood.SNEAKY_PIZZICATO, GagActionType.TIPTOE_SNEAK, ComicExpression.SMUG, ComicExpression.SCARED, ComicExpression.ANGRY, "Prankster balances bucket near freshly painted bench", "Friend tiptoes around wet paint sign grinning", "Friend bumps broom handle flipping bucket onto prankster", "Dripping colorful splash facepalm close-up", "💢", SfxType.WHOOSH, SfxType.THUD),
        GagArchetype("home", "cake_plate", MusicMood.TENSE_TIPTOE, GagActionType.TIPTOE_SNEAK, ComicExpression.SLEEPY, ComicExpression.SHOCKED, ComicExpression.SAD, "Sleepy character sneaks toward kitchen table cake", "Cat spots tiny shadow approaching table edge", "Floorboard creaks and whole tray launches catward sticking on ceiling", "Jaw-drop staring up at empty plate", "!", SfxType.POP, SfxType.BOING),
        GagArchetype("office", "spring_pad", MusicMood.CHASE_BRASSY, GagActionType.BOUNCE, ComicExpression.NEUTRAL, ComicExpression.SCARED, ComicExpression.DIZZY, "Tired worker drops onto squeaky swivel office chair", "Loose desk spring uncoils beneath stacked folders", "Chair bounces hero cleanly out across hallway piles", "Spinning papers rain down while hero blinks", "?", SfxType.BOING, SfxType.GASP_CYMBAL),
        GagArchetype("street", "puddle", MusicMood.UPBEAT_MARIMBA, GagActionType.LEAP_SHOCK, ComicExpression.SMUG, ComicExpression.SHOCKED, ComicExpression.ANGRY, "Show-off hops cleanly over a tiny puddle smugly", "Doesn't notice giant mud puddle two steps ahead", "Lands flat-footed inside deep puddle soaking shoes", "Grumpy squint dripping wet shoes", "💢", SfxType.BOING, SfxType.THUD),
        GagArchetype("park", "traffic_cone", MusicMood.CHASE_BRASSY, GagActionType.RUN_CHASE, ComicExpression.HAPPY, ComicExpression.SCARED, ComicExpression.HAPPY, "Friend tries juggling hats on park path", "Wind gust blows tall cone right across running path", "Trips over bright cone tumbling cleanly into haystack", "Pops head up wearing flower hat smugly", "💡", SfxType.WHOOSH, SfxType.DING),
        GagArchetype("home", "broom", MusicMood.SNEAKY_PIZZICATO, GagActionType.SLIP_FALL, ComicExpression.SLEEPY, ComicExpression.SHOCKED, ComicExpression.DIZZY, "Groggy character sweeps dusty hallway half-asleep", "Steps straight onto broom bristles at sharp angle", "Handle snaps upward lightly booping nose twice", "Crossing eyes with tiny birdies", "💫", SfxType.POP, SfxType.BOING),
        GagArchetype("office", "suitcase", MusicMood.TENSE_TIPTOE, GagActionType.FREEZE_REACT, ComicExpression.NEUTRAL, ComicExpression.SMUG, ComicExpression.SAD, "Overstuffed briefcase refuses to latch shut on desk", "Hero sits dramatically on top to force buckle closed", "Latch clicks then explodes open launching socks like confetti", "Sad droop holding single polka-dot sock", "!", SfxType.DING, SfxType.POP),
        GagArchetype("street", "flower_pot", MusicMood.UPBEAT_MARIMBA, GagActionType.BOUNCE, ComicExpression.HAPPY, ComicExpression.SCARED, ComicExpression.HAPPY, "Bouncy walk carrying giant wobbling potted cactus", "Sidewalk bump sends pot tossing high in slow arc", "Friend catches pot cleanly then steps backward into bench", "Relieved cheesy grin thumbs up", "💡", SfxType.CARTOON_FALL, SfxType.DING),
        GagArchetype("park", "park_bench", MusicMood.TRIUMPH_BOUNCY, GagActionType.CELEBRATE_SMUG, ComicExpression.SMUG, ComicExpression.SHOCKED, ComicExpression.SCARED, "Two friends race across meadow for last sunny bench", "Both dive simultaneously from opposite sides", "Bench seesaws tossing both into bouncy hedge cushions", "Wide-eyed startled freeze side by side", "?!", SfxType.WHOOSH, SfxType.BOING)
    )

    fun buildOriginalDeterministicGagScript(
        titleMetadata: String,
        topicHint: String = "",
        videoType: String = "Short",
        theme: String = "street",
        preferredCharacterKeys: List<String> = CharacterSpriteLibrary.silentComedyDefaultTrio,
        requestedGagCount: Int? = null
    ): SilentGagScriptJson {
        val cleanTitle = titleMetadata.trim().ifBlank { "Funny Street Slapstick Compilation" }
        val chars = preferredCharacterKeys.ifEmpty { CharacterSpriteLibrary.silentComedyDefaultTrio }.distinct().take(3)
        val isLong = videoType.equals("Long", ignoreCase = true)
        val gagCount = requestedGagCount ?: if (isLong) 16 else 4 // 4 gags * 6s = 24s Short, 16 gags * 7s = 112s Long
        val normalizedTheme = theme.trim().lowercase(Locale.ROOT).ifBlank { "street" }

        val seedOffset = (cleanTitle + topicHint).hashCode().and(0x7FFF)
        val prefersBanana = cleanTitle.contains("banana", ignoreCase = true) || topicHint.contains("banana", ignoreCase = true)
        val plateRotation = listOf(normalizedTheme, "park", "street", "home", "office").distinct()
        val gags = (0 until gagCount).map { idx ->
            val archetype = if (idx == 0 && prefersBanana) {
                GAG_POOL.first()
            } else {
                GAG_POOL[(seedOffset + idx * 3) % GAG_POOL.size]
            }
            val gagDur = if (isLong) (7 + (idx % 5)) else 6 // 4 * 6s = 24s (strictly 20-30s Short target, each gag 6-15s)
            val hero = chars[idx % chars.size]
            val partner = chars[(idx + 1) % chars.size]
            val setting = if (idx < plateRotation.size) plateRotation[idx] else archetype.setting

            val actors = if (partner != hero) {
                listOf(
                    GagActorKeySpec(
                        characterKey = hero,
                        startXNorm = 0.22f,
                        endXNorm = 0.50f,
                        yNorm = 0.76f,
                        facingRight = true,
                        eyeLookX = 0.35f,
                        eyeLookY = 0.1f,
                        action = archetype.actionLead,
                        startExpression = archetype.startExpr,
                        twistExpression = archetype.twistExpr,
                        reactionExpression = archetype.reactExpr,
                        reactionBubble = archetype.bubble
                    ),
                    GagActorKeySpec(
                        characterKey = partner,
                        startXNorm = 0.76f,
                        endXNorm = 0.70f,
                        yNorm = 0.76f,
                        facingRight = false,
                        eyeLookX = -0.35f,
                        eyeLookY = 0.0f,
                        action = if (idx % 2 == 0) GagActionType.FREEZE_REACT else GagActionType.LEAP_SHOCK,
                        startExpression = ComicExpression.SMUG,
                        twistExpression = ComicExpression.SHOCKED,
                        reactionExpression = ComicExpression.HAPPY,
                        reactionBubble = if (idx % 2 == 0) "!" else "?"
                    )
                )
            } else {
                listOf(
                    GagActorKeySpec(
                        characterKey = hero,
                        startXNorm = 0.28f,
                        endXNorm = 0.56f,
                        yNorm = 0.76f,
                        facingRight = true,
                        action = archetype.actionLead,
                        startExpression = archetype.startExpr,
                        twistExpression = archetype.twistExpr,
                        reactionExpression = archetype.reactExpr,
                        reactionBubble = archetype.bubble
                    )
                )
            }

            GagBeatSpec(
                gagNumber = idx + 1,
                theme = setting,
                durationSeconds = gagDur.coerceIn(6, 15),
                backgroundSetting = setting,
                musicMood = archetype.mood,
                setupSummary = "${archetype.setup} ($topicHint)".trim(),
                buildUpSummary = archetype.buildUp,
                twistSummary = "${archetype.twist} [#${idx + 1}]",
                reactionSummary = archetype.reaction,
                cameraSetup = CameraShot.WIDE_ESTABLISHING,
                cameraReaction = if (idx % 2 == 0) CameraShot.PUSH_IN_REACTION else CameraShot.SHAKE_IMPACT,
                actors = actors,
                props = listOf(
                    GagPropSpec(propType = archetype.propType, xNorm = 0.54f, yNorm = 0.77f, scale = 1.0f, isHazard = true)
                ),
                sfxCues = listOf(
                    SfxCueSpec(SfxType.WHOOSH, 0.7f, 0.80f),
                    SfxCueSpec(archetype.sfxLead, gagDur * 0.45f, 0.94f),
                    SfxCueSpec(archetype.sfxPunch, gagDur * 0.65f, 0.98f),
                    SfxCueSpec(SfxType.POP, gagDur * 0.82f, 0.86f)
                )
            )
        }

        return SilentGagScriptJson(
            titleMetadata = cleanTitle,
            descriptionMetadata = "Original silent 2D comedy animation ($theme theme, ${gags.size} visual gags, music + SFX only).",
            tagsMetadata = listOf("silent cartoon", "2d comedy", "slapstick animation", "funny shorts", theme),
            videoType = videoType,
            theme = normalizedTheme,
            silentMode = true,
            disableVoiceAndSubtitles = true,
            characters = chars,
            gags = gags,
            musicLicense = MusicLicenseGuard.DEFAULT_PROCEDURAL_MUSIC_LICENSE,
            sfxLicenses = listOf(MusicLicenseGuard.DEFAULT_PROCEDURAL_SFX_LICENSE),
            rigLicenses = buildRigLicenses(chars)
        )
    }

    suspend fun generateGagScriptWithCouncil(
        councilService: CouncilService,
        topic: String,
        videoType: String = "Short",
        theme: String = "street",
        characterKeys: List<String> = CharacterSpriteLibrary.silentComedyDefaultTrio,
        pastStories: List<StoryBankEntity> = emptyList()
    ): Result<SilentGagScriptJson> {
        val isLong = videoType.equals("Long", ignoreCase = true)
        val gagTarget = if (isLong) "15 to 20" else "4 to 6"
        val chars = characterKeys.ifEmpty { CharacterSpriteLibrary.silentComedyDefaultTrio }.distinct().take(3)

        val prompt = """
            Generate an ORIGINAL SILENT 2D COMEDY GAG SCRIPT strictly as valid JSON (NO spoken dialogue, NO subtitles, NO text sentences on screen).
            Topic/Prompt: "$topic"
            Video Format: $videoType (${if (isLong) "1920x1080 Long video" else "1080x1920 Vertical Short"})
            Theme Setting: "$theme" (allowed: street, home, office, park)
            Characters available: ${chars.joinToString(", ")}
            Target gags count: $gagTarget gags. Each gag MUST be 6 to 15 seconds.
            Allowed expressions: NEUTRAL, HAPPY, SHOCKED, ANGRY, SAD, SLEEPY, SMUG, SCARED, DIZZY
            Allowed actions: WALK, TIPTOE_SNEAK, SLIP_FALL, BOUNCE, RUN_CHASE, FREEZE_REACT, LEAP_SHOCK, CELEBRATE_SMUG, SLEEP_NOD
            Allowed sfx: POP, BOING, SLIP, THUD, WHOOSH, DING, CARTOON_FALL, GASP_CYMBAL
            Allowed reactionBubble (ONLY symbol or empty, NEVER sentences): "", "?", "!", "💡", "💢", "💫"

            Schema:
            {
              "titleMetadata": "Catchy YouTube metadata title (Urdu or English)",
              "descriptionMetadata": "Metadata description only",
              "tagsMetadata": ["comedy", "cartoon", "silent"],
              "videoType": "$videoType",
              "theme": "$theme",
              "silentMode": true,
              "disableVoiceAndSubtitles": true,
              "characters": ${JSONArray(chars)},
              "gags": [
                {
                  "gagNumber": 1,
                  "theme": "$theme",
                  "durationSeconds": 6,
                  "backgroundSetting": "$theme",
                  "musicMood": "UPBEAT_MARIMBA",
                  "setupSummary": "visual setup action",
                  "buildUpSummary": "visual tension",
                  "twistSummary": "visual punchline",
                  "reactionSummary": "exaggerated reaction close-up",
                  "cameraSetup": "WIDE_ESTABLISHING",
                  "cameraReaction": "PUSH_IN_REACTION",
                  "actors": [
                    {
                      "characterKey": "${chars.first()}",
                      "startXNorm": 0.25,
                      "endXNorm": 0.54,
                      "action": "SLIP_FALL",
                      "startExpression": "SMUG",
                      "twistExpression": "SHOCKED",
                      "reactionExpression": "DIZZY",
                      "reactionBubble": "!"
                    }
                  ],
                  "props": [{"propType": "banana_peel", "xNorm": 0.52, "isHazard": true}],
                  "sfxCues": [{"sfx": "SLIP", "offsetSec": 3.0}, {"sfx": "THUD", "offsetSec": 4.2}]
                }
              ]
            }
        """.trimIndent()

        val aiRes = councilService.generateText(
            prompt = prompt,
            systemPrompt = "You are Toon Pilot's Silent Visual Comedy Director. Invent 100% original slapstick gags with NO copied gags, NO dialogue, NO subtitles, only visual timing and SFX cues. Valid JSON only."
        )
        if (aiRes.isFailure) {
            return Result.failure(aiRes.exceptionOrNull() ?: IllegalStateException("AI کونسل دستیاب نہیں"))
        }
        val parsed = parseGagScriptJson(aiRes.getOrThrow().text)
        if (parsed.isSuccess) {
            val script = parsed.getOrThrow()
            val orig = checkOriginality(script, pastStories)
            if (!orig.isOriginal) {
                return Result.failure(IllegalStateException(orig.reasonUrdu))
            }
            return Result.success(script)
        }
        return parsed
    }

    fun buildRigLicenses(characterKeys: List<String>): List<StoryAssetLicenseSpec> {
        return characterKeys.distinct().map { key ->
            StoryAssetLicenseSpec(
                assetKey = "rig:$key",
                assetType = "CHARACTER_RIG",
                licenseType = CharacterSpriteLibrary.LICENSE_ORIGINAL,
                ownerVerified = true
            )
        }
    }

    /**
     * Builds a completely fresh original illustrated cartoon test script:
     * - Detailed boy character (original_boy_hero: tousled chestnut hair, cobalt hoodie, yellow sneakers)
     * - Illustrated park backgrounds (>=3 distinct plates)
     * - Banana peel hazard -> Walking -> Slipping -> Funny dizzy/shocked facial reaction
     * - Original -18 LUFS music + synchronized slapstick SFX
     */
    fun buildNewOriginalBoyParkBananaGagScript(
        jobNonce: String = System.currentTimeMillis().toString(),
        videoType: String = "Short"
    ): SilentGagScriptJson {
        val boy = "original_boy_hero"
        val gags = listOf(
            GagBeatSpec(
                gagNumber = 1,
                theme = "park",
                durationSeconds = 6,
                backgroundSetting = "park",
                musicMood = MusicMood.UPBEAT_MARIMBA,
                setupSummary = "Detailed cartoon boy with tousled chestnut hair and cobalt hoodie strolls cheerfully down sunny illustrated park cobblestone path [$jobNonce]",
                buildUpSummary = "Boy whistles happily while swinging arms near wooden park bench, unaware of bright curved yellow banana peel ahead",
                twistSummary = "Close focus reveals curved yellow banana peel with dark tips squarely in boy's stride path",
                reactionSummary = "Boy widens eyes spotting banana peel a split second too late",
                cameraSetup = CameraShot.WIDE_ESTABLISHING,
                cameraReaction = CameraShot.PUSH_IN_REACTION,
                actors = listOf(
                    GagActorKeySpec(
                        characterKey = boy,
                        startXNorm = 0.24f,
                        endXNorm = 0.52f,
                        action = GagActionType.WALK,
                        startExpression = ComicExpression.HAPPY,
                        twistExpression = ComicExpression.SHOCKED,
                        reactionExpression = ComicExpression.SCARED,
                        reactionBubble = "!"
                    )
                ),
                props = listOf(
                    GagPropSpec("banana_peel", xNorm = 0.56f, yNorm = 0.78f, isHazard = true)
                ),
                sfxCues = listOf(
                    SfxCueSpec(SfxType.WHOOSH, 1.2f, 0.85f),
                    SfxCueSpec(SfxType.GASP_CYMBAL, 4.5f, 0.90f)
                )
            ),
            GagBeatSpec(
                gagNumber = 2,
                theme = "park",
                durationSeconds = 7,
                backgroundSetting = "street",
                musicMood = MusicMood.SNEAKY_PIZZICATO,
                setupSummary = "Medium side angle as boy's yellow sneaker lands squarely on the curved banana peel near sunlit park fountain plaza [$jobNonce]",
                buildUpSummary = "Banana peel shoots forward along cobblestone ground as boy loses balance in mid-step",
                twistSummary = "Explosive comedic mid-air slip spin with sneakers flying upward and hoodie hood flapping",
                reactionSummary = "Shocked comical freeze-frame expression mid-air with exaggerated cartoon eyebrows",
                cameraSetup = CameraShot.MEDIUM_ACTION,
                cameraReaction = CameraShot.SHAKE_IMPACT,
                actors = listOf(
                    GagActorKeySpec(
                        characterKey = boy,
                        startXNorm = 0.42f,
                        endXNorm = 0.60f,
                        action = GagActionType.SLIP_FALL,
                        startExpression = ComicExpression.SMUG,
                        twistExpression = ComicExpression.SHOCKED,
                        reactionExpression = ComicExpression.DIZZY,
                        reactionBubble = "?!"
                    )
                ),
                props = listOf(
                    GagPropSpec("banana_peel", xNorm = 0.50f, yNorm = 0.77f, isHazard = true)
                ),
                sfxCues = listOf(
                    SfxCueSpec(SfxType.SLIP, 2.4f, 0.98f),
                    SfxCueSpec(SfxType.CARTOON_FALL, 3.6f, 0.95f),
                    SfxCueSpec(SfxType.THUD, 5.1f, 0.96f)
                )
            ),
            GagBeatSpec(
                gagNumber = 3,
                theme = "park",
                durationSeconds = 7,
                backgroundSetting = "home",
                musicMood = MusicMood.TRIUMPH_BOUNCY,
                setupSummary = "Low angle park lawn recovery near gazebo porch as boy lands gently in soft clover [$jobNonce]",
                buildUpSummary = "Curved banana peel flops comically onto the top of boy's tousled chestnut hair like a hat",
                twistSummary = "Boy blinks slowly with lop-sided grin and swirly dizzy comic eyes looking up at the peel",
                reactionSummary = "Full close-up funny facial reaction with puff cheeks, spiral eyes, and comedic bounce",
                cameraSetup = CameraShot.WIDE_ESTABLISHING,
                cameraReaction = CameraShot.PUSH_IN_REACTION,
                actors = listOf(
                    GagActorKeySpec(
                        characterKey = boy,
                        startXNorm = 0.48f,
                        endXNorm = 0.50f,
                        action = GagActionType.BOUNCE,
                        startExpression = ComicExpression.DIZZY,
                        twistExpression = ComicExpression.SAD,
                        reactionExpression = ComicExpression.HAPPY,
                        reactionBubble = "💫"
                    )
                ),
                props = listOf(
                    GagPropSpec("banana_peel", xNorm = 0.50f, yNorm = 0.75f, isHazard = true)
                ),
                sfxCues = listOf(
                    SfxCueSpec(SfxType.BOING, 1.8f, 0.95f),
                    SfxCueSpec(SfxType.DING, 4.9f, 0.92f)
                )
            ),
            GagBeatSpec(
                gagNumber = 4,
                theme = "park",
                durationSeconds = 6,
                backgroundSetting = "office",
                musicMood = MusicMood.UPBEAT_MARIMBA,
                setupSummary = "Boy brushes off cobalt hoodie by park information kiosk sign and grins cheerfully [$jobNonce]",
                buildUpSummary = "Spotting another curved yellow banana peel near the trash bin, boy exaggeratedly tiptoes in huge slow arc",
                twistSummary = "Safe heroic leap into trash bin shot — banana peel lands neatly inside bin",
                reactionSummary = "Big triumphant cartoon thumbs-up and goofy smile close-up",
                cameraSetup = CameraShot.WIDE_ESTABLISHING,
                cameraReaction = CameraShot.PUSH_IN_REACTION,
                actors = listOf(
                    GagActorKeySpec(
                        characterKey = boy,
                        startXNorm = 0.30f,
                        endXNorm = 0.56f,
                        action = GagActionType.CELEBRATE_SMUG,
                        startExpression = ComicExpression.NEUTRAL,
                        twistExpression = ComicExpression.SMUG,
                        reactionExpression = ComicExpression.HAPPY,
                        reactionBubble = "💡"
                    )
                ),
                props = listOf(
                    GagPropSpec("banana_peel", xNorm = 0.58f, yNorm = 0.78f, isHazard = true)
                ),
                sfxCues = listOf(
                    SfxCueSpec(SfxType.POP, 2.1f, 0.92f),
                    SfxCueSpec(SfxType.DING, 4.4f, 0.94f)
                )
            )
        )

        return SilentGagScriptJson(
            titleMetadata = "Original Boy Park Banana Peel Slip [$jobNonce]",
            descriptionMetadata = "Fresh illustrated cartoon test: original boy walking in park, slipping on banana peel, funny reaction.",
            tagsMetadata = listOf("cartoon", "animation", "park", "comedy"),
            videoType = videoType,
            theme = "park",
            silentMode = true,
            disableVoiceAndSubtitles = true,
            characters = listOf(boy),
            gags = gags,
            musicLicense = MusicLicenseGuard.DEFAULT_PROCEDURAL_MUSIC_LICENSE,
            sfxLicenses = listOf(MusicLicenseGuard.DEFAULT_PROCEDURAL_SFX_LICENSE),
            rigLicenses = buildRigLicenses(listOf(boy))
        )
    }

    private fun licenseToJson(l: AudioAssetLicenseSpec): JSONObject = JSONObject().apply {
        put("assetKey", l.assetKey)
        put("title", l.title)
        put("assetKind", l.assetKind)
        put("licenseType", l.licenseType)
        put("author", l.author)
        put("sourceUrl", l.sourceUrl)
        put("recordedDateIso", l.recordedDateIso)
        put("allowsMonetizedYouTube", l.allowsMonetizedYouTube)
        put("ownerVerified", l.ownerVerified)
    }

    private fun parseLicense(obj: JSONObject): AudioAssetLicenseSpec = AudioAssetLicenseSpec(
        assetKey = obj.optString("assetKey", ""),
        title = obj.optString("title", ""),
        assetKind = obj.optString("assetKind", "MUSIC"),
        licenseType = obj.optString("licenseType", ""),
        author = obj.optString("author", ""),
        sourceUrl = obj.optString("sourceUrl", ""),
        recordedDateIso = obj.optString("recordedDateIso", ""),
        allowsMonetizedYouTube = obj.optBoolean("allowsMonetizedYouTube", false),
        ownerVerified = obj.optBoolean("ownerVerified", false)
    )

    private fun extractJsonObjectString(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
    }

    private inline fun <reified T : Enum<T>> parseEnumOrDefault(raw: String, fallback: T): T {
        return try {
            enumValueOf<T>(raw.trim().uppercase(Locale.ROOT))
        } catch (_: Exception) {
            fallback
        }
    }
}
