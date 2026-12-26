"""Run with python3 -m unittest discover -s scripts -p 'test_*.py'."""
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

import architecture_health as health


class HealthTest(unittest.TestCase):
    def test_responsibilities(self):
        names = [name for group in health.ROOT_CLASSES.values() for name in group]
        self.assertEqual(len(set(names)), len(names))
        self.assertEqual('model', health.owner(Path('model/New.java')))
        self.assertEqual('other', health.owner(Path('New.java')))
        self.assertEqual('other', health.owner(Path('new/StageActivity.java')))

    def test_feature_references(self):
        package = Path(health.__file__).resolve().parents[1] / health.PACKAGE
        sources = {path.relative_to(package) for path in package.rglob('*.java')}
        features = health.feature_index(sources)
        self.assertEqual(set(health.LABELS) - {'other'}, {f['group'] for f in features})
        self.assertEqual(len(features), len({f['label'] for f in features}))
        for feature in features:
            with self.subTest(feature=feature['label']):
                self.assertFalse(feature['missing'], feature['missing'])
                self.assertTrue(feature['detail'])
                self.assertEqual(len(feature['paths']), len(set(feature['paths'])))
                owners = {health.owner(Path(path)) for path in feature['paths']}
                self.assertIn(feature['group'], owners)
                self.assertNotIn('other', owners)
        removed = Path(features[0]['paths'][0])
        self.assertEqual([str(removed)], health.feature_index(sources - {removed})[0]['missing'])

    def test_thresholds_and_joint_changes(self):
        a, b = 'StageActivity.java', 'LiveWindowEngine.java'
        sources = {Path(name): 'x\n' * 1000 for name in (a, b)}
        history = [{a, b}, {b}, {a}] + [{'Other.java'}] * 17
        result = health.analyse(sources, history, [])
        self.assertTrue(all(f['large'] and f['frequent'] for f in result['files']))
        self.assertEqual(1, result['together'])
        for short in (history[:-1], []):
            result = health.analyse(sources, short, [])
            self.assertFalse(any(f['frequent'] for f in result['files']))
            self.assertIsNone(result['together'])

    def test_git_scopes_commits_and_counts_paths(self):
        with tempfile.TemporaryDirectory() as tmp:
            def git(*args):
                subprocess.run(['git', '-c', 'user.name=Test', '-c', 'user.email=test@example.org',
                                '-c', 'commit.gpgSign=false', '-c', 'core.hooksPath=/dev/null',
                                *args], cwd=tmp, check=True, capture_output=True)
            git('init')
            package = Path(tmp) / health.PACKAGE
            package.mkdir(parents=True)
            for name in ('Home.java', 'notes.txt', 'model/新类.java'):
                path = package / name
                path.parent.mkdir(exist_ok=True)
                path.write_text('test')
                git('add', str(path))
                git('commit', '-m', 'fixture')
            self.assertEqual([{'model/新类.java'}, {'Home.java'}], health.history(Path(tmp)))

    def test_report_preserves_checker_exit_status(self):
        with tempfile.TemporaryDirectory() as tmp:
            project = Path(tmp)
            package = project / health.PACKAGE
            (package / 'model').mkdir(parents=True)
            for name in ('MainActivity.java', 'StageActivity.java'):
                (package / name).touch()
            (project / 'app/src/main/AndroidManifest.xml').write_text(
                '<activity android:name=".MainActivity">android.intent.category.LAUNCHER</activity>'
                '<activity android:name=".StageActivity" android:launchMode="singleTask" '
                'android:taskAffinity=".stage"/>')
            scripts = project / 'scripts'
            scripts.mkdir()
            for name in ('check-architecture.py', 'public_hygiene.py', 'architecture_health.py',
                         'architecture_features.py', 'architecture_health.html.in'):
                shutil.copy(Path(__file__).with_name(name), scripts)

            def check(status):
                run = subprocess.run([sys.executable, 'scripts/check-architecture.py'],
                                     cwd=project, capture_output=True, text=True)
                self.assertEqual(status, run.returncode, run.stderr)
                return run.stderr

            check(0)
            (package / 'model/Bad.java').write_text('import android.view.View;\n')
            self.assertIn('invalid layer dependency', check(1))
            html = (project / '.runtime/architecture-health.html').read_text()
            report, _ = json.JSONDecoder().raw_decode(html.split('const report = ', 1)[1])
            self.assertEqual(0, report['sample'])
            self.assertIn('model/Bad.java', report['errors'][0])
            (scripts / 'architecture_health.html.in').unlink()
            self.assertIn('未刷新', check(1))
            (package / 'model/Bad.java').unlink()
            self.assertIn('未刷新', check(0))
