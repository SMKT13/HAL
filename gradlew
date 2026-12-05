#!/usr/bin/env sh
# Compatibility entry point. The only Android Gradle project is android/.
set -eu
repo_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
cd "$repo_dir/android"
exec sh ./gradlew "$@"
