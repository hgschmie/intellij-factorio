#!/usr/bin/env python3
"""Build an isolated, checksummed FDE package or an analyzer-only companion."""
import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

from analyzer_smoke import smoke_test
from plugin_artifacts import (EMMY, FDE, ROOT, check_emmy, check_fde, checksums,
                              digest, git, pin, require, version)

WORKSPACE = ROOT.parent
DEV = WORKSPACE / "dev"
UPSTREAM = WORKSPACE / "upstream"
LSP = DEV / "plugins/lsp4ij"
PACKAGES = ROOT / "build/packages"


def run(*args, cwd=ROOT, **env):
    subprocess.run(args, cwd=cwd, env={**os.environ, **env}, check=True)


def snapshot(repo, target, paths):
    """Copy only build inputs, including local sources for development builds."""
    files = git(repo, "ls-files", "-z", "--cached", "--others", "--exclude-standard", "--", *paths)
    for relative in files.split("\0"):
        if relative and (repo / relative).is_file():
            dest = target / relative
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(repo / relative, dest)


def gradle(repo, *tasks, **env):
    home = DEV / "build-home"
    run("bash", "gradlew", "--no-daemon", "--no-configuration-cache", "--offline",
        "--max-workers=4", "--no-watch-fs", *tasks, cwd=repo, GRADLE_USER_HOME=str(DEV / "cache/gradle"),
        JAVA_HOME=os.getenv("FMTK_JAVA_HOME", "/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home"),
        JAVA_TOOL_OPTIONS=f"-Duser.home={home} -Djava.io.tmpdir={DEV / 'tmp'}",
        TMPDIR=str(DEV / "tmp"), _JAVA_OPTIONS="-Djava.awt.headless=true -Dapple.awt.UIElement=true", **env)


def compile_emmy(tmp, source, sdk, revision, number):
    require(re.fullmatch(r"\d+\.\d+\.\d+-\d+", number), "Expected an EmmyLua2 version such as 0.30.0-244")
    require(pin(source / "analyzer.lock") == revision, "EmmyLua2 and FDE analyzer pins disagree")
    servers = tmp / "servers"
    run("bash", ROOT / "scripts/build-analyzers.sh", revision, servers)
    client = tmp / "Intellij-EmmyLua2"
    snapshot(source, client, ["src", "gen", "native", "scripts", "gradle", "gradlew", "*.kts",
                              "gradle.properties", "analyzer.lock", "licenses", "LICENSE"])
    # Gradle uses cached debugger archives. Do not inherit generated resources or old extractions.
    for folder in ("analyzer", "debugger"):
        shutil.copytree(source / "temp" / folder, client / "temp" / folder)
    binary = servers / "darwin-arm64/emmylua_ls"
    server_version = subprocess.check_output([binary, "--version"], text=True).strip().split()[-1]
    require(number.split("-")[0] == server_version, f"Expected analyzer {server_version} in the plugin version")
    gradle(client, "-I", "scripts/routing-test.init.gradle", f"-PlocalPlatformPath={sdk}",
           f"-PlocalLsp4ijPath={LSP}", f"-PpatchedAnalyzerDir={servers}", f"-PlocalAnalyzerPath={binary}",
           f"-PruntimeProbeBinary={binary}", "test", "buildPlugin", RUNNER_NUMBER=number.split("-")[1])
    archive = client / "build/distributions" / f"{EMMY}-{number}.zip"
    check_emmy(archive, revision, servers)
    return archive


def compile_fde(tmp, sdk, emmy, number, toolkit):
    target = tmp / FDE
    snapshot(ROOT, target, ["src", "gradle", "gradlew", "*.kts", "*.lock", "LICENSE"])
    # npm ci and esbuild may replace entire directories. Keep them off the shared checkout.
    fmtk = tmp / "fmtk"
    run("git", "clone", "--quiet", "--local", "--no-checkout", UPSTREAM / "vscode-factoriomod-debug", fmtk)
    run("git", "checkout", "--quiet", "--detach", toolkit, cwd=fmtk)
    (tmp / "dev/cache").mkdir(parents=True)
    (tmp / "dev/cache/npm").symlink_to(DEV / "cache/npm", target_is_directory=True)
    run("unzip", "-q", emmy, "-d", tmp / "prepared")
    gradle(target, f"-PideaPath={sdk}", f"-Plsp4ijPath={LSP}", f"-PemmyPath={tmp / 'prepared' / EMMY}",
           f"-PtoolkitPath={fmtk}", "test", "buildPlugin")
    archive = target / "build/distributions" / f"{FDE}-{number}.zip"
    check_fde(archive, number, toolkit)
    return archive


def save_package(tmp, files, metadata):
    bundle = tmp / "package"
    upload = bundle / "upload"
    upload.mkdir(parents=True)
    for file in files:
        shutil.copyfile(file, upload / file.name)
    sums = upload / "SHA256SUMS"
    sums.write_text(checksums(files))
    metadata["checksums"] = digest(sums)
    manifest = bundle / "manifest.json"
    manifest.write_text(json.dumps(metadata, indent=2, sort_keys=True) + "\n")
    destination = PACKAGES / digest(manifest)
    if destination.exists():
        for file in [manifest, sums, *files]:
            existing = destination / ("." if file == manifest else "upload") / file.name
            require(digest(existing) == digest(file), f"Package changed on disk: {existing}")
    else:
        bundle.rename(destination)
    return destination


