#!/usr/bin/env bash
# Builds the optional TrueHD/DTS decoder: Media3's FFmpeg module (Apache-2.0) around FFmpeg (LGPL-2.1).
# Linux only. Puts an AAR in app/libs, which the app build picks up by itself.
set -euo pipefail

MEDIA3=1.5.1           # Keep in step with media3 in gradle/libs.versions.toml.
FFMPEG=n6.0.1
NDK=26.1.10909125
CMAKE=3.22.1

root="$(cd "$(dirname "$0")/.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
sdk="${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK}"

yes | "$sdk/cmdline-tools/latest/bin/sdkmanager" --install "ndk;$NDK" "cmake;$CMAKE" >/dev/null || true
[ -d "$sdk/ndk/$NDK" ] || { echo "NDK $NDK isn't installed"; exit 1; }

git clone --quiet --depth 1 --branch "$MEDIA3" https://github.com/androidx/media.git "$work/media"
git clone --quiet --depth 1 --branch "$FFMPEG" https://github.com/FFmpeg/FFmpeg.git "$work/ffmpeg"

module="$work/media/libraries/decoder_ffmpeg/src/main"
ln -s "$work/ffmpeg" "$module/jni/ffmpeg"
# API 21 is what Media3 links its wrapper against; building FFmpeg for anything newer leaves symbols missing.
printf "\nandroid.ndkVersion = '%s'\n" "$NDK" >> "$work/media/libraries/decoder_ffmpeg/build.gradle"
# No --enable-gpl or --enable-nonfree, so FFmpeg stays LGPL. Only formats the headset lacks are included.
(cd "$module/jni" && ./build_ffmpeg.sh "$module" "$sdk/ndk/$NDK" linux-x86_64 21 truehd mlp dca)
(cd "$work/media" && ./gradlew --quiet :lib-decoder-ffmpeg:assembleRelease)

mkdir -p "$root/app/libs" "$root/app/src/main/assets/licenses"
find "$work/media/libraries/decoder_ffmpeg" -name '*release.aar' -exec cp {} "$root/app/libs/media3-ffmpeg-decoder.aar" \;
[ -f "$root/app/libs/media3-ffmpeg-decoder.aar" ] || { echo "No AAR was produced"; exit 1; }
cp "$work/ffmpeg/COPYING.LGPLv2.1" "$root/app/src/main/assets/licenses/FFmpeg-LGPL-2.1.txt"
echo "Built app/libs/media3-ffmpeg-decoder.aar"
