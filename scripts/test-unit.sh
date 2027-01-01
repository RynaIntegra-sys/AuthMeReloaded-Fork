#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")/.."
exec ./mvnw -V -B clean verify "$@"
