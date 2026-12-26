"""Offline checks for GitHub -> Gitee release mirroring."""
import hashlib
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import gitee_release as sync


class ReleaseTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.apk = Path(self.tmp.name) / 'OpenWorkbench-2.0.3-public-debug.apk'
        self.apk.write_bytes(b'fixture')
        self.asset = dict(name=self.apk.name, state='uploaded', size=7,
                          digest='sha256:' + hashlib.sha256(b'fixture').hexdigest())
        self.release = dict(tag_name='v2.0.3', name='Release', body='notes', draft=False,
                            prerelease=False, assets=[self.asset])
        self.mirror = dict(tag_name='v2.0.3', name='Release', id=12, prerelease=False,
                           body='notes\n\nAPK SHA-256  \n`' + self.asset['digest'][7:] + '`',
                           assets=[self.asset])

    def test_stable_only(self):
        self.assertEqual(self.asset, sync.select_apk(self.release))
        for change in [dict(draft=True), dict(prerelease=True), dict(tag_name='v2.0.3-rc1'),
                       dict(tag_name='v2.0.3/other'), dict(assets=[]), dict(assets=[self.asset] * 2)]:
            with self.subTest(change=change), self.assertRaises(ValueError):
                sync.select_apk(dict(self.release, **change))

    def test_invalid_assets(self):
        for invalid in [dict(digest=None), dict(size=0), dict(size=100_000_001),
                        dict(name='src.apk'), dict(state='pending')]:
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                sync.select_apk(dict(self.release, assets=[dict(self.asset, **invalid)]))

    def test_integrity(self):
        sync.verify(self.apk, self.asset)
        for data in [b'fix', b'changed']:
            self.apk.write_bytes(data)
            with self.assertRaises(ValueError):
                sync.verify(self.apk, self.asset)

    @patch('gitee_release.verify_public')
    @patch('gitee_release.gitee')
    def test_publish_and_promote(self, request, verify):
        request.side_effect = [None, dict(self.mirror, prerelease=True, assets=[]),
                               {}, dict(self.mirror, prerelease=True), {}, self.mirror, self.mirror]
        sync.publish_release(self.release, self.apk, self.asset, 'commit')
        calls = request.call_args_list
        self.assertTrue(calls[1].args[2]['prerelease'])
        self.assertEqual('commit', calls[1].args[2]['target_commitish'])
        self.assertIn('notes', calls[1].args[2]['body'])
        self.assertEqual(('/12/attach_files', 'POST'), calls[2].args)
        verify.assert_called_once()
        self.assertFalse(calls[4].args[2]['prerelease'])

    @patch('gitee_release.verify_public')
    @patch('gitee_release.gitee')
    def test_retry_no_duplicate(self, request, verify):
        request.return_value = self.mirror
        sync.publish_release(self.release, self.apk, self.asset, 'commit')
        verify.assert_called_once()
        self.assertTrue(all(len(call.args) == 1 for call in request.call_args_list))

    @patch('gitee_release.verify_public', side_effect=ValueError('corrupt'))
    @patch('gitee_release.gitee')
    def test_do_not_promote_bad_upload(self, request, verify):
        request.return_value = dict(self.mirror, prerelease=True)
        with self.assertRaises(ValueError):
            sync.publish_release(self.release, self.apk, self.asset, 'commit')
        request.assert_called_once_with('/tags/v2.0.3')

    @patch('gitee_release.gitee')
    def test_do_not_overwrite(self, request):
        request.return_value = dict(self.mirror, assets=[{'name': 'another.apk'}])
        with self.assertRaises(ValueError):
            sync.publish_release(self.release, self.apk, self.asset, 'commit')
        request.assert_called_once_with('/tags/v2.0.3')

    @patch('gitee_release.gitee')
    def test_existing_release_metadata_conflict(self, request):
        for mismatch in [dict(prerelease=True, name='Manual'), dict(body=None)]:
            request.reset_mock()
            request.return_value = dict(self.mirror, **mismatch)
            with self.assertRaisesRegex(ValueError, 'Conflicting Gitee'):
                sync.publish_release(self.release, self.apk, self.asset, 'commit')
            request.assert_called_once_with('/tags/v2.0.3')

    @patch('gitee_release.time.sleep')
    @patch('gitee_release.gitee')
    def test_latest_eventual_consistency(self, request, sleep):
        old = dict(self.mirror, id=11, tag_name='v2.0.2')
        request.side_effect = [old, self.mirror]
        sync.confirm_latest(self.mirror, 12, self.apk.name)
        sleep.assert_called_once()
        request.side_effect = None
        request.return_value = old
        with self.assertRaisesRegex(RuntimeError, 'Latest'):
            sync.confirm_latest(self.mirror, 12, self.apk.name)
        request.return_value = dict(self.mirror, tag_name='v2.0.2')
        with self.assertRaises(ValueError):
            sync.confirm_latest(self.mirror, 12, self.apk.name)

    @patch('gitee_release.subprocess.check_output', return_value=b'{"tag_name":"v2.0.10"}')
    def test_no_downgrade(self, command):
        with self.assertRaisesRegex(ValueError, 'older'):
            sync.github_release('v2.0.9')


if __name__ == '__main__':
    unittest.main()
