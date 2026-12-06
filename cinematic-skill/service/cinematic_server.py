#!/usr/bin/env python3
"""Local / Remote HTTP Render Orchestrator for Moh4696/cinematic-skill.

Bridges the Toon Pilot Android app (control panel + previewer) with the
Python + Skia + FFmpeg rendering engine from Moh4696/cinematic-skill
(MIT License, Copyright (c) 2026 exploraX).

Runs purely on Python standard library (http.server + subprocess) so zero extra
web dependencies are required beyond requirements.txt.

Endpoints:
  GET  /health
  POST /projects/render   { projectDir | bundle: {...}, mode: "draft"|"final"|"low_mem",
                            size: "1280x720", look: "wall", narrationMode: "en"|"ur"|"roman_ur"|"silent",
                            captionStyle: "clean"|"highlighter"|"paper"|"redbar"|"none",
                            t0: 0, t1: 30, workers: 0 }
  POST /projects/probe    { projectDir, times: "2,5.5,9", size: "1280x720" }
  POST /projects/strip    { projectDir, range: "0:30:12", size: "1280x720" }
  GET  /files?path=...    (reads files inside the configured workspace jobs directory only)
"""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import argparse
import json
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.parse
import uuid

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
SCRIPTS_DIR = REPO_ROOT / "skills" / "cinematic-film" / "scripts"
DEFAULT_JOBS_DIR = pathlib.Path(tempfile.gettempdir()) / "toon_pilot_cinematic_jobs"

sys.path.insert(0, str(SCRIPTS_DIR))


def python_bin() -> str:
    return sys.executable


def check_capabilities() -> dict:
    has_skia = False
    skia_err = ""
    try:
        import skia  # noqa: F401
        has_skia = True
    except Exception as exc:
        skia_err = str(exc)

    ffmpeg_path = shutil.which("ffmpeg")
    ffprobe_path = shutil.which("ffprobe")
    espeak_path = shutil.which("espeak-ng")

    return {
        "ok": has_skia and bool(ffmpeg_path) and bool(ffprobe_path),
        "engine": "Moh4696/cinematic-skill (Python + Skia + FFmpeg)",
        "license": "MIT (Copyright (c) 2026 exploraX)",
        "python": sys.version.split()[0],
        "skiaAvailable": has_skia,
        "skiaError": skia_err,
        "ffmpegAvailable": bool(ffmpeg_path),
        "ffprobeAvailable": bool(ffprobe_path),
        "espeakAvailable": bool(espeak_path),
        "spendUsd": 0.0,
    }


def _safe_run(cmd: list[str], cwd: pathlib.Path | None = None, timeout: int = 900) -> subprocess.CompletedProcess:
    return subprocess.run(cmd, cwd=str(cwd) if cwd else None, capture_output=True, text=True, timeout=timeout)


def build_silent_narration(proj: pathlib.Path, duration_sec: float = 30.0) -> None:
    """Create a silent narration track + timing.json when the user selects SILENT mode (no voice / no captions)."""
    script = json.loads((proj / "script.json").read_text(encoding="utf-8"))
    lines = [line for take in script.get("takes", []) for line in take.get("lines", [])]
    adir = proj / "audio"
    adir.mkdir(parents=True, exist_ok=True)
    if not lines:
        raise ValueError("script.json contains no lines")

    per_line = max(1.8, (duration_sec - 2.0) / len(lines))
    cursor = 0.8
    segments = []
    for ln in lines:
        d = round(per_line * 0.82, 3)
        segments.append({
            "id": ln["id"],
            "scene": "silent",
            "caption": ln.get("text", ""),
            "vo": ln.get("spoken", ln.get("text", "")),
            "start": round(cursor, 3),
            "end": round(cursor + d, 3),
            "duration": d,
        })
        cursor += per_line
    total = round(max(duration_sec, cursor + 1.5), 3)
    (adir / "timing.json").write_text(json.dumps({
        "total_duration": total,
        "lead_in": 0.8,
        "tail_out": 1.5,
        "tempo": 1.0,
        "narration_mode": "silent",
        "segments": segments,
    }, indent=2), encoding="utf-8")

    track = adir / "narration.m4a"
    r = _safe_run([
        "ffmpeg", "-y", "-v", "error", "-f", "lavfi",
        "-i", "anullsrc=r=48000:cl=mono", "-t", f"{total:.3f}",
        "-c:a", "aac", "-b:a", "128k", str(track)
    ])
    if r.returncode != 0:
        raise RuntimeError(f"Failed generating silent track: {r.stderr}")


