package com.example.domain.cartoon

import com.example.data.network.CouncilService
import org.json.JSONArray
import org.json.JSONObject

data class StoryActorSpec(
    val characterKey: String,
    val xNorm: Float = 0.5f,
    val yNorm: Float = 0.72f,
    val scale: Float = 1.0f,
    val facingRight: Boolean = true,
    val pose: CharacterPose = CharacterPose.IDLE,
    val emotion: EyeExpression = EyeExpression.NORMAL
)

data class DialogueLineSpec(
    val speakerKey: String,
    val speakerNameUrdu: String,
    val textUrdu: String,
    val emotion: EyeExpression = EyeExpression.NORMAL,
    val pitch: Float = 1.0f,
    val speechRate: Float = 0.95f
)

data class StorySceneSpec(
    val sceneNumber: Int,
    val setting: String = "village", // village, forest, home, school, night_sky
    val timeOfDay: String = "day", // day, sunset, night
    val cameraMotion: String = "bounce_follow", // static, pan_left, zoom_in, bounce_follow
    val durationSeconds: Int = 5,
    val actors: List<StoryActorSpec> = emptyList(),
    val dialogues: List<DialogueLineSpec> = emptyList(),
    val sfxTag: String = "soft_chime"
)

data class SubtitleCue(
    val sceneNumber: Int,
    val speakerKey: String,
    val speakerNameUrdu: String,
    val textUrdu: String,
    val startMs: Long,
    val endMs: Long
)

data class StoryAssetLicenseSpec(
    val assetKey: String,
    val assetType: String,
    val licenseType: String,
    val ownerVerified: Boolean
)

data class UrduStoryJson(
    val title: String,
    val moralLesson: String,
    val videoType: String = "Short", // Short or Long
    val isRtl: Boolean = true,
    val language: String = "ur-PK",
    val characters: List<String> = emptyList(),
    val scenes: List<StorySceneSpec> = emptyList(),
    val assetLicenses: List<StoryAssetLicenseSpec> = emptyList()
) {
    fun totalDurationSeconds(): Int = scenes.sumOf { it.durationSeconds.coerceAtLeast(2) }.coerceAtLeast(5)
    fun fullNarrationText(): String = scenes.flatMap { it.dialogues }.joinToString(" ") { it.textUrdu }
}

object RtlTextHelper {
    private val ARABIC_URDU_RANGE = Regex("[\\u0600-\\u06FF\\u0750-\\u077F\\uFB50-\\uFDFF\\uFE70-\\uFEFF]")

    fun containsUrduRtl(text: String): Boolean = ARABIC_URDU_RANGE.containsMatchIn(text)

    fun normalizeUrdu(text: String): String {
        return text
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(Regex("\\s+"), " ")
            .trim()
            .let { t ->
                if (t.isNotEmpty() && !t.endsWith("۔") && !t.endsWith("؟") && !t.endsWith("!")) {
                    "$t۔"
                } else {
                    t
                }
            }
    }

    fun wrapRtlLines(text: String, maxCharsPerLine: Int = 34): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        val words = clean.split(" ").filter { it.isNotBlank() }
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            if (current.isEmpty()) {
                current.append(word)
            } else if (current.length + 1 + word.length <= maxCharsPerLine) {
                current.append(' ').append(word)
            } else {
                lines.add(current.toString())
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) {
            lines.add(current.toString())
        }
        return lines
    }
}

object UrduStoryEngine {

