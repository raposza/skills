#!/usr/bin/env bash
# run.sh -- run the service locally on the courses in this repository.
# Copyright 2026 bentzn
# SPDX-License-Identifier: Apache-2.0
# Author Claude/bentzn
set -euo pipefail
cd "$(dirname "$0")"

jar=target/flashcards.jar
[ -f "$jar" ] || ./build.sh

port="${FLASHCARDS_PORT:-8080}"
echo "open http://127.0.0.1:$port/"
exec java -jar "$jar" --server.port="$port" --flashcards.courses-dir="$PWD/courses"
