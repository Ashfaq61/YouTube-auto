package com.example.data.production

data class Scene(
    val sceneNumber: Int,
    val visualPrompt: String,
    val narrationUrdu: String,
    val durationSeconds: Int = 5
)

class ProductionPipeline {
    fun breakdownScriptToScenes(script: String): List<Scene> {
        val sentences = script.split(Regex("[۔?!\\n]")).filter { it.isNotBlank() }
        return sentences.mapIndexed { index, sentence ->
            Scene(
                sceneNumber = index + 1,
                visualPrompt = "2D cartoon style, vibrant colors, expressive character, scene context: $sentence",
                narrationUrdu = sentence.trim() + "۔",
                durationSeconds = 6
            )
        }
    }
}
