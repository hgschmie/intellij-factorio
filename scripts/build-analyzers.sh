#!/bin/bash
# Compile one Git tree for every runtime shipped in the EmmyLua2 companion.
set -euo pipefail
workspace="$(cd "$(dirname "$0")/../.." && pwd)"
repo="$workspace/upstream/emmylua-analyzer-rust"
revision=${1:?expected full analyzer commit}
out=${2:?expected new absolute output directory}
[[ $out == /* ]] || { echo 'Expected an absolute output path' >&2; exit 1; }
[[ $(uname -sm) == 'Darwin arm64' ]] || { echo 'Build on Apple silicon with Rosetta' >&2; exit 1; }
[[ $(git -C "$repo" rev-parse --verify --end-of-options "$revision^{commit}") == "$revision" ]] || {
    echo 'Expected a full commit ID in the analyzer repository' >&2
    exit 1
}
[[ $(rustc --version) == 'rustc 1.100.1 '* ]] || { echo 'Expected Rust 1.100.1' >&2; exit 1; }

# Cargo caches are shared across runs. Never use their contents as the source tree.
cache=${FDE_CARGO_CACHE:-"$workspace/dev/cache/fde-analyzers"}
export CARGO_HOME="$workspace/dev/cache/cargo" TMPDIR="$workspace/dev/tmp"
mkdir -p "$CARGO_HOME" "$TMPDIR"

mkdir "$out"
mkdir -p "$cache" "$out"/{darwin,linux,win32}-{arm64,x64}
scratch=$(mktemp -d "$workspace/dev/tmp/analyzer.XXXXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
git -C "$repo" archive --format=tar "$revision" > "$scratch/source.tar"
mkdir "$scratch/src"
tar -xmf "$scratch/source.tar" -C "$scratch/src"
cd "$scratch/src"
unset CARGO_PROFILE_RELEASE_DEBUG RUSTFLAGS CARGO_ENCODED_RUSTFLAGS
export SOURCE_DATE_EPOCH=$(git -C "$repo" show -s --format=%ct "$revision")

mac() {
    local triple=$1 arch=$2
    local target="$cache/mac-$arch"
    # Homebrew Rust ships the native standard library. Build std for Rosetta.
    if [[ $arch == x64 ]]; then
        RUSTC_BOOTSTRAP=1 cargo build -Zbuild-std=std,panic_abort --target "$triple" \
            --locked --release -j4 -p emmylua_ls --target-dir "$target"
        target="$target/$triple"
    else
        cargo build --locked --release -j4 -p emmylua_ls --target-dir "$target"
    fi
    install -m755 "$target/release/emmylua_ls" "$out/darwin-$arch/"
    "$out/darwin-$arch/emmylua_ls" --version
}

linux() {
    local arch=$1 folder=$2 cpu=$3 image=$4 checksum=$5
    mkdir -p "$cache/linux/$arch"
    docker run --rm -i --platform "linux/$arch" -v "$cache/linux/$arch:/cache" \
        -v "$out/linux-$folder:/output" -e CARGO_HOME=/cache/cargo -e CARGO_TARGET_DIR=/cache/target \
        -e RUSTUP_TOOLCHAIN=1.100.1 -e SOURCE_DATE_EPOCH "rust@sha256:$image" bash -euc '
        mkdir /src && cd /src && tar -xmf -
        cmake=cmake-3.31.6-linux-$1
        if [ ! -x "/cache/$cmake/bin/cmake" ]; then
            curl -fsSL "https://github.com/Kitware/CMake/releases/download/v3.31.6/$cmake.tar.gz" -o /tmp/cmake.tar.gz
            echo "$2  /tmp/cmake.tar.gz" | sha256sum -c -
            tar xzf /tmp/cmake.tar.gz -C /cache
        fi
        export CMAKE="/cache/$cmake/bin/cmake"
        cargo build --release --locked -p emmylua_ls
        /cache/target/release/emmylua_ls --version
        install -m755 /cache/target/release/emmylua_ls /output/
    ' build "$cpu" "$checksum" < "$scratch/source.tar"
}

windows() {
    mkdir -p "$cache/windows"
    docker run --rm --platform linux/arm64 -i -v "$cache/windows:/cache" -v "$out:/out" \
        -e CARGO_TARGET_DIR=/cache/target -e XWIN_CACHE_DIR=/cache/xwin -e CARGO_BUILD_JOBS=4 \
        -e SOURCE_DATE_EPOCH --entrypoint bash \
        messense/cargo-xwin@sha256:a1bace76785ef936d6d9622b1f05d64705c2e262f8da15d8510df6ebdb00c4e3 -ec '
        export PATH=/usr/local/cargo/bin:$PATH
        mkdir /src && cd /src && tar -xmf -
        rustup toolchain install 1.100.1 --no-self-update --profile minimal \
            --target x86_64-pc-windows-msvc --target aarch64-pc-windows-msvc
        export RUSTUP_TOOLCHAIN=1.100.1 CARGO_HOME=/cache/cargo
        # The plugin does not ship PDBs. Omit the per-link CodeView identifier.
        for cpu in x86_64 aarch64; do
            cargo xwin rustc --locked --release --target "$cpu-pc-windows-msvc" \
                -p emmylua_ls --bin emmylua_ls -- -C link-arg=/DEBUG:NONE
        done
        install -m755 /cache/target/x86_64-pc-windows-msvc/release/emmylua_ls.exe /out/win32-x64/
        install -m755 /cache/target/aarch64-pc-windows-msvc/release/emmylua_ls.exe /out/win32-arm64/
    ' < "$scratch/source.tar"
}

mac aarch64-apple-darwin arm64 & native=$!
mac x86_64-apple-darwin x64 & intel=$!
linux amd64 x64 x86_64 544d4010f765adba2f996d292a7c7e17ba6e980e9e55752568d861fa292bd601 \
    5a1133ff103c71eb5120e2cc3de922733e7d8a26a98ae716397e8676adb367bf & amd64=$!
linux arm64 arm64 aarch64 6757e19ce30d85d3a0bcbdcbdd629812e31e1ccc6e19a996e04a30777df51a8a \
    b4cc788d63112b2749b40627e719eb5d3b8ed8f00c36d77189f4019cfe64bc9e & arm64=$!
windows & win=$!
failed=0
for pid in "$native" "$intel" "$amd64" "$arm64" "$win"; do
    wait "$pid" || failed=1
done
if ((failed)); then exit 1; fi
for dir in "$out"/*; do
    printf '%s\n' "$revision" > "$dir/analyzer.lock"
done
