#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

echo "=== Ruff lint ==="
backend/.venv/bin/ruff check --config backend/pyproject.toml backend tests scripts/export_openapi.py

echo "=== Backend pytest ==="
backend/.venv/bin/pytest -v tests/

if [[ -x android/gradlew ]]; then
  echo "=== Android unit tests ==="
  (cd android && ANDROID_HOME=/opt/android-sdk ./gradlew testDebugUnitTest --no-daemon)
fi
