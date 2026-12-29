#!/usr/bin/env python3
"""Preview an FDE release. Only --publish with the preview digest writes to GitHub."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

from plugin_artifacts import (EMMY, FDE, PLATFORMS, ROOT, check_emmy, check_fde, checksums, digest,
                              git, pin, require, version)

REPOSITORY = "hgschmie/intellij-factorio"
HOSTED_REPO = "github.com/" + REPOSITORY
URL = "https://" + HOSTED_REPO


def plan(repo, package, approved_emmy_sha256=None):
    number = version(repo)
    require(not number.endswith("-dev"), "Development versions cannot be released")
    tag = "v" + number
    manifest = package / "manifest.json"
    inputs = json.loads(manifest.read_text())
    require(not inputs["dirty"] and not inputs.get("client_dirty"), "Package came from a dirty checkout")
    require(git(repo, "branch", "--show-current") == "main" and not git(repo, "status", "--porcelain"),
            "Release from a clean main checkout")
    head = git(repo, "rev-parse", "HEAD")
    require(inputs["commit"] == head and inputs.get("fde") == number, "Package is for another FDE commit or version")
    revision = pin(repo / "emmy-analyzer.lock")
    toolkit = pin(repo / "toolkit.lock")
    require(inputs["analyzer"] == revision and inputs["fmtk"] == toolkit and
            inputs["lsp4ij"] == json.loads((repo / "lsp4ij.lock").read_text()), "Release pins changed")
    upload = package / "upload"
    require(re.fullmatch(r"\d+\.\d+\.\d+-\d+", inputs["emmy"]), "Invalid companion version")
    emmy = upload / f"{EMMY}-{inputs['emmy']}.zip"
    fde = upload / f"{FDE}-{number}.zip"
    sums = upload / "SHA256SUMS"
    require(set(upload.iterdir()) == {emmy, fde, sums}, "Expected just two plugin ZIPs and SHA256SUMS")
    require(digest(sums) == inputs["checksums"] and sums.read_bytes() == checksums([emmy, fde]).encode(),
            "Release checksums do not match")
    if inputs.get("client_source") == "archive":
        require(inputs["client_sha256"] == digest(emmy) == approved_emmy_sha256,
                "Supply --approved-emmy-sha256 with the hash of the independently validated companion")
    else:
        require(inputs.get("client_source") == "checkout" and inputs.get("client_dirty") is False
                and re.fullmatch("[a-f0-9]{40}", inputs.get("client_commit", "")),
                "Missing clean EmmyLua2 source revision")
        require(inputs.get("analyzer_smoke") == {"sha256": digest(emmy), "platforms": list(PLATFORMS)},
                "Missing or mismatched six-platform analyzer tests for this companion ZIP")
    check_emmy(emmy, revision)
    check_fde(fde, number, toolkit)
    notes = git(repo, "show", f"{head}:docs/releases/{number}.md")
    files = {file.name: digest(file) for file in (emmy, fde, sums)}
    for file in files:
        require(f"{URL}/releases/download/{tag}/{file}" in notes, f"Missing download link for {file}")
    for ext in ("zip", "tar.gz"):
        require(f"{URL}/archive/refs/tags/{tag}.{ext}" in notes, f"Missing {ext} source link")
    return dict(repository=REPOSITORY, tag=tag, commit=head, assets=files, notes=notes,
                title="Factorio Development Environment " + number, inputs=inputs)


def fingerprint(release):
    return sha256(json.dumps(release, sort_keys=True).encode()).hexdigest()


def verify_hosted(release, hosted):
    require(hosted["tag_name"] == release["tag"] and hosted["name"] == release["title"]
            and not hosted["prerelease"], "Unexpected release metadata")
    require(hosted["body"].replace("\r\n", "\n").strip() == release["notes"], "Hosted notes differ")
    assets = hosted["assets"]
    actual = {item["name"]: item["digest"] for item in assets if item["state"] == "uploaded"}
    expected = {name: "sha256:" + value for name, value in release["assets"].items()}
    require(len(assets) == len(expected) and actual == expected, "Hosted files differ from the approved package")


def api(path, *args):
    return json.loads(subprocess.check_output(["gh", "api", "--hostname", "github.com", f"repos/{REPOSITORY}/{path}", *args]))


def publish_tag(repo, release):
    head, tag = release["commit"], release["tag"]
    push_urls = git(repo, "remote", "get-url", "--push", "--all", "origin")
    require(push_urls in (URL, URL + ".git", f"git@github.com:{REPOSITORY}.git"),
            "Unexpected push destination for origin")
    git(repo, "verify-commit", head)
    ref = "refs/tags/" + tag
    if not git(repo, "tag", "--list", tag):
        if git(repo, "ls-remote", "--refs", push_urls, ref):
            git(repo, "fetch", "--no-tags", push_urls, f"{ref}:{ref}")
        else:
            git(repo, "tag", "-s", "-m", release["title"], tag, head)
    git(repo, "verify-tag", ref)
    require(git(repo, "rev-parse", ref + "^{commit}") == head, "Local tag targets another commit")
    # No forced updates. A moved main or different remote tag rejects both updates.
    git(repo, "push", "--atomic", "origin", f"{head}:refs/heads/main", f"{ref}:{ref}")
    remote = api("git/ref/tags/" + tag)["object"]
    require(remote["type"] == "tag" and remote["sha"] == git(repo, "rev-parse", ref), "Remote tag differs")


def publish(repo, package, release):
    tag = release["tag"]
    pages = api("releases", "--paginate", "--slurp")
    existing = [item for page in pages for item in page if item["tag_name"] == tag]
    require(len(existing) <= 1, "Ambiguous existing release")
    if existing:
        verify_hosted(release, existing[0])
        require(existing[0]["draft"], "This release is already published")
        publish_tag(repo, release)
        identifier = existing[0]["id"]
    else:
        build = repo / "build"
        build.mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(dir=build) as tmp:
            notes = Path(tmp) / "notes.md"
            notes.write_text(release["notes"] + "\n")
            # Prepare the upload and check its hashes before making the tag public.
            assets = []
            for name, expected in release["assets"].items():
                file = Path(tmp) / name
                shutil.copyfile(package / "upload" / name, file)
                require(digest(file) == expected, f"{name} changed after preview")
                assets.append(file)
            publish_tag(repo, release)
            subprocess.run(["gh", "release", "create", tag, "--repo", HOSTED_REPO, "--draft",
                            "--verify-tag", "--title", release["title"], "--notes-file", notes, *assets], check=True)
        identifier = int(subprocess.check_output(["gh", "release", "view", tag, "--repo", HOSTED_REPO,
                                                  "--json", "databaseId", "--jq", ".databaseId"]))
    path = f"releases/{identifier}"
    draft = api(path)
    verify_hosted(release, draft)
    require(draft["draft"], "Expected a draft release")
    api(path, "--method", "PATCH", "-F", "draft=false")
    final = api(path)
    verify_hosted(release, final)
    require(not final["draft"], "Release is still a draft")
    print(final["html_url"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("package", type=Path, help="Directory printed by build-plugins.py")
    parser.add_argument("--approved-emmy-sha256", help="Required for a separately tested companion ZIP")
    parser.add_argument("--publish", metavar="PREVIEW_SHA256", help="Push main and the signed tag, then publish")
    args = parser.parse_args()
    release = plan(ROOT, args.package, args.approved_emmy_sha256)
    token = fingerprint(release)
    print(json.dumps(release, indent=2, sort_keys=True))
    print("Preview SHA-256", token, flush=True)
    if args.publish is not None:
        require(token == args.publish, "Preview changed. Inspect the new release before publishing.")
        publish(ROOT, args.package, release)


if __name__ == "__main__":
    main()
