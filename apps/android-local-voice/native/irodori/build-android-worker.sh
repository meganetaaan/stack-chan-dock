#!/usr/bin/env bash
# Offline Android arm64 worker build. Inputs are existing local files only.
set -euo pipefail
export LC_ALL=C TZ=UTC
if [[ $# -ne 3 ]]; then
    printf 'usage: %s IRODORI_GIT_CHECKOUT ANDROID_NDK OUTPUT_DIR\n' "$0" >&2
    exit 2
fi
src=$(realpath "$1")
ndk=$(realpath "$2")
out=$(realpath -m "$3")
pin=76a4b6505d38878f9ba7428b16a991ce5d1f4204
patch="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)/irodori-cpu-v0.2.0-arm64-worker.patch"
[[ $(git -C "$src" rev-parse --verify 'refs/tags/v0.2.0^{commit}') == "$pin" ]] || { echo "Wrong v0.2.0 tag" >&2; exit 1; }
printf '%s  %s\n' 7972f6a3b3b6edcbc59807adb10be5af9ca454042431523f3cdcc9b18b6a2589 "$patch" | sha256sum -c -
grep -Eq '^Pkg.Revision[[:space:]]*=[[:space:]]*30\.0\.16248370[[:space:]]*$' "$ndk/source.properties" || { echo "Use NDK 30.0.16248370" >&2; exit 1; }
export SOURCE_DATE_EPOCH
SOURCE_DATE_EPOCH=$(git -C "$src" show -s --format=%ct "$pin")
work=$(mktemp -d "${TMPDIR:-/tmp}/irodori-worker.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
mkdir -p "$work/source" "$out"
git -C "$src" archive "$pin" | tar -x -C "$work/source"
(
    cd "$work/source"
    git apply --check "$patch"
    git apply "$patch"
)
cmake -S "$work/source" -B "$work/build" -G Ninja \
    "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release "-DCMAKE_CXX_FLAGS=-ffile-prefix-map=$work=/irodori-build"
cmake --build "$work/build" --target irodori-worker -j "${IRODORI_BUILD_JOBS:-3}"
llvm="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
"$llvm/llvm-strip" --strip-unneeded -o "$out/libirodori_worker.so" "$work/build/libirodori_worker.so"
install -m 0644 "$work/source/LICENSE" "$out/LICENSE-irodori-cpu.txt"
install -m 0644 "$ndk/NOTICE" "$out/NOTICE-android-ndk.txt"
install -m 0644 "$ndk/NOTICE.toolchain" "$out/NOTICE-android-ndk-toolchain.txt"
"$llvm/llvm-readelf" -l -d "$out/libirodori_worker.so" > "$out/worker-elf.txt"
grep -q '/system/bin/linker64' "$out/worker-elf.txt"
grep -q 'NOW PIE' "$out/worker-elf.txt"
awk '$1 == "LOAD" && $NF != "0x4000" {exit 1}' "$out/worker-elf.txt"
(cd "$out"; sha256sum libirodori_worker.so > worker.sha256)