def copy_plugins(files):
    destinations = []
    for file in files:
        repo = ROOT if file.name.startswith(FDE + "-") else UPSTREAM / "Intellij-EmmyLua2"
        destinations.extend([(file, repo / "build/distributions" / file.name),
                             (file, WORKSPACE / "plugins" / file.name)])
    for src, dst in destinations:
        require(not dst.exists() or digest(src) == digest(dst), f"Refusing to replace {dst}")
    for src, dst in destinations:
        if not dst.exists():
            dst.parent.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(dir=dst.parent) as temp:
                copy = Path(temp) / dst.name
                shutil.copyfile(src, copy)
                os.link(copy, dst)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    choice = parser.add_mutually_exclusive_group(required=True)
    choice.add_argument("--emmy-zip", type=Path, help="Use this exact validated companion")
    choice.add_argument("--build-emmy", metavar="VERSION", help="Build EmmyLua2 and smoke-test all six analyzers")
    parser.add_argument("--emmy-source", type=Path, default=UPSTREAM / "Intellij-EmmyLua2-worktrees/patched-build")
    parser.add_argument("--emmy-only", action="store_true", help="Skip the FDE build")
    parser.add_argument("--copy", action="store_true", help="Also copy ZIPs to the workspace plugins directory")
    parser.add_argument("--idea", type=Path, default=os.getenv("FMTK_IDEA_PATH"), help="IntelliJ 262 SDK")
    args = parser.parse_args()
    require(args.idea, "Supply --idea or FMTK_IDEA_PATH")
    sdk = args.idea.resolve()
    if (sdk / "Contents").is_dir():
        sdk /= "Contents"
    build = json.loads((sdk / "Resources/product-info.json").read_text())["buildNumber"]
    require(build.startswith("262."), "Build both supported IDE versions with SDK 262")
    require((ROOT / "lsp4ij.lock").read_bytes() == (LSP / "artifact.lock").read_bytes(),
            "Prepare the pinned LSP4IJ with scripts/build-lsp4ij.sh")
    number = version(ROOT)
    (DEV / "tmp").mkdir(parents=True, exist_ok=True)
    (DEV / "build-home").mkdir(exist_ok=True)
    (DEV / "cache/npm").mkdir(parents=True, exist_ok=True)
    # A new analyzer is validated in the companion before FDE adopts its pin.
    revision = pin(args.emmy_source / "analyzer.lock" if args.emmy_only else ROOT / "emmy-analyzer.lock")
    toolkit = pin(ROOT / "toolkit.lock")
    commit = git(ROOT, "rev-parse", "HEAD")
    dirty = bool(git(ROOT, "status", "--porcelain"))
    if not args.emmy_only and not number.endswith("-dev"):
        require(not dirty, "Commit the release sources before building a stable package")
    metadata = dict(commit=commit, dirty=dirty, sdk=build, analyzer=revision,
                    lsp4ij=json.loads((ROOT / "lsp4ij.lock").read_text()))
    PACKAGES.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=PACKAGES) as temporary:
        tmp = Path(temporary)
        if args.build_emmy:
            source = args.emmy_source.resolve()
            metadata["client_source"] = "checkout"
            metadata["client_commit"] = git(source, "rev-parse", "HEAD")
            metadata["client_dirty"] = bool(git(source, "status", "--porcelain"))
            if not args.emmy_only and not number.endswith("-dev"):
                require(not metadata["client_dirty"], "Commit the companion changes before a release build")
            emmy = compile_emmy(tmp, source, sdk, revision, args.build_emmy)
            metadata["analyzer_smoke"] = smoke_test(emmy, args.build_emmy, tmp)
            require(metadata["client_commit"] == git(source, "rev-parse", "HEAD")
                    and (metadata["client_dirty"] or not git(source, "status", "--porcelain")),
                    "EmmyLua2 changed while building")
        else:
            emmy = tmp / args.emmy_zip.name
            shutil.copyfile(args.emmy_zip, emmy)
            metadata.update(client_source="archive", client_sha256=digest(emmy))
        metadata["emmy"] = check_emmy(emmy, revision)
        files = [emmy]
        if not args.emmy_only:
            files.append(compile_fde(tmp, sdk, emmy, number, toolkit))
            metadata.update(fde=number, fmtk=toolkit)
        if args.build_emmy:
            require(digest(emmy) == metadata["analyzer_smoke"]["sha256"], "Tested companion changed before packaging")
        require(commit == git(ROOT, "rev-parse", "HEAD") and (dirty or not git(ROOT, "status", "--porcelain")),
                "FDE changed while building")
        destination = save_package(tmp, files, metadata)
        print("Package:", destination, flush=True)
        if args.copy:
            copy_plugins(files)


if __name__ == "__main__":
    main()
