"""Publish a verified GitHub Android release to the existing Gitee mirror."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import time

import public_hygiene

ROOT = Path(__file__).resolve().parents[1]
UPSTREAM = 'businiaoyo/paperfly-stage'
MIRROR = 'judydragon/paperfly-stage'
WEB = f'https://gitee.com/{MIRROR}'
API = f'https://gitee.com/api/v5/repos/{MIRROR}/releases'
CURL_BASE = ['curl', '-q', '-sS', '--proto', '=https', '--connect-timeout', '15']
CURL = CURL_BASE + ['--max-time', '150']
UPLOAD_CURL = CURL_BASE + ['--max-time', '600']
DOWNLOAD_CURL = CURL_BASE + ['--max-time', '300']


def version(tag):
    if not re.fullmatch(r'v[0-9]+\.[0-9]+\.[0-9]+', tag):
        raise ValueError('Expected a stable vX.Y.Z release')
    return tuple(map(int, tag[1:].split('.')))


def select_apk(release):
    tag = release['tag_name']
    version(tag)
    if release['draft'] or release['prerelease']:
        raise ValueError('Not a public stable release')
    name = f'OpenWorkbench-{tag[1:]}-public-debug.apk'
    matches = [a for a in release['assets'] if a['name'] == name]
    if len(matches) != 1 or matches[0]['state'] != 'uploaded':
        raise ValueError(f'Expected one uploaded {name}')
    asset = matches[0]
    if not 0 < asset['size'] <= 100_000_000 or not re.fullmatch(
            r'sha256:[0-9a-f]{64}', asset.get('digest') or ''):
        raise ValueError('Missing SHA-256 or invalid APK size')
    return asset


def verify(path, asset):
    if (path.stat().st_size != asset['size'] or
            'sha256:' + hashlib.sha256(path.read_bytes()).hexdigest() != asset['digest']):
        raise ValueError('APK differs from the GitHub release')


def github_release(expected):
    # Some publishers create the release first, then upload the binary.
    for attempt in range(13):
        data = json.loads(subprocess.check_output(['gh', 'api', f'repos/{UPSTREAM}/releases/latest']))
        if not expected or expected == data['tag_name']:
            try:
                return data, select_apk(data)
            except ValueError:
                if attempt == 12:
                    raise
        elif version(data['tag_name']) > version(expected):
            raise ValueError('Refusing to publish an older release')
        if attempt < 12:
            time.sleep(10)
    raise RuntimeError('GitHub Latest has not switched to the published tag')


def gitee(path, method='GET', fields=None, apk=None):
    # Pass credentials through stdin only. Never follow redirects on writes.
    args = (UPLOAD_CURL if apk else CURL) + ['-X', method, '-w', '\n%{http_code}']
    payload = None
    if method == 'GET':
        args += ['--retry', '3']
    elif apk:
        args += ['-F', 'access_token=<-', '-F', f'file=@{apk}']
        payload = os.environ['GITEE_TOKEN'].encode()
    else:
        args += ['-H', 'Content-Type: application/json', '--data-binary', '@-']
        payload = json.dumps(dict(fields, access_token=os.environ['GITEE_TOKEN'])).encode()
    result = subprocess.check_output(args + [API + path], input=payload)
    body, status = result.rsplit(b'\n', 1)
    if method == 'GET' and path.startswith('/tags/') and status == b'404':
        return None
    if not status.startswith(b'2'):
        raise RuntimeError(f'Gitee {method} {path} HTTP {status.decode()}')
    return json.loads(body) if body else None


def git(repo, *args, env=None):
    return subprocess.check_output(['git', '-C', str(repo), *args], env=env, text=True).strip()


def download_links(repo):
    url = WEB + '/releases/latest'
    for filename, label, link in [
        ('README.md', '国内下载 Android 安装包（码云）', '码云发行版'),
        ('README_EN.md', 'Download Android APK on Gitee', 'Gitee Releases'),
    ]:
        path = repo / filename
        if path.is_symlink() or not path.is_file():
            raise ValueError('Invalid README')
        text = path.read_text(encoding='utf-8')
        if url in text:
            continue
        source = f'https://github.com/{UPSTREAM}/releases/latest'
        button = f'  <strong><a href="{source}">'
        fallback = f'[GitHub Releases]({source})'
        join = ' 或 ' if filename == 'README.md' else ' or '
        replacement = f'  <strong><a href="{url}">{label}</a></strong>\n  &nbsp;·&nbsp;\n'
        text = text.replace(button, replacement + button)
        text = text.replace(fallback, f'[{link}]({url})' + join + fallback)
        if url not in text:
            text = f'[{label}]({url})\n\n' + text
        path.write_text(text, encoding='utf-8')
        git(repo, 'add', '--', filename)


def snapshot(repo, tag, publish):
    # Retain only the mirror's history. The GitHub tag is a source tree, never a parent.
    git(ROOT, 'fetch', '--no-tags', 'origin', f'refs/tags/{tag}')
    sha = git(ROOT, 'rev-parse', 'FETCH_HEAD^{commit}')
    git(ROOT, 'merge-base', '--is-ancestor', sha, 'origin/main')
    git(ROOT, 'clone', '--quiet', '--single-branch', '-b', 'main', WEB + '.git', str(repo))
    git(repo, 'fetch', '--no-tags', str(ROOT), sha)
    git(repo, 'read-tree', '-mu', 'FETCH_HEAD')
    download_links(repo)
    issues = public_hygiene.check_repo(repo, blocklist_path=ROOT / '.local/hygiene-blocklist.txt')
    if issues:
        raise ValueError(f'Public hygiene rejected {len(issues)} findings')
    tree = git(repo, 'write-tree')
    print(f'{tag} GitHub {sha} => Gitee tree {tree}', flush=True)
    ref = f'refs/tags/{tag}'
    if git(repo, 'tag', '--list', tag):
        if git(repo, 'rev-parse', ref + '^{tree}') != tree:
            raise ValueError('Existing mirror tag has different content')
        return git(repo, 'rev-parse', ref + '^{commit}')
    if git(repo, 'ls-remote', '--tags', 'origin', ref):
        raise ValueError('Mirror tag exists outside main')
    if tree != git(repo, 'rev-parse', 'HEAD^{tree}'):
        git(repo, '-c', 'user.name=PaperFly Stage', '-c', 'user.email=judydragon@users.noreply.gitee.com',
            'commit', '-qm', f'纸飞工作台 {tag} 国内发行源码快照', '-m', f'GitHub {UPSTREAM}@{sha}')
    git(repo, 'tag', tag)
    if publish:
        askpass = repo.parent / 'askpass'
        askpass.write_text('#!/bin/sh\nprintf "%s\\n" "$GITEE_TOKEN"\n')
        askpass.chmod(0o700)
        env = dict(os.environ, GIT_ASKPASS=str(askpass), GIT_TERMINAL_PROMPT='0')
        # A failed branch push must never leave an orphan release tag.
        for branch_or_tag in ('main', ref):
            git(repo, '-c', 'credential.helper=', '-c', 'credential.username=judydragon',
                '-c', 'http.followRedirects=false', 'push', 'origin', branch_or_tag, env=env)
    return git(repo, 'rev-parse', 'HEAD')


def verify_public(tag, asset, dest):
    url = f"{WEB}/releases/download/{tag}/{asset['name']}"
    subprocess.run(DOWNLOAD_CURL + ['-fL', '--retry', '3', '--retry-all-errors', '-o', str(dest), url], check=True)
    verify(dest, asset)
    print('Verified', url, asset['digest'])


def normalized_body(body):
    return (body or '').replace('\r\n', '\n').rstrip()


def check_details(current, details):
    if (current.get('tag_name') != details['tag_name'] or current.get('name') != details['name']
            or normalized_body(current.get('body')) != normalized_body(details['body'])):
        raise ValueError('Conflicting Gitee release title, tag or notes')


def valid_release_assets(release):
    assets = release.get('assets')
    return (isinstance(assets, list)
            and all(isinstance(a, dict) and isinstance(a.get('name'), str) and bool(a['name'])
                    for a in assets))


def can_refresh_empty_prerelease(current, details):
    # Only allow refreshing the trailing APK SHA-256 on an unpublished prerelease with no APK attached.
    if current.get('prerelease') is not True or not valid_release_assets(current):
        return False
    if any(a['name'].lower().endswith('.apk') for a in current['assets']):
        return False
    if current.get('tag_name') != details['tag_name'] or current.get('name') != details['name']:
        return False
    current_text = normalized_body(current.get('body'))
    expected_text = normalized_body(details['body'])
    if current_text == expected_text:
        return False
    marker = '\n\nAPK SHA-256  \n`'
    if marker not in expected_text:
        return False
    prefix = expected_text.rsplit(marker, 1)[0]
    return re.fullmatch(re.escape(prefix + marker) + r'[0-9a-f]{64}`', current_text) is not None


def confirm_latest(details, release_id, filename):
    for attempt in range(6):
        latest = gitee('/latest')
        if latest and latest['id'] == release_id:
            check_details(latest, details)
            if not latest['prerelease'] and any(a['name'] == filename for a in latest['assets']):
                return
        if attempt < 5:
            time.sleep(5)
    raise RuntimeError('Gitee Latest did not expose the verified release and APK')


def publish_release(release, apk, asset, commit):
    tag = release['tag_name']
    details = dict(tag_name=tag, name=release['name'] or tag,
                   body=(release['body'] or '').rstrip() + '\n\nAPK SHA-256  \n`' + asset['digest'][7:] + '`')
    current = gitee('/tags/' + tag)
    if current is None:
        current = gitee('', 'POST', dict(details, target_commitish=commit, prerelease=True))
    elif can_refresh_empty_prerelease(current, details):
        release_id = int(current['id'])
        # Gitee v5 PATCH lacks conditional-write headers; re-check immediately before writing.
        before = gitee('/tags/' + tag)
        if (not before or before.get('id') != release_id
                or normalized_body(before.get('body')) != normalized_body(current.get('body'))
                or not can_refresh_empty_prerelease(before, details)):
            raise ValueError('Gitee prerelease changed before refresh')
        gitee('/' + str(release_id), 'PATCH', dict(details, prerelease=True))
        refreshed = gitee('/tags/' + tag)
        if (not refreshed or refreshed.get('id') != release_id
                or refreshed.get('prerelease') is not True
                or not valid_release_assets(refreshed)
                or any(a['name'].lower().endswith('.apk') for a in refreshed['assets'])):
            raise ValueError('Gitee prerelease changed during refresh')
        current = refreshed
    check_details(current, details)
    path = '/' + str(int(current['id']))
    filenames = [a['name'] for a in current.get('assets', []) if a['name'].endswith('.apk')]
    if not filenames:
        gitee(path + '/attach_files', 'POST', apk=apk)
    elif filenames != [apk.name]:
        raise ValueError('Conflicting APK on Gitee')
    verify_public(tag, asset, apk.parent / 'download.apk')
    if current['prerelease']:
        # Gitee requires title, tag and body even when only changing prerelease.
        before = gitee('/tags/' + tag)
        if not before or before['id'] != current['id']:
            raise ValueError('Gitee release changed during upload')
        check_details(before, details)
        if before['prerelease']:
            unchanged = {key: before[key] for key in details}
            gitee(path, 'PATCH', dict(unchanged, prerelease=False))
    final = gitee('/tags/' + tag)
    if not final or final['id'] != current['id'] or final['prerelease']:
        raise RuntimeError('Gitee release not ready')
    check_details(final, details)
    confirm_latest(details, final['id'], apk.name)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--publish', action='store_true', help='Allow writing to Gitee')
    args = parser.parse_args()
    if args.publish and not os.environ.get('GITEE_TOKEN'):
        raise RuntimeError('Missing gitee-release environment secret GITEE_TOKEN')
    release, asset = github_release(os.environ.get('RELEASE_TAG'))
    tag = release['tag_name']
    if version(gitee('/latest')['tag_name']) > version(tag):
        raise ValueError('Gitee already has a newer version')
    with tempfile.TemporaryDirectory() as tmp:
        apk = Path(tmp) / asset['name']
        subprocess.run(['gh', 'release', 'download', tag, '-R', UPSTREAM, '-p', apk.name, '-O', str(apk)], check=True)
        verify(apk, asset)
        commit = snapshot(Path(tmp) / 'mirror', tag, args.publish)
        if args.publish:
            publish_release(release, apk, asset, commit)
        else:
            print('Dry run passed. Nothing published.')


if __name__ == '__main__':
    main()
