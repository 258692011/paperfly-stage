#!/usr/bin/env python3
"""Public-repository hygiene guard.

Prevents private LAN IPs, personal home paths, private keys, SSH host keys,
real ADB serials, tracked symlinks pointing to local paths, unintended
local-only files, and optional local blocklist terms from being tracked,
staged, or pushed in a public Git repository.
"""

from __future__ import annotations

import argparse
from pathlib import Path
import re
import subprocess
import sys

FORBIDDEN_PATH_PREFIXES = (
    '.local/',
    '.runtime/',
    'dist/',
)

FORBIDDEN_EXACT_PATHS = {
    '.local',
    '.runtime',
    'dist',
    'local.properties',
    'scripts/connect-mac.command',
    'scripts/nas-authorize-mac.sh',
    'docs/nas-code-sync.md',
}

FORBIDDEN_SUFFIXES = (
    '.keystore',
    '.jks',
)

ENV_NAME_RE = re.compile(r'^\.env(?:\..+)?$')

RFC1918_IPV4_RE = re.compile(
    r'(?<![\d.])'
    r'(?:192\.168\.(?:25[0-5]|2[0-4]\d|1?\d?\d)\.(?:25[0-5]|2[0-4]\d|1?\d?\d)'
    r'|10\.(?:25[0-5]|2[0-4]\d|1?\d?\d)\.(?:25[0-5]|2[0-4]\d|1?\d?\d)\.(?:25[0-5]|2[0-4]\d|1?\d?\d)'
    r'|172\.(?:1[6-9]|2\d|3[01])\.(?:25[0-5]|2[0-4]\d|1?\d?\d)\.(?:25[0-5]|2[0-4]\d|1?\d?\d))'
    r'(?![\d.])'
)

PERSONAL_PATH_RE = re.compile(
    r'(?:/Users/(?!(?:<[^>]+>|username|your-user|example|runner)\b)[A-Za-z0-9._-]+/'
    r'|/home/(?!(?:<[^>]+>|username|your-user|example|runner)\b)[A-Za-z0-9._-]+/'
    r'|C:\\Users\\(?!(?:<[^>]+>|username|your-user|example|runner)\b)[A-Za-z0-9._-]+\\)'
)

PRIVATE_KEY_HEADER_RE = re.compile(
    r'-----BEGIN (?:RSA |EC |DSA |OPENSSH |ENCRYPTED )?PRIVATE KEY-----'
)

SSH_PUBKEY_RE = re.compile(
    r'\b(?:ssh-ed25519|ssh-rsa|ecdsa-sha2-nistp(?:256|384|521))\s+[A-Za-z0-9+/]{32,}={0,2}'
)

ADB_CLI_SERIAL_RE = re.compile(
    r'\badb\s+-s\s+["\']?([A-Za-z0-9._:-]{6,})["\']?'
)

ADB_PEER_GUID_RE = re.compile(
    r'\badb-([A-Za-z0-9]{6,})-[A-Za-z0-9]{4,}\b'
)

SYNTHETIC_SERIAL_PREFIXES = (
    'emulator-',
    'testdev',
    'device',
    'example',
    'sample',
    'dummy',
    'mock',
    'fake',
    'serial',
)

# Synthetic redaction unit tests intentionally embed fake PEM headers to verify redaction.
PRIVATE_KEY_ALLOWLIST_PATHS = {
    'app/src/test/java/cn/paperfly/workbench/activation/DiagnosticRedactorTest.java',
    'app/src/test/java/cn/paperfly/workbench/activation/ShellV2ResultTest.java',
}

# Android emulator host loopback (10.0.2.2) is a well-known non-personal AOSP constant.
IPV4_ALLOWLIST_VALUES = {
    '10.0.2.2',
}


def _run_git(repo_root: Path, args: list[str]) -> subprocess.CompletedProcess[bytes]:
    return subprocess.run(
        ['git', '-C', str(repo_root), *args],
        capture_output=True,
        check=False,
    )


def _list_git_index_entries(repo_root: Path) -> list[tuple[str, str, str]] | None:
    """Return [(mode, blob_sha, rel_path)] from git index, or None if not a git repo."""
    result = _run_git(repo_root, ['ls-files', '-s', '-z'])
    if result.returncode != 0:
        return None
    raw = result.stdout.decode('utf-8', errors='surrogateescape')
    entries: list[tuple[str, str, str]] = []
    for record in raw.split('\0'):
        if not record:
            continue
        meta, _, rel = record.partition('\t')
        parts = meta.split()
        if len(parts) >= 2 and rel:
            entries.append((parts[0], parts[1], rel))
    return entries


def _list_filesystem_files(repo_root: Path) -> list[str]:
    files: list[str] = []
    for path in sorted(repo_root.rglob('*')):
        rel = path.relative_to(repo_root).as_posix()
        if rel.startswith(('.git/', '.runtime/', '.local/', '.gradle/', 'dist/')) or '/build/' in f'/{rel}':
            continue
        if path.is_symlink() or path.is_file():
            files.append(rel)
    return files


