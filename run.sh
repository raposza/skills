#!/usr/bin/env bash
# run.sh -- run the service locally on the courses in this repository.
# Copyright 2026 bentzn
# SPDX-License-Identifier: Apache-2.0
# Author Claude/bentzn
set -euo pipefail
cd "$(dirname "$0")"

jar=target/flashcards.jar
# The jar is rebuilt when pom.xml or a file under src/ differs from what it was
# built from: the player is inside the jar. Content, not file times.
stamp=target/.run-sources
now=$(find pom.xml src -type f -print0 | sort -z | xargs -0 sha256sum | sha256sum | cut -d' ' -f1)
if [ ! -f "$jar" ] || [ ! -f "$stamp" ] || [ "$(cat "$stamp")" != "$now" ]; then
  ./build.sh
  printf '%s\n' "$now" > "$stamp"
fi

port="${FLASHCARDS_PORT:-8080}"
echo "open http://127.0.0.1:$port/"
exec java -jar "$jar" --server.port="$port" --flashcards.courses-dir="$PWD/courses"
