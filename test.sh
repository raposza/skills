#!/usr/bin/env bash
# test.sh -- build with the unit tests, start the jar on the courses in this
# repository and prove the page, the design assets and the course API answer,
# and that every course file was loaded.
# Runs unprivileged out of a temporary directory that is removed on exit.
# Copyright 2026 bentzn
# SPDX-License-Identifier: Apache-2.0
# Author Claude/bentzn
set -euo pipefail
cd "$(dirname "$0")"

jar="$PWD/target/flashcards.jar"
dirCourses="$PWD/courses"
mvn -B clean package

work=$(mktemp -d)
pidApp=""
trap 'if [ -n "$pidApp" ]; then kill "$pidApp" 2>/dev/null || true; fi; rm -rf "$work"' EXIT

port=$(( 32100 + (RANDOM % 800) ))
base="http://127.0.0.1:$port"
fail=0

( cd "$work" && exec java -jar "$jar" --server.port="$port" --flashcards.courses-dir="$dirCourses" ) > "$work/app.log" 2>&1 &
pidApp=$!

up=0
for cntTry in $(seq 1 60); do
  curl -sf "$base/api/courses" -o "$work/courses.json" && { up=1; break; }
  sleep 1
done
if [ "$up" -ne 1 ]; then
  echo "FAIL service did not answer on port $port"
  cat "$work/app.log"
  exit 1
fi

check() {
  local path="$1" want="$2" got
  got=$(curl -s -o /dev/null -w '%{http_code}' "$base$path" || true)
  if [ "$got" = "$want" ]; then
    echo "ok    $want $path"
  else
    echo "FAIL  $path answered $got, expected $want"
    fail=1
  fi
}

check / 200
check /js/app.js 200
check /css/style.css 200
check /raposza/tokens.css 200
check /raposza/fonts.css 200
check /api/courses/daml3_f1 200
check /api/courses/no_such_course 404

cntFiles=$(find "$dirCourses" -maxdepth 1 -name '*.json' | wc -l)
cntListed=$(python3 -c 'import json, sys; print(len(json.load(open(sys.argv[1]))))' "$work/courses.json")
if [ "$cntListed" -eq "$cntFiles" ]; then
  echo "ok    $cntListed of $cntFiles course files listed"
else
  echo "FAIL  $cntListed of $cntFiles course files listed; the rest were refused:"
  grep 'not loaded' "$work/app.log" || true
  fail=1
fi

# The page carries the visitor counting tag. The deployment serves what it
# loads, from the page's own origin; the jar serves neither path.
page=$(curl -s "$base/" || true)
case "$page" in
  *'<script data-goatcounter="/_gc/count" async src="/_gc/count.js"></script>'*)
    echo "ok    the page carries the counting tag" ;;
  *)
    echo "FAIL  the page does not carry the counting tag"
    fail=1 ;;
esac

[ "$fail" -eq 0 ] && { echo "test.sh: GREEN"; exit 0; } || { echo "test.sh: RED"; exit 1; }
