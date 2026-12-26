"""Regression tests for scripts/public_hygiene.py."""

from __future__ import annotations

from pathlib import Path
import subprocess
import tempfile
import unittest

import public_hygiene


def _git(cwd: Path, *args: str) -> None:
    subprocess.run(['git', '-C', str(cwd), *args], check=True, capture_output=True)


class PublicHygieneTest(unittest.TestCase):
    def _run(self, files: dict[str, str], blocklist: str | None = None) -> list[str]:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tracked: list[str] = []
            for rel, content in files.items():
                target = root / rel
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_text(content, encoding='utf-8')
                tracked.append(rel)
            bl_path = root / '.local' / 'hygiene-blocklist.txt'
            if blocklist is not None:
                bl_path.parent.mkdir(parents=True, exist_ok=True)
                bl_path.write_text(blocklist, encoding='utf-8')
            return public_hygiene.check_repo(root, tracked_files=tracked, blocklist_path=bl_path)

    def test_accepts_clean_public_files_and_synthetic_examples(self):
        errors = self._run({
            '.env.example': 'UPDATE_CENTER_URL=https://updates.example.com\n',
            'docs/guide.md': (
                'Use http://192.0.2.10:8787 or http://127.0.0.1:8787 or /Users/<user>/sdk\n'
                'adb -s emulator-5554 devices\n'
                'adb -s "$device_serial" get-state\n'
                'peer=adb-TESTDEV01-AbCdEf\n'
            ),
            'app/Test.java': 'String emu = "10.0.2.2";\n',
        })
        self.assertEqual([], errors)

    def test_rejects_private_lan_ips_paths_keys_serials_and_forbidden_files(self):
        errors = self._run({
            '.env.deploy.local': 'PUBLISH_TOKEN=secret\n',
            '.local/devices.md': 'serial\n',
            'signing.keystore': 'binary\n',
            'src/Config.java': 'String host = "192.168." + "10.20";\n'.replace('" + "', ''),
            'docs/note.md': 'SDK at /Users/' + 'alice/Library/Android/sdk\n',
            'scripts/setup.sh': 'ssh-ed25519 ' + 'A' * 68 + '\n',
            'keys/leak.pem': '-----BEGIN ' + 'PRIVATE KEY-----\nMIIE\n',
            'docs/run.md': 'adb ' + '-s AB12' + 'CD34EF56 shell ls\npeer=' + 'adb-' + 'ZX98CV76' + '-AbCdEf\n',
        })
        exact_local_errors = self._run({'.local': 'symlink-or-file\n'})
        joined = '\n'.join(errors + exact_local_errors)
        self.assertIn('.env.deploy.local', joined)
        self.assertIn('.local: forbidden local-only path', joined)
        self.assertIn('.local/devices.md', joined)
        self.assertIn('signing.keystore', joined)
        self.assertIn('src/Config.java:1: private LAN IPv4 address', joined)
        self.assertIn('docs/note.md:1: personal local home path', joined)
        self.assertIn('scripts/setup.sh:1: embedded SSH public/host key', joined)
        self.assertIn('keys/leak.pem:1: private key material', joined)
        self.assertIn('docs/run.md:1: hardcoded ADB device serial', joined)
        self.assertIn('docs/run.md:2: hardcoded ADB peer device serial', joined)

    def test_applies_optional_local_blocklist_without_echoing_secret_term(self):
        errors = self._run(
            {'docs/report.md': 'Tested on device SERIAL_ABC_999.\n'},
            blocklist='# comment\nSERIAL_ABC_999\n',
        )
        self.assertEqual(1, len(errors))
        self.assertIn('docs/report.md:1: matched local blocklist entry', errors[0])
        self.assertNotIn('SERIAL_ABC_999', errors[0])

    def test_allows_synthetic_pem_only_in_redactor_tests_and_has_no_wildcard_bypass(self):
        errors = self._run({
            'app/src/test/java/cn/paperfly/workbench/activation/DiagnosticRedactorTest.java':
                'String s = "-----BEGIN ' + 'PRIVATE KEY-----";\n',
            'app/src/test/java/cn/paperfly/workbench/activation/ShellV2ResultTest.java':
                'String s = "-----BEGIN ' + 'PRIVATE KEY-----";\n',
            'docs/bypass.md': '192.168.' + '1.1 # hygiene:allow\n',
        })
        self.assertEqual(1, len(errors))
        self.assertIn('docs/bypass.md:1: private LAN IPv4 address', errors[0])

    def test_catches_staged_secret_even_when_working_tree_is_cleaned(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _git(root, 'init')
            _git(root, 'config', 'user.email', 'test@example.com')
            _git(root, 'config', 'user.name', 'Test')
            f = root / 'config.txt'
            f.write_text('host=192.168.' + '99.10\n', encoding='utf-8')
            _git(root, 'add', 'config.txt')
            # Clean working tree without re-staging
            f.write_text('host=192.0.2.10\n', encoding='utf-8')
            errors = public_hygiene.check_repo(root)
            self.assertTrue(any('[staged] config.txt:1: private LAN IPv4 address' in e for e in errors), errors)

    def test_rejects_tracked_symlink_escaping_repo_and_audits_rev_range(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            _git(root, 'init')
            _git(root, 'config', 'user.email', 'test@example.com')
            _git(root, 'config', 'user.name', 'Test')
            clean = root / 'README.md'
            clean.write_text('hello\n', encoding='utf-8')
            _git(root, 'add', 'README.md')
            _git(root, 'commit', '-m', 'base')

            # Commit a secret, then delete it in a follow-up commit
            secret = root / 'leak.txt'
            secret.write_text('url=http://192.168.' + '42.7:8787\n', encoding='utf-8')
            _git(root, 'add', 'leak.txt')
            _git(root, 'commit', '-m', 'add leak')
            _git(root, 'rm', 'leak.txt')
            _git(root, 'commit', '-m', 'remove leak')

            # Working tree is clean, but rev-range catches historical leak
            self.assertEqual([], public_hygiene.check_repo(root))
            hist_errors = public_hygiene.check_rev_range(root, 'HEAD~2..HEAD')
            self.assertTrue(any('leak.txt:1: private LAN IPv4 address' in e for e in hist_errors), hist_errors)

            # Tracked symlink pointing outside repo is rejected without following
            link = root / 'badlink'
            link.symlink_to('/Users/' + 'alice/secret')
            _git(root, 'add', 'badlink')
            link_errors = public_hygiene.check_repo(root)
            self.assertTrue(any('badlink: tracked symlink escapes repository' in e for e in link_errors), link_errors)


if __name__ == '__main__':
    unittest.main()
