#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SIGNING_ENV="${HOME}/.config/sonos-music-controller/signing.env"

if [[ -f "$SIGNING_ENV" ]]; then
  set -a
  # shellcheck disable=SC1090
  source "$SIGNING_ENV"
  set +a
fi

cd "${REPO_ROOT}/android"
export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-/opt/android-sdk}"

./gradlew --no-daemon testDebugUnitTest assembleRelease
echo "Release APK built under android/app/build/outputs/apk/release/"
