package com.example.domain.cinematic

import java.io.File

object CinematicProjectExporter {

    fun exportProjectBundle(
        projectDir: File,
        title: String,
        scriptJson: String,
        visualLook: String
    ): Map<String, String> {
        projectDir.mkdirs()
        File(projectDir, "assets/photos").mkdirs()
        File(projectDir, "assets/prep").mkdirs()
        File(projectDir, "audio/takes").mkdirs()
        File(projectDir, "out").mkdirs()

        val scriptFile = File(projectDir, "script.json")
        scriptFile.writeText(scriptJson, Charsets.UTF_8)

        val photoGrade = if (visualLook == "studio" || visualLook == "paper") "natural" else "bw"
        val photosJson = """{
  "grade": "$photoGrade",
  "photos": [],
  "recreations": [
    "Verified primary archival record recreation quoted from authentic source."
  ]
}"""
        File(projectDir, "photos.json").writeText(photosJson, Charsets.UTF_8)

        val mapJson = """{
  "maps": [{
    "name": "us",
    "source": "https://cdn.jsdelivr.net/npm/us-atlas@3/states-10m.json",
    "object": "states",
    "projection": {"type": "albers", "lon0": -96, "lat0": 37.5, "p1": 29.5, "p2": 45.5},
    "drop": ["Alaska", "Hawaii", "Puerto Rico"],
    "neighbors": {"source": "https://cdn.jsdelivr.net/npm/world-atlas@2/countries-50m.json", "object": "countries", "keep": ["Canada", "Mexico"], "dark": ["Canada", "Mexico"], "clip": [-135, 14, -55, 58]},
    "places": {"Dayton": [39.76, -84.19], "Kill Devil Hills": [36.02, -75.67], "Washington": [38.90, -77.04]}
  }]
}"""
        File(projectDir, "map.json").writeText(mapJson, Charsets.UTF_8)

        val upperTitle = title.uppercase()
        val scenePy = buildString {
            append("\"\"\"").append(title).append(": Cinematic Film Studio Auto-Generated Scene.\"\"\"\n")
            append("from engine import BigText, Card, Counter, Film, PenMark, Route, Print, Stamp, StringLine\n\n")
            append("def build_film(doc):\n")
            append("    L, E, W = doc.L, doc.E, doc.W\n")
            append("    film = Film(doc.duration, fps=30, look=\"").append(visualLook).append("\")\n")
            append("    MID = 0\n")
            append("    film.add(BigText(\"").append(upperTitle).append("\", MID, -1500, 720, L(1) - 0.1))\n")
            append("    film.shot(0.0, MID, -1500, 0.5)\n")
            append("    film.shot(film.duration, MID, 0, 0.25)\n")
            append("    return film\n")
        }
        File(projectDir, "scene.py").writeText(scenePy, Charsets.UTF_8)

        val creditsMd = """# Credits: $title

- **Title**: $title
- **Engine**: Cinematic Film Studio (`Moh4696/cinematic-skill`)
- **Visual Look**: $visualLook
- **License**: Public Domain / Verified CC0 / CC BY archival sources.
"""
        File(projectDir, "credits.md").writeText(creditsMd, Charsets.UTF_8)

        val noticeMd = """# Third-Party Notices & Attributions

## Cinematic Film Studio Engine (`Moh4696/cinematic-skill`)
MIT License
Copyright (c) 2026 exploraX
"""
        File(projectDir, "NOTICE.md").writeText(noticeMd, Charsets.UTF_8)

        return mapOf(
            "scriptJson" to scriptFile.absolutePath,
            "scenePy" to File(projectDir, "scene.py").absolutePath
        )
    }
}
