"""Offline tests for the local public APK packaging gate."""
import hashlib
import json
import os
import subprocess
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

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