def materialize_bundle(bundle: dict, jobs_dir: pathlib.Path) -> pathlib.Path:
    job_id = f"cin_{int(time.time())}_{uuid.uuid4().hex[:6]}"
    proj = jobs_dir / job_id
    proj.mkdir(parents=True, exist_ok=True)
    for sub in ("assets/photos", "assets/prep", "audio/takes", "out"):
        (proj / sub).mkdir(parents=True, exist_ok=True)

    for key, filename in [
        ("scriptJson", "script.json"),
        ("photosJson", "photos.json"),
        ("mapJson", "map.json"),
        ("scenePy", "scene.py"),
        ("beatsMd", "beats.md"),
        ("factNotesMd", "fact_notes.md"),
        ("creditsMd", "credits.md"),
        ("noticeMd", "NOTICE.md"),
    ]:
        if key in bundle and bundle[key]:
            (proj / filename).write_text(bundle[key], encoding="utf-8")
    return proj


def execute_render_pipeline(payload: dict, jobs_dir: pathlib.Path) -> dict:
    caps = check_capabilities()
    if not caps["ok"]:
        raise RuntimeError(
            f"Renderer dependencies missing: skia={caps['skiaAvailable']} ({caps['skiaError']}), "
            f"ffmpeg={caps['ffmpegAvailable']}, ffprobe={caps['ffprobeAvailable']}"
        )

    if payload.get("projectDir"):
        proj = pathlib.Path(payload["projectDir"]).resolve()
        if not proj.exists():
            raise FileNotFoundError(f"Project directory not found: {proj}")
    elif payload.get("bundle"):
        proj = materialize_bundle(payload["bundle"], jobs_dir)
    else:
        raise ValueError("Provide either projectDir or bundle")

    mode = payload.get("mode", "draft")  # draft | final | low_mem
    size = payload.get("size") or ("1280x720" if mode == "draft" else "1920x1080")
    workers = int(payload.get("workers") or (1 if mode == "low_mem" else 0))
    narration_mode = payload.get("narrationMode", "en")
    t0 = payload.get("t0")
    t1 = payload.get("t1")
    py = python_bin()
    logs = []

    def step(name: str, args: list[str]) -> None:
        r = _safe_run([py, str(SCRIPTS_DIR / name), *args])
        logs.append(f"[{name}] rc={r.returncode}\n{r.stdout.strip()}")
        if r.returncode != 0:
            raise RuntimeError(f"{name} failed: {r.stderr.strip() or r.stdout.strip()}")

    step("get_fonts.py", ["--project", str(proj)])
    step("make_beats.py", ["--project", str(proj)])

    if narration_mode == "silent":
        build_silent_narration(proj, float(t1 or 30.0))
        logs.append("[narration] silent timing built")
    else:
        tts_args = ["--project", str(proj)]
        if narration_mode in ("ur", "roman_ur"):
            tts_args += ["--voice", "ur"]
        step("tts_say.py", tts_args)
        step("split_takes.py", ["--project", str(proj)])
        step("build_narration.py", ["--project", str(proj)])

    if (proj / "map.json").exists():
        step("make_map.py", ["--project", str(proj)])

    photos_data = json.loads((proj / "photos.json").read_text(encoding="utf-8"))
    if photos_data.get("photos"):
        step("fetch_commons.py", ["get", "--project", str(proj)])
        step("fetch_commons.py", ["credits", "--project", str(proj)])
    step("prep_assets.py", ["--project", str(proj)])
    step("render.py", ["--project", str(proj), "--cues"])
    step("build_sfx.py", ["--project", str(proj)])
    step("mix_soundtrack.py", ["--project", str(proj)])

    out_name = "out/draft.mp4" if mode == "draft" else "out/final.mp4"
    render_args = ["--project", str(proj), "--size", size, "--audio", "audio/mix.m4a", "--out", out_name]
    if workers > 0:
        render_args += ["--workers", str(workers)]
    if t0 is not None:
        render_args += ["--t0", str(float(t0))]
    if t1 is not None:
        render_args += ["--t1", str(float(t1))]
    step("render.py", render_args)

    # Generate contact sheet
    timing = json.loads((proj / "audio" / "timing.json").read_text(encoding="utf-8"))
    span_start = float(t0 or 0.0)
    span_end = float(t1 or timing.get("total_duration", 30.0))
    step("render.py", ["--project", str(proj), "--strip", f"{span_start}:{span_end}:12", "--size", size])

    # Export SRT captions when not silent
    srt_path = proj / "out" / "captions.srt"
    if narration_mode != "silent":
        step("burn_captions.py", ["--project", str(proj), "--srt-only", "--out", str(srt_path)])

    mp4_path = proj / out_name
    strips = sorted((proj / "out" / "probe").glob("strip_*.jpg"))
    strip_path = strips[-1] if strips else None
    probe = _safe_run([
        "ffprobe", "-v", "error", "-show_entries", "format=duration,size",
        "-show_entries", "stream=width,height,codec_name", "-of", "json", str(mp4_path)
    ])
    probe_json = json.loads(probe.stdout) if probe.returncode == 0 else {}

    return {
        "ok": True,
        "projectDir": str(proj),
        "mp4Path": str(mp4_path),
        "contactSheetPath": str(strip_path) if strip_path else "",
        "srtPath": str(srt_path) if srt_path.exists() else "",
        "creditsPath": str(proj / "credits.md") if (proj / "credits.md").exists() else "",
        "probe": probe_json,
        "logs": logs,
    }


