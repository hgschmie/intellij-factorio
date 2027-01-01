# Package and release FDE

Run the commands from the FDE repository. Packaging never bumps versions, edits
pins, moves tags, installs a plugin in the IDE or publishes a release.

## Inputs

Use the [development layout](DEVELOPMENT_LAYOUT.md). The current build host is
Apple silicon with Rosetta, JDK 25, Node/npm, Python 3.11 or later and the
IntelliJ 2026.2 SDK. Set `FMTK_IDEA_PATH` to the SDK's app or Contents directory.
The scripts use the workspace Gradle cache offline. Prepare the dependencies as
described in [Build](../README.md#build), including `bash scripts/build-lsp4ij.sh`.
The local FMTK repository must contain the commit in `toolkit.lock`.

A fresh companion also needs Docker, Homebrew Rust 1.101.0 with rust-src, the
analyzer commit in the local repository and the patched EmmyLua2 checkout.
Use `--emmy-source PATH` if it is outside the standard worktree directory.
Keep the downloaded debugger and stock analyzer archives in that checkout's
`temp/debugger` and `temp/analyzer`. Rust, CMake, Xwin and npm can require
network access to populate caches. Use an absolute `FDE_CARGO_CACHE` to reuse
a cache containing mac-arm64, mac-x64, linux and windows directories.

The analyzer smoke tests run offline. The Linux tests reuse the Rust images
from compilation. Windows tests use the local Wine images
`fde-analyzer-wine:amd64-sid` and `fde-analyzer-wine:arm64-sid`. To prepare
missing images on a new host, run the following once with network access.

```sh
for arch in amd64 arm64; do
  docker build --platform "linux/$arch" -t "fde-analyzer-wine:$arch-sid" - <<'EOF'
FROM debian:sid
RUN apt-get update && apt-get install -y --no-install-recommends wine python3 qemu-user
ENV WINEDEBUG=-all
EOF
done
```

## Build

To build FDE with a companion that has already passed testing, specify its exact ZIP.

```sh
python3 -B scripts/build-plugins.py --emmy-zip ../plugins/IntelliJ-EmmyLua2-0.30.0-245.zip
```

For an analyzer change, set EmmyLua2's `analyzer.lock` to the signed integration
commit first. Supply the intended companion version explicitly.

```sh
python3 -B scripts/build-plugins.py --build-emmy 0.30.0-245 --emmy-only
```

This compiles all six binaries from one Git archive and runs the routing tests.
Both forms of `--build-emmy` check the ZIP and launch each packaged analyzer.
The tests check the version, hover text, diagnostics and a clean shutdown.
Both macOS binaries run locally. Linux and Windows run in disposable Docker
containers. Only Windows x64 under Wine gets `ROSETTA_ADVERTISE_AVX=0` to
avoid a Rosetta assertion during signal handling. This does not change the
shipped binaries. A failed probe stops packaging before copying any ZIP.
See the printed directory under `build/logs/analyzer-smoke-*` for each
platform's `probe.log`, `startup.stderr` and `evidence/probe.stderr`.

Validate the companion before changing FDE's
`emmy-analyzer.lock`. Then use the tested ZIP in the first command. To build
both from source in one run once both pins agree, omit `--emmy-only`.

The packager runs the FDE unit tests for a paired build. It prints a directory
under `build/packages/` containing a manifest and an `upload/` folder with
the installable ZIPs and `SHA256SUMS`. Equal inputs and bytes reuse the same
directory. Compare checksums when repeating builds. Keep the SDK, JDK, operating
system and toolchains fixed because the plugins record build metadata.
To verify the files independently, run `shasum -a 256 -c SHA256SUMS` inside
`upload/`. Copy the package outside `build/` before running Gradle clean.
Use `--copy` to copy verified ZIPs into the respective repositories' `build/distributions/`
and the workspace `plugins/` directory. Existing files with different bytes are
protected. For another development build under the same name, use the new
ZIP in `upload/` directly. The prepared dependencies stay untouched.

## Release

1. Confirm the public version. Commit the release version, dependency pins
   and `docs/releases/VERSION.md` on main. Include links to both plugin
   filenames, SHA256SUMS and GitHub's ZIP and tar.gz source archives, as in
   [1.2.0](releases/1.2.0.md). Use a signed release commit.
2. Build the pair from clean sources. Run the [acceptance checks](ACCEPTANCE.md)
   on these artifacts, including both supported IDE versions, platform and
   debugger tests and plugin verification. For a source build the preview
   checks that the manifest records all six analyzer probes and the matching
   companion ZIP hash. Reusing a tested ZIP skips these probes and requires
   the separate hash approval below.
3. Preview locally. Use the exact package directory printed by the build.
   When using `--emmy-zip`, supply `--approved-emmy-sha256 "$approved_sha256"`
   to both release commands. Take this hash from the original companion test
   record. A source build records the clean client commit instead.

```sh
python3 -B scripts/release.py "$package"
```

4. Review the destination, commit, tag, versions, notes and asset hashes.
   Only after approval, pass the preview SHA-256 to publish.

```sh
python3 -B scripts/release.py "$package" --publish "$preview_sha256"
```

For a new draft, the release command first copies the upload files into a
temporary directory under `build/`, recreating `build/` if necessary. It
verifies those copies against the approved hashes before signing or pushing
the tag. A changed file stops the release before any push.

The command pushes FDE main and the signed tag together without force, then
verifies the GitHub draft against the local notes and all three hashes before
publishing it. The release command requires Git signing and an
authenticated GitHub CLI. If upload fails after the push, the tag can already
exist. Retry the same approved package. A matching draft can resume. Inspect
an incomplete or mismatched draft manually. The script never replaces a tag
or published release. Publish dependency branches and the website separately.
Update public download links after verifying the published assets.

Run the offline regression tests with `python3 -B scripts/test_plugin_release.py`.
