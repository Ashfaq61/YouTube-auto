"""Real integration & engine verification tests for Moh4696/cinematic-skill in Toon Pilot."""
import json
import pathlib
import subprocess
import sys
import tempfile
import unittest

import numpy as np
from PIL import Image
import skia

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
SCRIPTS_DIR = REPO_ROOT / "skills" / "cinematic-film" / "scripts"
SERVICE_DIR = REPO_ROOT / "service"
SAMPLE_DIR = REPO_ROOT / "sample_outputs"

sys.path.insert(0, str(SCRIPTS_DIR))
sys.path.insert(0, str(SERVICE_DIR))

import engine  # noqa: E402
import fetch_commons  # noqa: E402
import make_beats  # noqa: E402
import render as render_mod  # noqa: E402
import cinematic_server  # noqa: E402


class TestCinematicSkillIntegration(unittest.TestCase):
    def test_01_repository_structure_and_mit_license_preserved(self):
        lic = (REPO_ROOT / "LICENSE").read_text(encoding="utf-8")
        self.assertIn("MIT License", lic)
        self.assertIn("Copyright (c) 2026 exploraX", lic)
        required_scripts = [
            "engine.py", "render.py", "make_beats.py", "fetch_commons.py",
            "make_map.py", "prep_assets.py", "build_narration.py",
            "build_sfx.py", "mix_soundtrack.py", "burn_captions.py",
            "check_setup.py", "get_fonts.py", "split_takes.py",
            "tts_say.py", "captions.py", "new_project.py"
        ]
        for s in required_scripts:
            self.assertTrue((SCRIPTS_DIR / s).is_file(), f"Missing script: {s}")
        for ref in ("story.md", "film.md", "voice.md", "sound.md", "archive.md", "performance.md"):
            self.assertTrue((REPO_ROOT / "skills" / "cinematic-film" / "references" / ref).is_file())

    def test_02_skia_drawing_and_all_seven_looks(self):
        expected_looks = {"wall", "slate", "charcoal", "paper", "studio", "blueprint", "night"}
        self.assertEqual(set(engine.LOOKS.keys()), expected_looks)
        surface = skia.Surface.MakeRaster(skia.ImageInfo.MakeN32Premul(320, 180))
        with surface as cv:
            cv.clear(skia.Color(24, 20, 18))
            p = engine.paint((245, 205, 55), 1.0)
            cv.drawRect(skia.Rect.MakeXYWH(20, 20, 200, 60), p)
        arr = surface.makeImageSnapshot().toarray()
        self.assertEqual(arr.shape, (180, 320, 4))
        self.assertGreater(float(arr[:, :, :3].std()), 10.0)

    def test_03_spline_camera_interpolation_monotone(self):
        sp = engine.Spline([(0.0, 0.0), (1.0, 100.0), (2.0, 200.0), (3.0, 200.0)])
        self.assertAlmostEqual(sp(0.0), 0.0, places=3)
        mid = sp(1.5)
        self.assertTrue(100.0 <= mid <= 200.0)
        # Hold region stays within tight bounds (no wild overshoot)
        self.assertLessEqual(abs(sp(2.5) - 200.0), 5.0)

    def test_04_geomap_bounds_culling_and_projection(self):
        fake_map = {
            "regions": {
                "Ohio": [[[0.0, 0.0], [0.08, 0.0], [0.08, 0.08], [0.0, 0.08]]]
            },
            "neighbors": {},
            "places": {"Dayton": [0.04, 0.04]}
        }
        gmap = engine.GeoMap(fake_map, K=60000, look="explainer")
        x, y = gmap.place("Dayton")
        self.assertAlmostEqual(x, 2400.0, places=2)
        self.assertAlmostEqual(y, 2400.0, places=2)
        res = engine.Res(scale=0.5)
        b = gmap.bounds(res)
        self.assertIsNotNone(b)
        self.assertLess(b.left(), b.right())
        self.assertLess(b.top(), b.bottom())

    def test_05_wikimedia_license_filter_rejects_nonfree_and_nc_nd(self):
        is_free = lambda s: bool(fetch_commons.FREE.search(s or ""))
        self.assertTrue(is_free("Public domain"))
        self.assertTrue(is_free("PD-US"))
        self.assertTrue(is_free("CC0"))
        self.assertTrue(is_free("CC BY 4.0"))
        self.assertTrue(is_free("CC BY-SA 3.0"))
        self.assertFalse(is_free("CC BY-NC 4.0"))
        self.assertFalse(is_free("CC BY-NC-SA 4.0"))
        self.assertFalse(is_free("CC BY-ND 4.0"))
        self.assertFalse(is_free("All rights reserved"))
        self.assertFalse(is_free("Fair use"))

    def test_06_beat_table_linter_catches_chronology_digits_and_missing_hero(self):
        bad_script = {
            "title": "Lint Test",
            "takes": [
                {"take": "T01_open", "lines": [
                    {"id": 1, "text": "In 1900 it began.", "spoken": "In nineteen hundred it began.", "hero": "title", "typed": "1900"}
                ]},
                {"take": "T02_next", "lines": [
                    {"id": 2, "text": "In 1930 it progressed.", "spoken": "In nineteen thirty it progressed.", "hero": "stage", "typed": ""},
                    {"id": 3, "text": "In 1910 something happened earlier.", "spoken": "In 1910 something happened.", "hero": "", "typed": ""}
                ]}
            ]
        }
        with tempfile.TemporaryDirectory() as tmp:
            proj = pathlib.Path(tmp) / "lint_proj"
            proj.mkdir(parents=True, exist_ok=True)
            (proj / "script.json").write_text(json.dumps(bad_script), encoding="utf-8")
            subprocess.run([sys.executable, str(SCRIPTS_DIR / "make_beats.py"), "--project", str(proj)], check=True)
            beats = (proj / "beats.md").read_text(encoding="utf-8")
            self.assertIn("1910 steps back in time after 1930", beats)
            self.assertIn("no hero", beats)
            self.assertIn("digits in the spoken text", beats)

    def test_07_memory_aware_auto_workers_allocation(self):
        w_hd = render_mod.auto_workers(1920, 1080)
        w_4k = render_mod.auto_workers(3840, 2160)
        self.assertGreaterEqual(w_hd, 1)
        self.assertGreaterEqual(w_4k, 1)
        self.assertLessEqual(w_4k, w_hd)

    def test_08_end_to_end_silent_template_sfx_mix_render_and_strip(self):
        """Render a short 3s silent explainer slice from the template via Skia + FFmpeg and inspect frames."""
        with tempfile.TemporaryDirectory() as tmp:
            proj = pathlib.Path(tmp) / "coffee_test"
            rc = subprocess.run([
                sys.executable, str(SCRIPTS_DIR / "new_project.py"), str(proj)
            ], capture_output=True, text=True)
            self.assertEqual(rc.returncode, 0, rc.stderr)

            # Build silent timing (no voice / no subtitle mode) + prep textures + cues + SFX + mix
            cinematic_server.build_silent_narration(proj, duration_sec=6.0)
            subprocess.run([sys.executable, str(SCRIPTS_DIR / "prep_assets.py"), "--project", str(proj)], check=True)
            subprocess.run([sys.executable, str(SCRIPTS_DIR / "render.py"), "--project", str(proj), "--cues"], check=True)
            subprocess.run([sys.executable, str(SCRIPTS_DIR / "build_sfx.py"), "--project", str(proj)], check=True)
            subprocess.run([sys.executable, str(SCRIPTS_DIR / "mix_soundtrack.py"), "--project", str(proj)], check=True)
            subprocess.run([
                sys.executable, str(SCRIPTS_DIR / "render.py"),
                "--project", str(proj), "--t0", "0", "--t1", "3.0",
                "--size", "640x360", "--workers", "1",
                "--audio", "audio/mix.m4a", "--out", "out/test_3s.mp4"
            ], check=True)
            subprocess.run([
                sys.executable, str(SCRIPTS_DIR / "render.py"),
                "--project", str(proj), "--strip", "0.2:2.8:4", "--size", "640x360"
            ], check=True)

            mp4 = proj / "out" / "test_3s.mp4"
            self.assertTrue(mp4.is_file())
            self.assertGreater(mp4.stat().st_size, 10_000)

            probe = json.loads(subprocess.check_output([
                "ffprobe", "-v", "error", "-show_entries", "format=duration",
                "-show_entries", "stream=width,height,codec_name", "-of", "json", str(mp4)
            ], text=True))
            self.assertAlmostEqual(float(probe["format"]["duration"]), 3.0, delta=0.15)
            vstream = [s for s in probe["streams"] if s.get("width")][0]
            self.assertEqual((vstream["width"], vstream["height"]), (640, 360))

            strips = list((proj / "out" / "probe").glob("strip_*.jpg"))
            self.assertTrue(strips, "Expected contact sheet strip JPG")
            im = np.asarray(Image.open(strips[0]).convert("RGB"))
            self.assertGreater(float(im.std()), 15.0, "Contact sheet frames appear blank")

    def test_09_rendered_30s_sample_mp4_and_contact_sheet_verified(self):
        mp4 = SAMPLE_DIR / "wright_flyer_30s_draft.mp4"
        sheet = SAMPLE_DIR / "wright_flyer_30s_contact_sheet.jpg"
        credits = SAMPLE_DIR / "wright_flyer_credits.md"
        srt = SAMPLE_DIR / "wright_flyer_30s.srt"
        self.assertTrue(mp4.is_file(), "30s sample MP4 missing")
        self.assertTrue(sheet.is_file(), "30s contact sheet missing")
        self.assertTrue(credits.is_file(), "Credits markdown missing")
        self.assertTrue(srt.is_file(), "SRT captions missing")

        probe = json.loads(subprocess.check_output([
            "ffprobe", "-v", "error", "-show_entries", "format=duration",
            "-show_entries", "stream=width,height,codec_name", "-of", "json", str(mp4)
        ], text=True))
        self.assertGreaterEqual(float(probe["format"]["duration"]), 29.9)
        vstream = [s for s in probe["streams"] if s.get("width")][0]
        self.assertEqual((vstream["width"], vstream["height"]), (1280, 720))

        arr = np.asarray(Image.open(sheet).convert("RGB"))
        self.assertGreater(float(arr.std()), 20.0)
        self.assertIn("John T. Daniels", credits.read_text(encoding="utf-8"))

    def test_10_server_health_endpoint_contract(self):
        caps = cinematic_server.check_capabilities()
        self.assertTrue(caps["ok"])
        self.assertTrue(caps["skiaAvailable"])
        self.assertTrue(caps["ffmpegAvailable"])
        self.assertEqual(caps["spendUsd"], 0.0)


if __name__ == "__main__":
    unittest.main()
