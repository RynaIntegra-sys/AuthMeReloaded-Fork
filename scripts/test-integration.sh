#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")/.."
exec ./mvnw -V -B -Pintegration-tests clean verify "$@"
