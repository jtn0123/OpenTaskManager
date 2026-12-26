#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

if [[ $# -ge 1 ]]; then
  adb connect "$1"
fi

./gradlew :app:installDebug
echo "Installed OpenTaskManager Android debug build."