    fun toJsonString(story: UrduStoryJson): String {
        val root = JSONObject().apply {
            put("title", story.title)
            put("moralLesson", story.moralLesson)
            put("videoType", story.videoType)
            put("isRtl", story.isRtl)
            put("language", story.language)
            put("characters", JSONArray(story.characters))

            val scenesArr = JSONArray()
            story.scenes.forEach { scene ->
                val actorsArr = JSONArray()
                scene.actors.forEach { a ->
                    actorsArr.put(
                        JSONObject().apply {
                            put("characterKey", a.characterKey)
                            put("xNorm", a.xNorm.toDouble())
                            put("yNorm", a.yNorm.toDouble())
                            put("scale", a.scale.toDouble())
                            put("facingRight", a.facingRight)
                            put("pose", a.pose.name)
                            put("emotion", a.emotion.name)
                        }
                    )
                }

                val dlgArr = JSONArray()
                scene.dialogues.forEach { d ->
                    dlgArr.put(
                        JSONObject().apply {
                            put("speakerKey", d.speakerKey)
                            put("speakerNameUrdu", d.speakerNameUrdu)
                            put("textUrdu", d.textUrdu)
                            put("emotion", d.emotion.name)
                            put("pitch", d.pitch.toDouble())
                            put("speechRate", d.speechRate.toDouble())
                        }
                    )
                }

                scenesArr.put(
                    JSONObject().apply {
                        put("sceneNumber", scene.sceneNumber)
                        put("setting", scene.setting)
                        put("timeOfDay", scene.timeOfDay)
                        put("cameraMotion", scene.cameraMotion)
                        put("durationSeconds", scene.durationSeconds)
                        put("actors", actorsArr)
                        put("dialogues", dlgArr)
                        put("sfxTag", scene.sfxTag)
                    }
                )
            }
            put("scenes", scenesArr)

            val licArr = JSONArray()
            story.assetLicenses.forEach { l ->
                licArr.put(
                    JSONObject().apply {
                        put("assetKey", l.assetKey)
                        put("assetType", l.assetType)
                        put("licenseType", l.licenseType)
                        put("ownerVerified", l.ownerVerified)
                    }
                )
            }
            put("assetLicenses", licArr)
        }
        return root.toString(2)
    }

