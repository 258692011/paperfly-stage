"""Regression tests for scripts/publish-update.mjs APK channel and signer verification."""
import json
from pathlib import Path
import subprocess
import unittest

ROOT = Path(__file__).resolve().parent.parent
SCRIPT = ROOT / "scripts/publish-update.mjs"
SIGNER = "a" * 64
ORIGIN = "http://192.0.2.10:8787"
BADGING_V2 = "package: name='cn.paperfly.workbench' versionCode='145' versionName='2.0.3'\n"
BADGING_V1 = "package: name='cn.paperfly.workbench' versionCode='136' versionName='1.4.11'\n"
CERT_OK = f"Signer #1 certificate SHA-256 digest: {SIGNER}\n"


def xml_tree(origin_value):
    meta = ""
    if origin_value is not None:
        meta = (
            '      E: meta-data (line=73)\n'
            '        A: android:name(0x01010003)="cn.paperfly.workbench.update_origin" (Raw: "cn.paperfly.workbench.update_origin")\n'
            f'        A: android:value(0x01010024)="{origin_value}" (Raw: "{origin_value}")\n'
        )
    return (
        'N: android=http://schemas.android.com/apk/res/android\n'
        '  E: manifest (line=2)\n'
        '    E: application (line=42)\n'
        f'{meta}'
        '      E: activity (line=74)\n'
    )


def run_validate(payload):
    code = (
        f"import {{ validateApkRelease }} from {json.dumps(SCRIPT.as_uri())};"
        f"const input = {json.dumps(payload)};"
        "console.log(JSON.stringify(validateApkRelease(input)));"
    )
    return subprocess.run(
        ["node", "--input-type=module", "-e", code],
        capture_output=True, text=True, timeout=15,
    )


class PublishUpdateGuardTest(unittest.TestCase):
    def test_accepts_nas_v2_apk_with_matching_origin_and_signer(self):
        result = run_validate({
            "badging": BADGING_V2,
            "certOutput": CERT_OK,
            "xmlTree": xml_tree(ORIGIN),
            "expectedOrigin": ORIGIN,
            "expectedSignerSha256": SIGNER.upper(),
        })
        self.assertEqual(0, result.returncode, result.stderr)
        parsed = json.loads(result.stdout)
        self.assertEqual("cn.paperfly.workbench", parsed["packageName"])
        self.assertEqual("2.0.3", parsed["version"])
        self.assertEqual(145, parsed["versionCode"])
        self.assertEqual(SIGNER, parsed["signerSha256"])
        self.assertEqual(ORIGIN, parsed["updateOrigin"])

    def test_rejects_default_github_apk_with_empty_origin(self):
        result = run_validate({
            "badging": BADGING_V2,
            "certOutput": CERT_OK,
            "xmlTree": xml_tree(""),
            "expectedOrigin": ORIGIN,
        })
        self.assertNotEqual(0, result.returncode)
        self.assertIn("GitHub/default", result.stderr)

    def test_rejects_missing_or_mismatched_origin(self):
        for tree in (xml_tree(None), xml_tree("http://192.0.2.10:9999")):
            result = run_validate({
                "badging": BADGING_V2,
                "certOutput": CERT_OK,
                "xmlTree": tree,
                "expectedOrigin": ORIGIN,
            })
            self.assertNotEqual(0, result.returncode)

    def test_rejects_v1_preview_package_and_non_upgradable_versions(self):
        for badging in (BADGING_V1, BADGING_V1.replace("136", "145"),
                        BADGING_V2.replace("workbench'", "workbench.v2'"),
                        BADGING_V2.replace("145", "144"), BADGING_V2.replace("145", "138"),
                        BADGING_V2.replace("2.0.3", "2.0.3-dev")):
            with self.subTest(badging=badging):
                result = run_validate({
                    "badging": badging,
                    "certOutput": CERT_OK,
                    "xmlTree": xml_tree(ORIGIN),
                    "expectedOrigin": ORIGIN,
                })
                self.assertNotEqual(0, result.returncode)

    def test_rejects_wrong_signer(self):
        wrong_signer = run_validate({
            "badging": BADGING_V2,
            "certOutput": CERT_OK,
            "xmlTree": xml_tree(ORIGIN),
            "expectedOrigin": ORIGIN,
            "expectedSignerSha256": "b" * 64,
        })
        self.assertNotEqual(0, wrong_signer.returncode)
        self.assertIn("signer SHA-256 mismatch", wrong_signer.stderr)


if __name__ == "__main__":
    unittest.main()
