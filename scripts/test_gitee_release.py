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
        stale_body = 'notes\n\nAPK SHA-256  \n`' + ('0' * 64) + '`'
        for mismatch in [
            dict(prerelease=True, name='Manual'),
            dict(body=None),
            dict(prerelease=False, assets=[], body=stale_body),
            dict(prerelease='false', assets=[], body=stale_body),
            dict(prerelease=True, assets=[self.asset], body=stale_body),
            dict(prerelease=True, assets=[{'name': 'UPPER.APK'}], body=stale_body),
            dict(prerelease=True, assets=None, body=stale_body),
            dict(prerelease=True, assets={}, body=stale_body),
            dict(prerelease=True, assets=[{'name': None}], body=stale_body),
            dict(prerelease=True, assets=[{}], body=stale_body),
            dict(prerelease=True, assets=[], body='edited\n\nAPK SHA-256  \n`' + ('0' * 64) + '`'),
            dict(prerelease=True, assets=[], body='notes\n\nAPK SHA-256  \n`not-a-sha`'),
        ]:
            request.reset_mock()
            request.return_value = dict(self.mirror, **mismatch)
            with self.subTest(mismatch=mismatch), self.assertRaisesRegex(ValueError, 'Conflicting Gitee'):
                sync.publish_release(self.release, self.apk, self.asset, 'commit')
            request.assert_called_once_with('/tags/v2.0.3')

    @patch('gitee_release.verify_public')
    @patch('gitee_release.gitee')
    def test_refresh_empty_prerelease_stale_sha256(self, request, verify):
        for release_body, stale_body in [
            ('notes', 'notes\n\nAPK SHA-256  \n`' + ('0' * 64) + '`'),
            ('line1\r\nline2  ', 'line1\nline2\n\nAPK SHA-256  \n`' + ('0' * 64) + '`  \r\n'),
            ('', '\n\nAPK SHA-256  \n`' + ('0' * 64) + '`'),
        ]:
            request.reset_mock()
            verify.reset_mock()
            release = dict(self.release, body=release_body)
            expected_body = release_body.rstrip() + '\n\nAPK SHA-256  \n`' + self.asset['digest'][7:] + '`'
            stale = dict(self.mirror, prerelease=True, assets=[{'name': 'v2.0.3.zip'}], body=stale_body)
            refreshed = dict(self.mirror, prerelease=True, assets=[{'name': 'v2.0.3.zip'}], body=expected_body)
            uploaded = dict(self.mirror, prerelease=True, body=expected_body)
            final = dict(self.mirror, body=expected_body)
            request.side_effect = [stale, stale, {}, refreshed, {}, uploaded, {}, final, final]
            with self.subTest(release_body=release_body):
                sync.publish_release(release, self.apk, self.asset, 'commit')
                calls = request.call_args_list
                self.assertEqual(('/tags/v2.0.3',), calls[1].args)
                self.assertEqual(('/12', 'PATCH'), calls[2].args[:2])
                self.assertTrue(calls[2].args[2]['prerelease'])
                self.assertEqual(expected_body, calls[2].args[2]['body'])
                self.assertEqual(('/12/attach_files', 'POST'), calls[4].args)
                verify.assert_called_once()
                self.assertFalse(calls[6].args[2]['prerelease'])

    @patch('gitee_release.gitee')
    def test_refresh_aborts_when_prerelease_changes_before_or_during_patch(self, request):
        stale = dict(self.mirror, prerelease=True, assets=[{'name': 'v2.0.3.zip'}],
                     body='notes\n\nAPK SHA-256  \n`' + ('0' * 64) + '`')
        for changed in [
            None,
            dict(stale, id=99),
            dict(stale, prerelease=False),
            dict(stale, assets=[{'name': 'v2.0.3.zip'}, self.asset]),
            dict(stale, body='manual edit'),
            dict(stale, body='notes\n\nAPK SHA-256  \n`' + ('1' * 64) + '`'),
        ]:
            request.reset_mock()
            request.side_effect = [stale, changed]
            with self.subTest(phase='before', changed=changed), \
                    self.assertRaisesRegex(ValueError, 'before refresh'):
                sync.publish_release(self.release, self.apk, self.asset, 'commit')
            self.assertEqual(2, len(request.call_args_list))

        request.reset_mock()
        request.side_effect = [stale, stale, RuntimeError('Gitee PATCH /12 HTTP 500')]
        with self.assertRaisesRegex(RuntimeError, '500'):
            sync.publish_release(self.release, self.apk, self.asset, 'commit')
        self.assertEqual(3, len(request.call_args_list))

        for after in [
            None,
            dict(self.mirror, id=99, prerelease=True, assets=[]),
            dict(self.mirror, prerelease=False, assets=[]),
            dict(self.mirror, prerelease=True, assets=[{'name': 'other.apk'}]),
            dict(self.mirror, prerelease=True, assets=None),
        ]:
            request.reset_mock()
            request.side_effect = [stale, stale, {}, after]
            with self.subTest(phase='after', after=after), \
                    self.assertRaisesRegex(ValueError, 'during refresh'):
                sync.publish_release(self.release, self.apk, self.asset, 'commit')
            self.assertEqual(4, len(request.call_args_list))

        request.reset_mock()
        request.side_effect = [stale, stale, {}, dict(self.mirror, prerelease=True, assets=[], body='tampered')]
        with self.assertRaisesRegex(ValueError, 'Conflicting Gitee'):
            sync.publish_release(self.release, self.apk, self.asset, 'commit')
        self.assertEqual(4, len(request.call_args_list))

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

    @patch.dict('gitee_release.os.environ', {'GITEE_TOKEN': 'fixture-token'})
    @patch('gitee_release.subprocess.check_output', return_value=b'{}\n200')
    def test_transfer_timeouts(self, check_output):
        sync.gitee('/latest')
        api_cmd = check_output.call_args.args[0]
        self.assertEqual('150', api_cmd[api_cmd.index('--max-time') + 1])
        self.assertIn('--retry', api_cmd)

        for method in ('POST', 'PATCH'):
            sync.gitee('/12', method, {'name': 'Release'})
            write_cmd = check_output.call_args.args[0]
            self.assertEqual('150', write_cmd[write_cmd.index('--max-time') + 1])
            self.assertNotIn('--retry', write_cmd)
            self.assertNotIn('-L', write_cmd)
            self.assertNotIn('-fL', write_cmd)
            self.assertNotIn('fixture-token', ' '.join(write_cmd))
            self.assertIn(b'fixture-token', check_output.call_args.kwargs['input'])

        sync.gitee('/12/attach_files', 'POST', apk=self.apk)
        upload_cmd = check_output.call_args.args[0]
        self.assertEqual('600', upload_cmd[upload_cmd.index('--max-time') + 1])
        self.assertNotIn('--retry', upload_cmd)
        self.assertNotIn('-L', upload_cmd)
        self.assertNotIn('-fL', upload_cmd)
        self.assertNotIn('fixture-token', ' '.join(upload_cmd))
        self.assertEqual(b'fixture-token', check_output.call_args.kwargs['input'])

        with patch('gitee_release.subprocess.run') as run_cmd, patch('gitee_release.verify'):
            sync.verify_public('v2.0.3', self.asset, Path(self.tmp.name) / 'download.apk')
            download_cmd = run_cmd.call_args.args[0]
            self.assertEqual('300', download_cmd[download_cmd.index('--max-time') + 1])
            self.assertIn('--retry', download_cmd)


if __name__ == '__main__':
    unittest.main()