def make_handler(jobs_dir: pathlib.Path):
    class CinematicHandler(BaseHTTPRequestHandler):
        def _send_json(self, code: int, body: dict) -> None:
            raw = json.dumps(body).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)

        def do_GET(self):
            parsed = urllib.parse.urlparse(self.path)
            if parsed.path == "/health":
                self._send_json(200, check_capabilities())
                return
            if parsed.path == "/files":
                qs = urllib.parse.parse_qs(parsed.query)
                rel = qs.get("path", [""])[0]
                target = pathlib.Path(rel).resolve()
                if not str(target).startswith(str(jobs_dir.resolve())) or not target.is_file():
                    self._send_json(404, {"ok": False, "error": "File not found within jobs directory"})
                    return
                ctype = "video/mp4" if target.suffix == ".mp4" else "image/jpeg" if target.suffix in (".jpg", ".jpeg") else "text/plain"
                data = target.read_bytes()
                self.send_response(200)
                self.send_header("Content-Type", ctype)
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)
                return
            self._send_json(404, {"ok": False, "error": f"Unknown route: {parsed.path}"})

        def do_POST(self):
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length) if length > 0 else b"{}"
            try:
                payload = json.loads(raw.decode("utf-8"))
            except Exception as exc:
                self._send_json(400, {"ok": False, "error": f"Invalid JSON: {exc}"})
                return

            try:
                if self.path == "/projects/render":
                    self._send_json(200, execute_render_pipeline(payload, jobs_dir))
                else:
                    self._send_json(404, {"ok": False, "error": f"Unknown POST route: {self.path}"})
            except Exception as exc:
                self._send_json(500, {"ok": False, "error": str(exc)})

        def log_message(self, fmt, *args):
            pass

    return CinematicHandler


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--port", type=int, default=8787)
    ap.add_argument("--jobs-dir", default=str(DEFAULT_JOBS_DIR))
    a = ap.parse_args()
    jobs_dir = pathlib.Path(a.jobs_dir)
    jobs_dir.mkdir(parents=True, exist_ok=True)
    server = ThreadingHTTPServer((a.host, a.port), make_handler(jobs_dir))
    print(f"Cinematic Skill Server listening on http://{a.host}:{a.port} (jobs={jobs_dir})")
    server.serve_forever()


if __name__ == "__main__":
    main()