def load_local_blocklist(blocklist_path: Path) -> list[str]:
    if not blocklist_path.is_file():
        return []
    terms: list[str] = []
    for line in blocklist_path.read_text(encoding='utf-8', errors='replace').splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith('#'):
            continue
        terms.append(stripped)
    return terms


def _is_forbidden_path(rel_path: str) -> str | None:
    norm = rel_path.replace('\\', '/')
    if norm in FORBIDDEN_EXACT_PATHS:
        return 'forbidden local-only path'
    for prefix in FORBIDDEN_PATH_PREFIXES:
        if norm.startswith(prefix):
            return f'forbidden local/generated directory ({prefix})'
    name = Path(norm).name
    if ENV_NAME_RE.match(name) and name != '.env.example':
        return 'local .env file must not be tracked'
    for suffix in FORBIDDEN_SUFFIXES:
        if norm.endswith(suffix):
            return f'keystore artifact ({suffix}) must not be tracked'
    return None


def _is_binary(data: bytes) -> bool:
    return b'\x00' in data[:8192]


def _looks_like_real_serial(token: str) -> bool:
    lower = token.lower()
    if any(lower.startswith(prefix) for prefix in SYNTHETIC_SERIAL_PREFIXES):
        return False
    if token.startswith(('$', '<', '{')) or ':' in token:
        return False
    # Real ADB serials usually contain digits (or mixed hex/alphanumeric >= 8 chars).
    return any(ch.isdigit() for ch in token)


def _scan_text(
    norm: str,
    text: str,
    local_terms: list[str],
    scope_prefix: str = '',
) -> list[str]:
    errors: list[str] = []
    label = f'{scope_prefix}{norm}'
    for lineno, line in enumerate(text.splitlines(), start=1):
        for match in RFC1918_IPV4_RE.finditer(line):
            ip = match.group(0)
            if ip not in IPV4_ALLOWLIST_VALUES:
                errors.append(f'{label}:{lineno}: private LAN IPv4 address ({ip})')

        if PERSONAL_PATH_RE.search(line):
            errors.append(f'{label}:{lineno}: personal local home path')

        if norm not in PRIVATE_KEY_ALLOWLIST_PATHS and PRIVATE_KEY_HEADER_RE.search(line):
            errors.append(f'{label}:{lineno}: private key material')

        if SSH_PUBKEY_RE.search(line):
            errors.append(f'{label}:{lineno}: embedded SSH public/host key')

        for match in ADB_CLI_SERIAL_RE.finditer(line):
            if _looks_like_real_serial(match.group(1)):
                errors.append(f'{label}:{lineno}: hardcoded ADB device serial')
                break

        for match in ADB_PEER_GUID_RE.finditer(line):
            if _looks_like_real_serial(match.group(1)):
                errors.append(f'{label}:{lineno}: hardcoded ADB peer device serial')
                break

        for term in local_terms:
            if term in line:
                errors.append(f'{label}:{lineno}: matched local blocklist entry')
                break

    return errors


def _read_git_blob(repo_root: Path, blob_sha: str) -> bytes:
    result = _run_git(repo_root, ['cat-file', 'blob', blob_sha])
    if result.returncode != 0:
        raise RuntimeError(f'Unable to read git blob {blob_sha}')
    return result.stdout


def _check_symlink_target(norm: str, target_text: str, local_terms: list[str], scope_prefix: str = '') -> list[str]:
    errors: list[str] = []
    label = f'{scope_prefix}{norm}'
    if target_text.startswith('/') or '..' in Path(target_text).parts:
        errors.append(f'{label}: tracked symlink escapes repository or uses absolute path')
    errors.extend(_scan_text(norm, target_text, local_terms, scope_prefix=scope_prefix))
    return errors