    fun parseStoryJson(rawJson: String): Result<UrduStoryJson> {
        return try {
            val cleaned = extractJsonObjectString(rawJson)
            val obj = JSONObject(cleaned)
            val title = obj.optString("title", "").trim()
            if (title.isBlank()) {
                return Result.failure(IllegalArgumentException("کہانی کے JSON میں title خالی ہے۔"))
            }
            val moral = obj.optString("moralLesson", "اخلاقی سبق")
            val videoType = obj.optString("videoType", "Short").ifBlank { "Short" }
            val isRtl = obj.optBoolean("isRtl", true)
            val language = obj.optString("language", "ur-PK").ifBlank { "ur-PK" }

            val charsArr = obj.optJSONArray("characters") ?: JSONArray()
            val characters = mutableListOf<String>()
            for (i in 0 until charsArr.length()) {
                val ck = charsArr.optString(i, "").trim()
                if (ck.isNotBlank()) characters.add(ck)
            }

            val scenesArr = obj.optJSONArray("scenes") ?: JSONArray()
            if (scenesArr.length() == 0) {
                return Result.failure(IllegalArgumentException("کہانی کے JSON میں کوئی scene موجود نہیں۔"))
            }

            val scenes = mutableListOf<StorySceneSpec>()
            for (i in 0 until scenesArr.length()) {
                val sObj = scenesArr.optJSONObject(i) ?: continue
                val sceneNum = sObj.optInt("sceneNumber", i + 1)
                val setting = sObj.optString("setting", "village").ifBlank { "village" }
                val timeOfDay = sObj.optString("timeOfDay", "day").ifBlank { "day" }
                val cameraMotion = sObj.optString("cameraMotion", "bounce_follow").ifBlank { "bounce_follow" }
                val dur = sObj.optInt("durationSeconds", 5).coerceIn(2, 60)
                val sfxTag = sObj.optString("sfxTag", "soft_chime")

                val actorsArr = sObj.optJSONArray("actors") ?: JSONArray()
                val actors = mutableListOf<StoryActorSpec>()
                for (aIdx in 0 until actorsArr.length()) {
                    val aObj = actorsArr.optJSONObject(aIdx) ?: continue
                    val key = aObj.optString("characterKey", "ali_kid").ifBlank { "ali_kid" }
                    actors.add(
                        StoryActorSpec(
                            characterKey = key,
                            xNorm = aObj.optDouble("xNorm", if (aIdx == 0) 0.34 else 0.68).toFloat().coerceIn(0.1f, 0.9f),
                            yNorm = aObj.optDouble("yNorm", 0.72).toFloat().coerceIn(0.4f, 0.85f),
                            scale = aObj.optDouble("scale", 1.0).toFloat().coerceIn(0.6f, 1.5f),
                            facingRight = aObj.optBoolean("facingRight", aIdx == 0),
                            pose = parseEnumOrDefault(aObj.optString("pose", "TALKING"), CharacterPose.TALKING),
                            emotion = parseEnumOrDefault(aObj.optString("emotion", "NORMAL"), EyeExpression.NORMAL)
                        )
                    )
                }

                val dlgArr = sObj.optJSONArray("dialogues") ?: JSONArray()
                val dialogues = mutableListOf<DialogueLineSpec>()
                for (dIdx in 0 until dlgArr.length()) {
                    val dObj = dlgArr.optJSONObject(dIdx) ?: continue
                    val spKey = dObj.optString("speakerKey", actors.firstOrNull()?.characterKey ?: "chacha_mian")
                    val rig = CharacterSpriteLibrary.findRig(spKey)
                    val text = dObj.optString("textUrdu", "").trim()
                    if (text.isNotBlank()) {
                        dialogues.add(
                            DialogueLineSpec(
                                speakerKey = spKey,
                                speakerNameUrdu = dObj.optString("speakerNameUrdu", rig.displayNameUrdu).ifBlank { rig.displayNameUrdu },
                                textUrdu = text,
                                emotion = parseEnumOrDefault(dObj.optString("emotion", "NORMAL"), EyeExpression.NORMAL),
                                pitch = dObj.optDouble("pitch", rig.defaultVoicePitch.toDouble()).toFloat(),
                                speechRate = dObj.optDouble("speechRate", rig.defaultVoiceRate.toDouble()).toFloat()
                            )
                        )
                    }
                }

                scenes.add(
                    StorySceneSpec(
                        sceneNumber = sceneNum,
                        setting = setting,
                        timeOfDay = timeOfDay,
                        cameraMotion = cameraMotion,
                        durationSeconds = dur,
                        actors = if (actors.isNotEmpty()) actors else listOf(StoryActorSpec(characters.firstOrNull() ?: "ali_kid")),
                        dialogues = dialogues,
                        sfxTag = sfxTag
                    )
                )
            }

            val resolvedChars = (characters + scenes.flatMap { s -> s.actors.map { it.characterKey } }).distinct()
            val licArr = obj.optJSONArray("assetLicenses")
            val licenses = if (licArr != null && licArr.length() > 0) {
                (0 until licArr.length()).mapNotNull { idx ->
                    val lo = licArr.optJSONObject(idx) ?: return@mapNotNull null
                    StoryAssetLicenseSpec(
                        assetKey = lo.optString("assetKey", ""),
                        assetType = lo.optString("assetType", "CHARACTER_RIG"),
                        licenseType = lo.optString("licenseType", CharacterSpriteLibrary.LICENSE_ORIGINAL),
                        ownerVerified = lo.optBoolean("ownerVerified", true)
                    )
                }
            } else {
                buildDefaultLicensesForStory(resolvedChars)
            }

            Result.success(
                UrduStoryJson(
                    title = title,
                    moralLesson = moral,
                    videoType = videoType,
                    isRtl = isRtl,
                    language = language,
                    characters = resolvedChars,
                    scenes = scenes,
                    assetLicenses = licenses
                )
            )
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("Story JSON پارس کرنے میں خرابی: ${e.localizedMessage}"))
        }
    }

    fun buildFromScriptDeterministic(
        title: String,
        scriptUrdu: String,
        videoType: String = "Short",
        preferredCharacterKeys: List<String> = listOf("chacha_mian", "ali_kid")
    ): UrduStoryJson {
        val cleanTitle = title.trim().ifBlank { "سچائی کی جیت" }
        val sentences = scriptUrdu
            .split(Regex("[۔?!\\n]+"))
            .map { it.trim() }
            .filter { it.length >= 4 }
            .ifEmpty {
                listOf(
                    "ایک گاؤں میں ننھا علی اور چچا میاں رہتے تھے",
                    "علی نے ہمیشہ سچ بولنے اور دوسروں کی مدد کرنے کا وعدہ کیا",
                    "سچائی اور محنت سے ہر مشکل آسان ہو جاتی ہے"
                )
            }

        val charKeys = preferredCharacterKeys.ifEmpty { listOf("chacha_mian", "ali_kid") }
        val settings = listOf("village", "forest", "school", "home")
        val times = listOf("day", "day", "sunset", "day")
        val motions = listOf("bounce_follow", "pan_left", "zoom_in", "static")

        val sceneCount = if (videoType.equals("Long", ignoreCase = true)) {
            sentences.size.coerceIn(3, 12)
        } else {
            sentences.size.coerceIn(2, 5)
        }

        val groupedSentences = (0 until sceneCount).map { idx ->
            sentences[idx % sentences.size]
        }

        val scenes = groupedSentences.mapIndexed { idx, line ->
            val primaryKey = charKeys[idx % charKeys.size]
            val secondaryKey = charKeys.getOrElse((idx + 1) % charKeys.size) { primaryKey }
            val primaryRig = CharacterSpriteLibrary.findRig(primaryKey)

            val actors = if (primaryKey != secondaryKey) {
                listOf(
                    StoryActorSpec(
                        characterKey = primaryKey,
                        xNorm = 0.34f,
                        yNorm = 0.72f,
                        facingRight = true,
                        pose = if (idx % 2 == 0) CharacterPose.TALKING else CharacterPose.WALKING,
                        emotion = if (idx == sceneCount - 1) EyeExpression.HAPPY else EyeExpression.WISE
                    ),
                    StoryActorSpec(
                        characterKey = secondaryKey,
                        xNorm = 0.68f,
                        yNorm = 0.72f,
                        facingRight = false,
                        pose = CharacterPose.IDLE,
                        emotion = EyeExpression.NORMAL
                    )
                )
            } else {
                listOf(
                    StoryActorSpec(
                        characterKey = primaryKey,
                        xNorm = 0.50f,
                        yNorm = 0.72f,
                        facingRight = true,
                        pose = CharacterPose.TALKING,
                        emotion = EyeExpression.HAPPY
                    )
                )
            }

            val wordCount = line.split(" ").size
            val durSec = ((wordCount * 0.55f) + 2.0f).toInt().coerceIn(4, 12)

            StorySceneSpec(
                sceneNumber = idx + 1,
                setting = detectSettingFromUrdu(line, settings[idx % settings.size]),
                timeOfDay = if (line.contains("رات") || line.contains("چاند")) "night" else times[idx % times.size],
                cameraMotion = motions[idx % motions.size],
                durationSeconds = durSec,
                actors = actors,
                dialogues = listOf(
                    DialogueLineSpec(
                        speakerKey = primaryKey,
                        speakerNameUrdu = primaryRig.displayNameUrdu,
                        textUrdu = RtlTextHelper.normalizeUrdu(line),
                        emotion = if (idx == sceneCount - 1) EyeExpression.HAPPY else EyeExpression.NORMAL,
                        pitch = primaryRig.defaultVoicePitch,
                        speechRate = primaryRig.defaultVoiceRate
                    )
                ),
                sfxTag = if (idx == 0) "intro_chime" else "soft_chime"
            )
        }

        return UrduStoryJson(
            title = cleanTitle,
            moralLesson = "محنت، سچائی اور نیکی ہمیشہ کامیابی دلاتی ہے۔",
            videoType = videoType,
            isRtl = true,
            language = "ur-PK",
            characters = charKeys.distinct(),
            scenes = scenes,
            assetLicenses = buildDefaultLicensesForStory(charKeys.distinct())
        )
    }

    suspend fun generateStructuredStoryWithCouncil(
        councilService: CouncilService,
        topic: String,
        videoType: String = "Short",
        characterKeys: List<String> = listOf("chacha_mian", "ali_kid")
    ): Result<UrduStoryJson> {
        val availableChars = characterKeys.joinToString(", ") { k ->
            val rig = CharacterSpriteLibrary.findRig(k)
            "$k (${rig.displayNameUrdu}, ${rig.role})"
        }
        val targetScenes = if (videoType.equals("Long", ignoreCase = true)) "5 to 7" else "3 to 4"
        val prompt = """
            Generate a kid-safe, heartwarming 2D Urdu cartoon story strictly as valid JSON (no markdown fences, no commentary).
            Topic: "$topic"
            Format: $videoType
            Available characterKey values: $availableChars
            Required JSON schema:
            {
              "title": "Short catchy Urdu title in Urdu script",
              "moralLesson": "One-sentence Urdu moral",
              "videoType": "$videoType",
              "isRtl": true,
              "language": "ur-PK",
              "characters": ["chacha_mian", "ali_kid"],
              "scenes": [
                {
                  "sceneNumber": 1,
                  "setting": "village | forest | school | home | night_sky",
                  "timeOfDay": "day | sunset | night",
                  "cameraMotion": "bounce_follow | pan_left | zoom_in | static",
                  "durationSeconds": 5,
                  "actors": [
                    {"characterKey": "chacha_mian", "xNorm": 0.34, "yNorm": 0.72, "facingRight": true, "pose": "TALKING", "emotion": "WISE"}
                  ],
                  "dialogues": [
                    {"speakerKey": "chacha_mian", "speakerNameUrdu": "چچا میاں", "textUrdu": "اردو مکالمہ یہاں لکھیں۔", "emotion": "HAPPY"}
                  ],
                  "sfxTag": "soft_chime"
                }
              ]
            }
            Include $targetScenes scenes with natural RTL Urdu dialogues.
        """.trimIndent()

        val aiRes = councilService.generateText(
            prompt = prompt,
            systemPrompt = "You are a strict JSON generator for Toon Pilot 2D Urdu cartoons. Output only valid UTF-8 JSON."
        )
        if (aiRes.isFailure) {
            return Result.failure(aiRes.exceptionOrNull() ?: IllegalStateException("AI کونسل دستیاب نہیں"))
        }
        val raw = aiRes.getOrThrow().text
        val parsed = parseStoryJson(raw)
        if (parsed.isSuccess) return parsed

        // If AI answered in plain Urdu text despite JSON instruction, convert safely if RTL Urdu exists
        if (RtlTextHelper.containsUrduRtl(raw) && raw.length >= 25) {
            return Result.success(buildFromScriptDeterministic(topic, raw, videoType, characterKeys))
        }
        return parsed
    }

    fun buildDefaultLicensesForStory(characterKeys: List<String>): List<StoryAssetLicenseSpec> {
        val charLics = characterKeys.distinct().map { key ->
            StoryAssetLicenseSpec(
                assetKey = "rig:$key",
                assetType = "CHARACTER_RIG",
                licenseType = CharacterSpriteLibrary.LICENSE_ORIGINAL,
                ownerVerified = true
            )
        }
        return charLics + listOf(
            StoryAssetLicenseSpec("audio:speech_formant_synth", "VOICE_TTS", CharacterSpriteLibrary.LICENSE_ORIGINAL, true),
            StoryAssetLicenseSpec("bg:procedural_2d_scenes", "BACKGROUND", CharacterSpriteLibrary.LICENSE_ORIGINAL, true),
            StoryAssetLicenseSpec("sfx:chime_chimes", "SFX", CharacterSpriteLibrary.LICENSE_ORIGINAL, true)
        )
    }

    private fun detectSettingFromUrdu(text: String, fallback: String): String {
        return when {
            text.contains("جنگل") || text.contains("درخت") || text.contains("شیر") -> "forest"
            text.contains("اسکول") || text.contains("استاد") || text.contains("کتاب") -> "school"
            text.contains("گھر") || text.contains("کمرہ") || text.contains("امی") -> "home"
            text.contains("رات") || text.contains("ستارے") || text.contains("چاند") -> "night_sky"
            text.contains("گاؤں") || text.contains("باغ") -> "village"
            else -> fallback
        }
    }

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
            enumValueOf<T>(raw.trim().uppercase())
        } catch (_: Exception) {
            fallback
        }
    }
}
