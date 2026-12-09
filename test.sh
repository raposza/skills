#!/usr/bin/env bash
# test.sh -- build with the unit tests, start the jar on the courses in this
# repository and prove the page, the design assets, the course API and the
# learning path API answer, and that every course file and every learning path
# file was loaded. The audio API is checked against a small audio directory made
# for the run, and the audio check API against a review directory made for the
# run and named by the environment, FLASHCARDS_REVIEWDIR, as on LAB. The usage
# statistics are recorded in a directory named by FLASHCARDS_STATSDIR, with the
# country from a range table named by FLASHCARDS_GEOIPFILE, as on the host.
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

dirAudio="$work/audio"
nameMp3="$(printf 'a%.0s' $(seq 1 64)).mp3"
mkdir -p "$dirAudio"
printf '{"schemaVersion": 1, "paths": {}}\n' > "$dirAudio/manifest.json"
printf '{"schemaVersion": 1, "requests": [], "asked": [], "held": {}}\n' > "$dirAudio/review.json"
printf 'ID3-and-some-bytes' > "$dirAudio/$nameMp3"
printf 'x' > "$dirAudio/note.txt"
printf '127.0.0.0,127.255.255.255,ZZ\n::1,::1,ZZ\n' > "$work/geo.csv"

( cd "$work" && FLASHCARDS_REVIEWDIR="$work/review" FLASHCARDS_STATSDIR="$work/stats" FLASHCARDS_GEOIPFILE="$work/geo.csv" exec java -jar "$jar" --server.port="$port" --flashcards.courses-dir="$dirCourses" \
    --flashcards.audio-dir="$dirAudio" ) > "$work/app.log" 2>&1 &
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
check /api/paths 200
check /api/paths/essentials 200
check /api/paths/no_such_path 404
check /api/audio/manifest.json 200
check /api/audio/review.json 404
check "/api/audio/$nameMp3" 200
check /api/audio/note.txt 404

# the audio check: stored in the directory the environment names
check /api/review/essentials/why-canton 200
check /api/review/essentials/no-such-lesson 404
put() {
  local path="$1" body="$2" want="$3" got
  got=$(curl -s -o /dev/null -w '%{http_code}' -X PUT -H 'Content-Type: application/json' --data "$body" "$base$path" || true)
  if [ "$got" = "$want" ]; then
    echo "ok    $want PUT $path"
  else
    echo "FAIL  PUT $path answered $got, expected $want"
    fail=1
  fi
}
put /api/review/essentials/why-canton/0 '{"recording": null, "ok": true, "comment": "fine"}' 200
put /api/review/essentials/why-canton/0 '{"recording": "x.mp3", "ok": true, "comment": ""}' 400
put /api/review/essentials/why-canton/999 '{"recording": null, "ok": true, "comment": ""}' 404
if python3 - "$work/review/essentials/why-canton.json" <<'PY'
import json, sys
doc = json.load(open(sys.argv[1], encoding='utf-8'))
entry = doc['blocks']['0']
sys.exit(0 if entry['comment'] == 'fine' and entry['ok'] is True else 1)
PY
then
  echo "ok    the check is stored in the directory FLASHCARDS_REVIEWDIR names"
else
  echo "FAIL  the check is not stored in the directory FLASHCARDS_REVIEWDIR names"
  fail=1
fi

# the usage statistics: recorded in the directory the environment names, FLASHCARDS_STATSDIR, with the country from
# the table FLASHCARDS_GEOIPFILE names; the learner's id comes back in the cookie rs_learner
: > "$work/jar"
post() {
  local path="$1" body="$2" want="$3" got
  got=$(curl -s -o /dev/null -c "$work/jar" -b "$work/jar" -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
      --data "$body" "$base$path" || true)
  if [ "$got" = "$want" ]; then
    echo "ok    $want POST $path $body"
  else
    echo "FAIL  POST $path $body answered $got, expected $want"
    fail=1
  fi
}
post /api/stats/event '{"route": "/p/essentials/why-canton"}' 204
post /api/stats/event '{"route": "/t/daml3_f1"}' 204
post /api/stats/event '{"route": "/p/no_such_path"}' 400
post /api/stats/event '{"path": "/"}' 400
if grep -q 'rs_learner' "$work/jar"; then
  echo "ok    the cookie rs_learner is set"
