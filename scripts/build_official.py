"""Build a verified public APK locally. Never publishes, signs into accounts or changes keys."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "cn.paperfly.workbench"
VERSION = re.compile(r"2\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)")
HOST = re.compile(r"https://(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\.)+[a-zA-Z]{2,63}")


def require(ok, message):
    if not ok:
        raise ValueError(message)


def run(*args, env=None):
    # Keep signer paths, CLI parameters and disassembly out of release logs.
    result = subprocess.run(args, cwd=ROOT, env=env, stdin=subprocess.DEVNULL,
                            stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, errors="replace")
    if result.returncode:
        raise ValueError(f"{Path(args[0]).name} 执行失败，退出码 {result.returncode}。请在本机排查工具和配置。")
    return result.stdout.strip()


def shared_dir():
    common = Path(run("git", "rev-parse", "--git-common-dir"))
    return (ROOT / common).resolve().parent / ".local"


def config(local):
    try:
        profile = json.loads((local / "official-build.json").read_text(encoding="utf-8"))
        reminder = (local / "updates" / "origin").read_text(encoding="utf-8").strip()
        origin = (local / "feedback" / "origin").read_text(encoding="utf-8").strip()
    except (OSError, UnicodeError, json.JSONDecodeError):
        raise ValueError("缺少或无法读取主工作区的 .local/official-build.json、.local/updates/origin 或 .local/feedback/origin") from None
    require(isinstance(profile, dict) and all(isinstance(profile.get(key), str) and profile[key]
            for key in ("signer_sha256", "java_home", "android_home", "build_tools")), "本机发布配置字段不完整")
    require(HOST.fullmatch(origin) and len(origin) <= 261, "反馈地址必须是单个 HTTPS 域名")
    require(re.fullmatch(r"[a-fA-F0-9]{64}", profile["signer_sha256"]), "缺少有效的发布证书 SHA-256")
    require(re.fullmatch(r"\d+\.\d+\.\d+", profile["build_tools"]), "请指定已安装的 Android Build Tools 版本")
    require(HOST.fullmatch(reminder) and len(reminder) <= 261 and reminder.lower() != origin.lower(),
            "自动查新必须使用独立的 HTTPS 域名")
    return profile, origin, reminder


def check_report(report, expected):
    sections = [s for s in report.split("----------") if re.search(r"^Variant: debug$", s, re.M)]
    require(len(sections) == 1, "找不到唯一的 debug 签名配置")
    digests = re.findall(r"^SHA-256: ([0-9A-Fa-f:]+)$", sections[0], re.M)
    require(len(digests) == 1 and digests[0].replace(":", "").lower() == expected.lower(),
            "本机签名与历史发布证书不符，已停止打包。请检查原签名密钥。")


def verify(cert, badging, dex, expected, origin, reminder):
    signers = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([a-fA-F0-9]+)$", cert, re.M)
    require(len(signers) == 1 and signers[0].lower() == expected.lower(), "APK 实际签名不符")
    identity = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging, re.M)
    require(identity and identity[1] == PACKAGE and int(identity[2]) > 144 and VERSION.fullmatch(identity[3]),
            "APK 包名或版本不符合公开稳定版规则")
    for field, value in (("FEEDBACK_ORIGIN", origin), ("REMINDER_ORIGIN", reminder), ("UPDATE_ORIGIN", ""), ("VERSION_NAME", identity[3])):
        values = re.findall(r'^\.field public static final ' + field + r':Ljava/lang/String; = "([^"]*)"$', dex, re.M)
        require(values == [value], f"APK 内 {field} 缺失或不符合官方配置")
    return identity[3], int(identity[2])


def release_head():
    require(run("git", "branch", "--show-current") == "main", "正式打包仅允许 main，联调请使用 candidate")
    require(not run("git", "status", "--porcelain", "--untracked-files=all"), "正式打包要求干净的工作区")
    return run("git", "rev-parse", "--verify", "HEAD")


def export(apk, target, expected_head=None):
    # Each link publishes a complete file without replacing another build's output.
    checksum = target.with_suffix(".apk.sha256")
    try:
        with tempfile.TemporaryDirectory(dir=target.parent) as tmp:
            staged = Path(tmp) / "app.apk"
            receipt = Path(tmp) / "app.sha256"
            shutil.copyfile(apk, staged)
            digest = hashlib.sha256(staged.read_bytes()).hexdigest()
            receipt.write_text(f"{digest}  {target.name}\n", encoding="ascii")
            if expected_head is not None:
                require(release_head() == expected_head, "打包期间 HEAD 已变化，请重新构建")
            try:
                os.link(staged, target)
                os.link(receipt, checksum)
            except BaseException:
                # A signal can arrive after link() succeeds but before Python resumes.
                for source, output in ((receipt, checksum), (staged, target)):
                    try:
                        if os.path.samestat(source.stat(), output.lstat()):
                            output.unlink()
                    except FileNotFoundError:
                        pass
                raise
    except OSError:
        raise ValueError("无法导出，目标可能已存在或不支持硬链接。未覆盖已有产物。") from None


def build(mode):
    profile, origin, reminder = config(shared_dir())
    sdk = Path(profile["android_home"])
    tools = sdk / "build-tools" / profile["build_tools"]
    analyzer = sdk / "cmdline-tools/latest/bin/apkanalyzer"
    java = Path(profile["java_home"])
    for path in (java / "bin/java", tools / "apksigner", tools / "aapt", analyzer):
        require(path.is_absolute() and path.is_file() and os.access(path, os.X_OK),
                f"请检查发布配置和 {path.name} 是否可用")
    expected = profile["signer_sha256"]
    env = dict(os.environ, JAVA_HOME=str(java), ANDROID_HOME=str(sdk), ANDROID_SDK_ROOT=str(sdk),
               PATH=str(java / "bin") + os.pathsep + os.environ["PATH"])
    head = release_head() if mode == "package" else None
    # Explicit project properties take precedence over per-worktree test settings.
    gradle = ["./gradlew", "-q", "-PworkbenchFeedbackOrigin=" + origin,
              "-PworkbenchReminderOrigin=" + reminder, "-PworkbenchUpdateOrigin="]
    check_report(run(*gradle, ":app:signingReport", env=env), expected)
    print("本机工具、反馈与查新配置和历史签名证书预检通过。", flush=True)
    if mode == "check":
        return
    run(*gradle, ":app:assembleDebug", env=env)
    base = ROOT / ("dist" if mode == "package" else ".runtime/official-candidates")
    base.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=base) as tmp:
        apk = Path(tmp) / "candidate.apk"
        shutil.copyfile(ROOT / "app/build/outputs/apk/debug/app-debug.apk", apk)
        version, code = verify(run(tools / "apksigner", "verify", "--print-certs", apk, env=env),
                               run(tools / "aapt", "dump", "badging", apk, env=env),
                               run(analyzer, "dex", "code", "--class", PACKAGE + ".BuildConfig", apk, env=env),
                               expected, origin, reminder)
        if mode == "package":
            target = base / ("v" + version) / f"OpenWorkbench-{version}-public-debug.apk"
        else:
            target = Path(tempfile.mkdtemp(dir=base, prefix="check-")) / f"candidate-{version}-{code}.apk"
        target.parent.mkdir(exist_ok=True)
        export(apk, target, head)
        print("已校验签名、包名、版本、反馈与查新地址及公共更新源。未上传。")
        print(target.relative_to(ROOT))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=("check", "candidate", "package"))
    try:
        build(parser.parse_args().mode)
    except (OSError, ValueError) as exc:
        sys.exit(str(exc) if isinstance(exc, ValueError) else "本地打包失败，请检查工具、配置和输出权限")
