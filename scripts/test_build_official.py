"""Offline tests for the local public APK packaging gate."""
import hashlib
import json
import os
import struct
import subprocess
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile
import zlib

import build_official as gate


PIN = "a1" * 32
URL = "https://feedback.example.org"
REMINDER = "https://updates.example.org"
REPORT = "Variant: debug\nSHA-256: " + ":".join(["A1"] * 32) + "\n----------\nVariant: release"
SIGNER = "Signer #1 certificate SHA-256 digest: " + PIN
BADGING = "package: name='cn.paperfly.workbench' versionCode='146' versionName='2.0.4'"
DEX = f"""
.field public static final FEEDBACK_ORIGIN:Ljava/lang/String; = "{URL}"
.field public static final REMINDER_ORIGIN:Ljava/lang/String; = "{REMINDER}"
.field public static final UPDATE_ORIGIN:Ljava/lang/String; = ""
.field public static final VERSION_NAME:Ljava/lang/String; = "2.0.4"
"""


class OfficialBuildTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name).resolve()
        self.profile = {"signer_sha256": PIN, "build_tools": "35.0.0",
                        "java_home": str(self.root), "android_home": str(self.root)}

    def test_shared_directory_works_from_primary_and_linked_worktrees(self):
        for path in [".git", str(self.root / ".git")]:
            with patch.object(gate, "ROOT", self.root if path == ".git" else self.root / "linked"), \
                 patch.object(gate, "run", return_value=path):
                self.assertEqual(self.root / ".local", gate.shared_dir())

    def test_incomplete_profile_and_bad_endpoints_fail_before_launching_gradle(self):
        local = self.root
        (local / "feedback").mkdir()
        with self.assertRaises(ValueError):
            gate.config(local)
        profile = local / "official-build.json"
        profile.write_text(json.dumps(self.profile))
        with self.assertRaises(ValueError):
            gate.config(local)
        (local / "updates").mkdir()
        (local / "updates/origin").write_text(REMINDER)
        for url in ("", "http://example.org", URL + "/path", URL + "?auth=bad", "https://key@example.org"):
            (local / "feedback/origin").write_text(url)
            with self.assertRaises(ValueError):
                gate.config(local)
        (local / "feedback/origin").write_text(URL + "\n")
        self.assertEqual((self.profile, URL, REMINDER), gate.config(local))
        for endpoint in ("", URL, "https://FEEDBACK.EXAMPLE.ORG", URL.upper(),
                         "http://example.org", REMINDER + "?x=1"):
            (local / "updates/origin").write_text(endpoint)
            with self.subTest(endpoint=endpoint), self.assertRaises(ValueError):
                gate.config(local)
        (local / "updates/origin").write_text(REMINDER)
        profile.write_text(json.dumps(dict(self.profile, signer_sha256="")))
        with self.assertRaises(ValueError):
            gate.config(local)

    def test_preflight_uses_only_the_expected_variant(self):
        gate.check_report(REPORT, PIN)
        for report in ("", REPORT.replace("debug", "release"), REPORT.replace("A1", "AA")):
            with self.assertRaises(ValueError):
                gate.check_report(report, PIN)

    def test_artifact_identity_and_channel(self):
        self.assertEqual(("2.0.4", 146), gate.verify(SIGNER, BADGING, DEX, PIN, URL, REMINDER))
        for cert, badging, dex in (
            (SIGNER.replace(PIN, "f"*64), BADGING, DEX),
            (SIGNER+"\n"+SIGNER.replace("#1", "#2"), BADGING, DEX),
            (SIGNER, BADGING.replace("workbench", "other"), DEX),
            (SIGNER, BADGING.replace("146", "144"), DEX),
            (SIGNER, BADGING.replace("2.0.4", "2.0.5"), DEX),
            (SIGNER, BADGING, DEX.replace(URL, "")),
            (SIGNER, BADGING, DEX.replace('= ""', '= "https://other.example.org"')),
            (SIGNER, BADGING, DEX.replace(URL, "https://another.example.org")),
            (SIGNER, BADGING, DEX.replace(REMINDER, URL)),
            (SIGNER, BADGING, DEX.replace(REMINDER, "")),
            (SIGNER, BADGING, ""),
        ):
            with self.assertRaises(ValueError):
                gate.verify(cert, badging, dex, PIN, URL, REMINDER)

    def test_packaging_does_not_run_on_feature_branch_or_dirty_main(self):
        for branch, dirty in (("dev", ""), ("main", " M tracked")):
            with patch.object(gate, "shared_dir"), patch.object(gate, "config", return_value=(self.profile, URL, REMINDER)), \
                 patch.object(Path, "is_file", return_value=True), patch.object(gate.os, "access", return_value=True), \
                 patch.object(gate, "run", side_effect=[branch, dirty]):
                with self.assertRaises(ValueError):
                    gate.build("package")

    def test_hidden_untracked_sources_block_packaging(self):
        def git(*args):
            subprocess.run(["git", *args], cwd=self.root, check=True, capture_output=True)
        git("init", "-b", "main")
        git("config", "status.showUntrackedFiles", "no")
        (self.root / "Extra.java").write_text("class Extra {}")
        with patch.object(gate, "ROOT", self.root), self.assertRaisesRegex(ValueError, "干净"):
            gate.release_head()

    def test_branch_changes_and_dirty_tree_block_final_export(self):
        source = self.root / "src.apk"
        source.write_bytes(b"verified")
        target = self.root / "output.apk"
        for responses in (["dev"], ["main", "?? file"], ["main", "", "new-head"]):
            with patch.object(gate, "run", side_effect=responses), self.assertRaises(ValueError):
                gate.export(source, target, "old-head")
            self.assertFalse(target.exists())
            self.assertFalse(target.with_suffix(".apk.sha256").exists())

    def test_interrupted_export_can_retry(self):
        source = self.root / "src.apk"
        source.write_bytes(b"verified")
        target = self.root / "output.apk"
        receipt = target.with_suffix(".apk.sha256")
        link = os.link
        for interrupt_after in (target, receipt):
            def interrupt(src, dest):
                link(src, dest)
                if dest == interrupt_after:
                    raise KeyboardInterrupt()
            with patch.object(gate.os, "link", side_effect=interrupt), self.assertRaises(KeyboardInterrupt):
                gate.export(source, target)
            self.assertFalse(target.exists())
            self.assertFalse(receipt.exists())
        gate.export(source, target)
        self.assertEqual(target.read_bytes(), source.read_bytes())
        self.assertTrue(receipt.exists())

    def test_conflicting_receipt_does_not_leave_an_apk(self):
        source = self.root / "src.apk"
        source.write_bytes(b"verified")
        target = self.root / "output.apk"
        receipt = target.with_suffix(".apk.sha256")
        receipt.write_text("keep")
        with self.assertRaises(ValueError):
            gate.export(source, target)
        self.assertFalse(target.exists())
        self.assertEqual(receipt.read_text(), "keep")

    def test_existing_files_never_overwritten(self):
        source = self.root / "src.apk"
        source.write_bytes(b"fixture")
        target = self.root / "target.apk"
        digest = target.with_suffix(".apk.sha256")
        target.write_bytes(b"keep")
        with self.assertRaises(ValueError):
            gate.export(source, target)
        self.assertEqual(b"keep", target.read_bytes())
        self.assertFalse(digest.exists())
        target.unlink()
        gate.export(source, target)
        self.assertEqual(hashlib.sha256(target.read_bytes()).hexdigest(), digest.read_text().split()[0])
        with self.assertRaises(ValueError):
            gate.export(source, target)
        self.assertTrue(target.exists() and digest.exists())

    def _make_apk(self, name, entry_gaps=None, signing_gap=4096, comment=b""):
        path = self.root / name
        entries = [("classes.dex", b"dex\n035\x00" + b"a" * 64),
                   ("classes2.dex", b"dex\n035\x00" + b"b" * 64),
                   ("classes3.dex", b"dex\n035\x00" + b"c" * 64)]
        gaps = entry_gaps or [0] * len(entries)
        self.assertEqual(len(entries), len(gaps))
        with zipfile.ZipFile(path, "w") as archive:
            for entry_name, payload in entries:
                archive.writestr(entry_name, payload, compress_type=zipfile.ZIP_STORED)
            archive.comment = comment
        if not any(gaps) and not signing_gap:
            return path
        raw = path.read_bytes()
        with zipfile.ZipFile(path, "r") as archive:
            offsets = [info.header_offset for info in archive.infolist()]
        eocd_offset = len(raw) - 22 - len(comment)
        _, _, _, _, _, cd_size, cd_offset, _ = struct.unpack("<IHHHHIIH", raw[eocd_offset:eocd_offset + 22])
        rebuilt = bytearray()
        shifted_offsets = []
        bounds = offsets + [cd_offset]
        for idx in range(len(entries)):
            rebuilt += b"\x00" * gaps[idx]
            shifted_offsets.append(len(rebuilt))
            rebuilt += raw[bounds[idx]:bounds[idx + 1]]
        rebuilt += b"\x00" * signing_gap
        new_cd_offset = len(rebuilt)
        cd = bytearray(raw[cd_offset:eocd_offset])
        pos = 0
        for idx in range(len(entries)):
            sig, _, _, _, _, _, _, _, _, _, name_len, extra_len, comment_len = struct.unpack("<IHHHHHHIIIHHH", cd[pos:pos + 34])
            self.assertEqual(0x02014B50, sig)
            cd[pos + 42:pos + 46] = struct.pack("<I", shifted_offsets[idx])
            pos += 46 + name_len + extra_len + comment_len
        rebuilt += cd
        eocd = bytearray(raw[eocd_offset:])
        eocd[16:20] = struct.pack("<I", new_cd_offset)
        rebuilt += eocd
        path.write_bytes(bytes(rebuilt))
        return path

    def test_apk_layout_accepts_compact_apk_and_rejects_zip_holes(self):
        gate.check_apk_layout(self._make_apk("clean.apk"))
        gate.check_apk_layout(self._make_apk("commented.apk", comment=b"signed-by-android"))
        gate.check_apk_layout(self._make_apk("at-limit.apk", entry_gaps=[0, gate.MAX_INTER_ENTRY_GAP, 0],
                                             signing_gap=gate.MAX_SIGNING_BLOCK_GAP))

        bloated = self._make_apk("bloated.apk", entry_gaps=[0, gate.MAX_INTER_ENTRY_GAP + 1, 0])
        with self.assertRaisesRegex(ValueError, "ZIP 空洞"):
            gate.check_apk_layout(bloated)

        cumulative = self._make_apk("cumulative.apk", entry_gaps=[0, 10 * 1024, 10 * 1024])
        with self.assertRaisesRegex(ValueError, "ZIP 空洞"):
            gate.check_apk_layout(cumulative)

        huge_signing_gap = self._make_apk("signing-gap.apk", signing_gap=gate.MAX_SIGNING_BLOCK_GAP + 1)
        with self.assertRaisesRegex(ValueError, "签名区间隙"):
            gate.check_apk_layout(huge_signing_gap)

        bad = self.root / "not-a-zip.apk"
        bad.write_bytes(b"not a zip")
        with self.assertRaisesRegex(ValueError, "ZIP 结构无效"):
            gate.check_apk_layout(bad)

    def test_apk_layout_handles_data_descriptor_entries(self):
        # Craft minimal valid ZIP entries with flag bit 0x08 (both signed and unsigned descriptors).
        for signed in (True, False):
            path = self.root / f"dd-{signed}.apk"
            name = b"classes.dex"
            data = b"dex\n035\x00payload"
            crc = zlib.crc32(data) & 0xFFFFFFFF
            lh = struct.pack("<IHHHHHIIIHH", 0x04034B50, 20, 0x08, 0, 0, 0, 0, 0, 0, len(name), 0) + name
            dd = (b"PK\x07\x08" if signed else b"") + struct.pack("<III", crc, len(data), len(data))
            entry = lh + data + dd
            cd_offset = len(entry)
            cd = struct.pack("<IHHHHHHIIIHHHHHII", 0x02014B50, 20, 20, 0x08, 0, 0, 0, crc,
                             len(data), len(data), len(name), 0, 0, 0, 0, 0, 0) + name
            eocd = struct.pack("<IHHHHIIH", 0x06054B50, 0, 0, 1, 1, len(cd), cd_offset, 0)
            path.write_bytes(entry + cd + eocd)
            with self.subTest(signed=signed):
                gate.check_apk_layout(path)

    def test_build_runs_clean_before_assemble_and_validates_apk_layout(self):
        apk_out = self.root / "app/build/outputs/apk/debug/app-debug.apk"
        apk_out.parent.mkdir(parents=True)
        compact = self._make_apk("compact.apk")
        apk_out.write_bytes(compact.read_bytes())
        calls = []

        def fake_run(*args, env=None):
            calls.append(args)
            if ":app:signingReport" in args:
                return REPORT
            if ":app:assembleDebug" in args:
                return ""
            if str(args[0]).endswith("apksigner"):
                return SIGNER
            if str(args[0]).endswith("aapt"):
                return BADGING
            if str(args[0]).endswith("apkanalyzer"):
                return DEX
            raise AssertionError(f"Unexpected command: {args}")

        with patch.object(gate, "ROOT", self.root), patch.object(gate, "shared_dir"), \
             patch.object(gate, "config", return_value=(self.profile, URL, REMINDER)), \
             patch.object(Path, "is_file", return_value=True), patch.object(gate.os, "access", return_value=True), \
             patch.object(gate, "run", side_effect=fake_run):
            gate.build("candidate")

        assemble_calls = [c for c in calls if ":app:assembleDebug" in c]
        self.assertEqual(1, len(assemble_calls))
        clean_idx = assemble_calls[0].index(":app:clean")
        assemble_idx = assemble_calls[0].index(":app:assembleDebug")
        self.assertLess(clean_idx, assemble_idx)

        # Verify a bloated APK fails during build() before apksigner/export runs.
        bloated = self._make_apk("bloated-out.apk", entry_gaps=[0, gate.MAX_INTER_ENTRY_GAP + 1, 0])
        apk_out.write_bytes(bloated.read_bytes())
        calls.clear()
        before_candidates = set((self.root / ".runtime/official-candidates").glob("check-*/*.apk"))
        with patch.object(gate, "ROOT", self.root), patch.object(gate, "shared_dir"), \
             patch.object(gate, "config", return_value=(self.profile, URL, REMINDER)), \
             patch.object(Path, "is_file", return_value=True), patch.object(gate.os, "access", return_value=True), \
             patch.object(gate, "run", side_effect=fake_run), self.assertRaisesRegex(ValueError, "ZIP 空洞"):
            gate.build("candidate")
        self.assertFalse(any(str(c[0]).endswith("apksigner") for c in calls))
        self.assertEqual(before_candidates, set((self.root / ".runtime/official-candidates").glob("check-*/*.apk")))