else
  echo "FAIL  the cookie rs_learner is not set"
  fail=1
fi
if python3 - "$work/stats" <<'PY'
import glob, json, sys
lines = [json.loads(l) for f in sorted(glob.glob(sys.argv[1] + '/events-*.jsonl')) for l in open(f, encoding='utf-8')]
ok = (len(lines) == 2 and lines[0]['id'] == lines[1]['id'] and [l['k'] for l in lines] == ['lesson', 'run']
      and all(l['cc'] == 'ZZ' for l in lines))
sys.exit(0 if ok else 1)
PY
then
  echo "ok    two events of one learner from ZZ in the directory FLASHCARDS_STATSDIR names"
else
  echo "FAIL  the events in the directory FLASHCARDS_STATSDIR names are not the two posted, from ZZ"
  fail=1
fi
check /stats 302
check /stats/index.html 200
check /stats/stats.js 200
check "/stats/report?from=yesterday" 400
cntLearners=$(curl -s "$base/stats/report" | python3 -c 'import json, sys; print(json.load(sys.stdin)["learners"])' || echo -1)
if [ "$cntLearners" = "1" ]; then
  echo "ok    the report counts 1 learner"
else
  echo "FAIL  the report counts $cntLearners learners, expected 1"
  fail=1
fi

# a range request, which a browser makes to play and seek a recording
got=$(curl -s -r 0-2 -o "$work/range" -w '%{http_code}' "$base/api/audio/$nameMp3" || true)
if [ "$got" = "206" ] && [ "$(cat "$work/range")" = "ID3" ]; then
  echo "ok    206 a range of /api/audio/$nameMp3"
else
  echo "FAIL  a range of /api/audio/$nameMp3 answered $got, expected 206 with 3 bytes"
  fail=1
fi

cntFiles=$(find "$dirCourses" -maxdepth 1 -name '*.json' | wc -l)
cntListed=$(python3 -c 'import json, sys; print(len(json.load(open(sys.argv[1]))))' "$work/courses.json")
if [ "$cntListed" -eq "$cntFiles" ]; then
  echo "ok    $cntListed of $cntFiles course files listed"
else
  echo "FAIL  $cntListed of $cntFiles course files listed; the rest were refused:"
  grep 'not loaded' "$work/app.log" || true
  fail=1
fi

dirLessons="$dirCourses/lessons"
cntPathFiles=$(find "$dirLessons" -maxdepth 1 -name '*.json' | wc -l)
cntPaths=$(curl -s "$base/api/paths" | python3 -c 'import json, sys; print(len(json.load(sys.stdin)))' || echo -1)
if [ "$cntPaths" -eq "$cntPathFiles" ]; then
  echo "ok    $cntPaths of $cntPathFiles learning path files listed"
else
  echo "FAIL  $cntPaths of $cntPathFiles learning path files listed; the rest were refused:"
  grep 'not loaded' "$work/app.log" || true
  fail=1
fi

# The course list follows flashcards.group-order: each group's rank, its position
# in the property, never falls; a group the property does not name ranks last.
if python3 - "$work/courses.json" src/main/resources/application.properties <<'PY'
import json, sys
lst = json.load(open(sys.argv[1], encoding='utf-8'))
order = []
for line in open(sys.argv[2], encoding='utf-8'):
    if line.startswith('flashcards.group-order='):
        order = [g.strip() for g in line.split('=', 1)[1].split(',') if g.strip()]
seen = []
for c in lst:
    if not seen or seen[-1] != c.get('group'):
        seen.append(c.get('group'))
rank = [order.index(g) if g in order else len(order) for g in seen]
ok = rank == sorted(rank)
print(('ok    ' if ok else 'FAIL  ') + 'group order: ' + ' | '.join(str(g) for g in seen))
sys.exit(0 if ok else 1)
PY
then
  :
else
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