def check_repo(
    repo_root: Path,
    tracked_files: list[str] | None = None,
    blocklist_path: Path | None = None,
) -> list[str]:
    errors: list[str] = []
    resolved_blocklist = (
        blocklist_path
        if blocklist_path is not None
        else repo_root / '.local' / 'hygiene-blocklist.txt'
    )
    local_terms = load_local_blocklist(resolved_blocklist)

    if tracked_files is not None:
        for rel in sorted(tracked_files):
            norm = rel.replace('\\', '/')
            path_reason = _is_forbidden_path(norm)
            if path_reason:
                errors.append(f'{norm}: {path_reason}')
                continue
            full = repo_root / norm
            if full.is_symlink():
                errors.extend(_check_symlink_target(norm, str(full.readlink()), local_terms))
                continue
            if not full.is_file():
                continue
            raw = full.read_bytes()
            if _is_binary(raw):
                continue
            errors.extend(_scan_text(norm, raw.decode('utf-8', errors='replace'), local_terms))
        return errors

    index_entries = _list_git_index_entries(repo_root)
    if index_entries is None:
        return check_repo(
            repo_root,
            tracked_files=_list_filesystem_files(repo_root),
            blocklist_path=resolved_blocklist,
        )

    for mode, blob_sha, rel in sorted(index_entries, key=lambda item: item[2]):
        norm = rel.replace('\\', '/')
        path_reason = _is_forbidden_path(norm)
        if path_reason:
            errors.append(f'{norm}: {path_reason}')
            continue

        # 1. Check staged index blob (prevents committing staged secrets hidden by clean working tree).
        staged_raw = _read_git_blob(repo_root, blob_sha)
        if mode == '120000':
            errors.extend(
                _check_symlink_target(
                    norm,
                    staged_raw.decode('utf-8', errors='replace'),
                    local_terms,
                    scope_prefix='[staged] ',
                )
            )
        elif not _is_binary(staged_raw):
            errors.extend(
                _scan_text(
                    norm,
                    staged_raw.decode('utf-8', errors='replace'),
                    local_terms,
                    scope_prefix='[staged] ',
                )
            )

        # 2. Also check current working-tree file without following symlinks.
        full = repo_root / norm
        if full.is_symlink():
            errors.extend(_check_symlink_target(norm, str(full.readlink()), local_terms))
            continue
        if not full.is_file():
            continue
        wt_raw = full.read_bytes()
        if wt_raw == staged_raw or _is_binary(wt_raw):
            continue
        errors.extend(_scan_text(norm, wt_raw.decode('utf-8', errors='replace'), local_terms))

    return errors


def check_rev_range(
    repo_root: Path,
    rev_range: str,
    blocklist_path: Path | None = None,
) -> list[str]:
    """Audit all non-deleted files touched by every commit in `rev_range`."""
    errors: list[str] = []
    resolved_blocklist = (
        blocklist_path
        if blocklist_path is not None
        else repo_root / '.local' / 'hygiene-blocklist.txt'
    )
    local_terms = load_local_blocklist(resolved_blocklist)

    commits_res = _run_git(repo_root, ['rev-list', rev_range])
    if commits_res.returncode != 0:
        raise RuntimeError(f'Invalid rev-range {rev_range}: {commits_res.stderr.decode("utf-8", errors="replace").strip()}')
    commits = [line.strip() for line in commits_res.stdout.decode('utf-8').splitlines() if line.strip()]
    seen_blob_paths: set[tuple[str, str]] = set()

    for commit in commits:
        short = commit[:7]
        diff_res = _run_git(repo_root, ['diff-tree', '--root', '--no-commit-id', '-r', '-z', '--raw', commit])
        if diff_res.returncode != 0:
            raise RuntimeError(f'git diff-tree failed for {commit}')
        tokens = diff_res.stdout.decode('utf-8', errors='surrogateescape').split('\0')
        idx = 0
        while idx < len(tokens):
            header = tokens[idx]
            idx += 1
            if not header or not header.startswith(':'):
                continue
            if idx >= len(tokens):
                break
            path = tokens[idx]
            idx += 1
            parts = header[1:].split()
            if len(parts) < 5:
                continue
            new_mode, new_sha, status = parts[1], parts[3], parts[4]
            if status.startswith('D') or new_mode == '000000':
                continue
            if status.startswith(('R', 'C')):
                if idx >= len(tokens):
                    break
                path = tokens[idx]
                idx += 1

            norm = path.replace('\\', '/')
            path_reason = _is_forbidden_path(norm)
            if path_reason:
                errors.append(f'[{short}] {norm}: {path_reason}')
                continue

            key = (norm, new_sha)
            if key in seen_blob_paths:
                continue
            seen_blob_paths.add(key)

            raw = _read_git_blob(repo_root, new_sha)
            if new_mode == '120000':
                errors.extend(
                    _check_symlink_target(
                        norm,
                        raw.decode('utf-8', errors='replace'),
                        local_terms,
                        scope_prefix=f'[{short}] ',
                    )
                )
            elif not _is_binary(raw):
                errors.extend(
                    _scan_text(
                        norm,
                        raw.decode('utf-8', errors='replace'),
                        local_terms,
                        scope_prefix=f'[{short}] ',
                    )
                )

    return errors


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description='Check repository hygiene for public publishing.')
    parser.add_argument('repo_root', nargs='?', default=str(Path(__file__).resolve().parents[1]))
    parser.add_argument('--rev-range', dest='rev_range', help='Audit all commits in a git rev range (e.g. origin/dev..HEAD).')
    args = parser.parse_args(argv[1:])

    repo_root = Path(args.repo_root).resolve()
    errors = check_rev_range(repo_root, args.rev_range) if args.rev_range else check_repo(repo_root)
    if errors:
        print('Public hygiene check FAILED:', file=sys.stderr)
        print('\n'.join(errors), file=sys.stderr)
        return 1
    scope = f'commits {args.rev_range}' if args.rev_range else 'staged index and working tree'
    print(f'Public hygiene check passed ({scope}).')
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
