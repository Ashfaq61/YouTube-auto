package com.example.domain.cinematic

import org.json.JSONArray
import org.json.JSONObject
import java.util.regex.Pattern

data class FactCheckNote(
    val claimIndex: Int,
    val factText: String,
    val sourceUrl: String,
    val dateOrChronology: String,
    val isVerified: Boolean
)

data class BeatLintResult(
    val warnings: List<String>,
    val isValid: Boolean
)

object CinematicResearchAgent {

    private val FREE_LICENSE_PATTERN = Pattern.compile("public domain|^pd\\b|^pd-|cc0|cc[- ]by(?!.*\\bnc\\b)(?!.*\\bnd\\b)", Pattern.CASE_INSENSITIVE)

    fun isLicenseCommercialSafe(licenseText: String): Boolean {
        return FREE_LICENSE_PATTERN.matcher(licenseText.trim()).find()
    }

    fun lintScript(scriptJsonText: String): BeatLintResult {
        val warnings = mutableListOf<String>()
        try {
            val root = JSONObject(scriptJsonText)
            val takes = root.optJSONArray("takes") ?: JSONArray()
            var totalLines = 0
            var maxYear: Int? = null
            val firstTakeName = if (takes.length() > 0) takes.getJSONObject(0).optString("take", "T01") else ""

            for (t in 0 until takes.length()) {
                val takeObj = takes.getJSONObject(t)
                val takeName = takeObj.optString("take", "T$t")
                val lines = takeObj.optJSONArray("lines") ?: JSONArray()

                for (l in 0 until lines.length()) {
                    totalLines++
                    val line = lines.getJSONObject(l)
                    val id = line.optInt("id", totalLines)
                    val text = line.optString("text", "")
                    val spoken = line.optString("spoken", text)
                    val hero = line.optString("hero", "")
                    val typed = line.optString("typed", "")

                    val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }.size
                    if (words > 22) {
                        warnings.add("Line $id: $words words; split it (one idea per line, 4-18 recommended)")
                    }
                    if (hero.isBlank()) {
                        warnings.add("Line $id: no hero description (specify what camera focuses on)")
                    }
                    if (Pattern.compile("\\d").matcher(spoken).find()) {
                        warnings.add("Line $id: digits in spoken text $spoken; write numbers as words")
                    }

                    // Check chronology years in text
                    val yearMatcher = Pattern.compile("\\b(1[0-9]{3}|20[0-9]{2})\\b").matcher(text)
                    while (yearMatcher.find()) {
                        val yr = yearMatcher.group(1).toInt()
                        if (takeName != firstTakeName) {
                            if (maxYear != null && yr < maxYear) {
                                warnings.add("Line $id: year $yr steps back in time after $maxYear; history must move forward")
                            }
                        }
                        maxYear = if (maxYear == null) yr else maxOf(maxYear, yr)
                    }
                }
            }

            if (totalLines == 0) {
                warnings.add("Script contains no narration lines.")
            }

            return BeatLintResult(warnings = warnings, isValid = warnings.isEmpty())
        } catch (e: Exception) {
            return BeatLintResult(warnings = listOf("Invalid JSON script format: ${e.localizedMessage}"), isValid = false)
        }
    }

    fun generateDefaultScript(title: String, genre: CinematicGenre): String {
        val root = JSONObject()
        root.put("title", title)
        val takes = JSONArray()

        val t01 = JSONObject()
        t01.put("take", "T01_cold_open")
        val lines01 = JSONArray()
        val l1 = JSONObject()
        l1.put("id", 1)
        l1.put("text", "A decisive moment that changed everything.")
        l1.put("spoken", "A decisive moment that changed everything.")
        l1.put("hero", "the title set big; archival photo")
        l1.put("typed", title.uppercase())
        l1.put("gap_after", 0.8)
        lines01.put(l1)
        t01.put("lines", lines01)
        takes.put(t01)

        val t02 = JSONObject()
        t02.put("take", "T02_development")
        val lines02 = JSONArray()
        val l2 = JSONObject()
        l2.put("id", 2)
        l2.put("text", "Evidence emerged from contemporary records and museum archives.")
        l2.put("spoken", "Evidence emerged from contemporary records and museum archives.")
        l2.put("hero", "document recreation with highlighted phrase")
        l2.put("typed", "ARCHIVAL RECORD")
        lines02.put(l2)
        t02.put("lines", lines02)
        takes.put(t02)

        val t03 = JSONObject()
        t03.put("take", "T03_conclusion")
        val lines03 = JSONArray()
        val l3 = JSONObject()
        l3.put("id", 3)
        l3.put("text", "The true impact remains visible to this day.")
        l3.put("spoken", "The true impact remains visible to this day.")
        l3.put("hero", "final pull back to the whole board")
        l3.put("typed", "")
        l3.put("gap_after", 1.2)
        lines03.put(l3)
        t03.put("lines", lines03)
        takes.put(t03)

        root.put("takes", takes)
        val notes = JSONArray()
        notes.put("Verified primary archive record and contemporary publication record.")
        root.put("fact_notes", notes)

        return root.toString(2)
    }
}
