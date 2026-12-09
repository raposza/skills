<!-- Author Claude/bentzn -->
<!-- Copyright 2026 bentzn -->
<!-- SPDX-License-Identifier: Apache-2.0 -->
# AGENTS.md

Operational notes for an AI assistant working in this repository.

## What this is

Raposza Skills: learning paths of short lessons, and a flashcard trainer. The
main page lists the learning paths; a path lists its lessons; each lesson has a
page of its own. Lessons are text only for now. The flashcards are hidden
multiple choice - the prompt is shown alone, so the learner can come up with the
answer before the choices are revealed. Mobile first, no login, no stored scores.

One Spring Boot jar serves the player (`/`), the course API (`/api/courses`),
the learning path API (`/api/paths`), the lesson audio (`/api/audio`) and,
where it records them, the anonymous usage statistics (`/api/stats/event`, the
report under `/stats`). The
courses are the JSON files in `courses/`; the learning paths are the JSON files
in `courses/lessons/`. The lesson audio is made at build time and is not in
this repository: where an audio directory is present, a lesson can be read
aloud.

`bok/bok.json` is the body of knowledge the training is built from: domains,
qualifications, objectives and the knowledge units that teach them. The service does not load it; the unit tests
validate it.

## Layout

```
pom.xml                     Spring Boot 4, Java 21, one jar: target/flashcards.jar
build.sh                    mvn -B clean package
test.sh                     build with the unit tests, start the jar, check the page and the API
run.sh                      run locally on courses/, http://127.0.0.1:8080/
courses/                    the course files, schemaVersion 1
courses/lessons/            the learning path files, schemaVersion 1: essentials.json
docs/flashcard-course-schema.md   the course format; the authority on it
docs/learning-path-schema.md      the learning path format; the authority on it
bok/bok.json                the body of knowledge, schemaVersion 2
docs/bok-schema.md          the body of knowledge format; the authority on it
src/main/java/...           FlashcardsApplication, JsonFileCache; CourseController, CourseStore, CourseInfo,
                            CourseValidator; PathController, PathStore, PathInfo, PathValidator; AudioController;
                            ReviewController, ReviewStore; StatsController, StatsStore, GeoIp
src/main/resources/static/  the player: index.html, css/style.css, js/app.js; the report of the usage statistics:
                            stats/index.html, stats/stats.css, stats/stats.js
```

## The player

| Route | Shows |
| --- | --- |
| `#/` | The main page: one entry per learning path, ordered by id |
| `#/p/<path>` | A learning path: its summary and its lessons, each a link to its page; then Flashcards when the path names a course of them |
| `#/p/<path>/<lesson>` | One lesson; the bar goes to the previous and the next lesson. When the audio manifest names a recording for the lesson's blocks, Listen, beside the lesson's title under the header, reads them in order and marks the block being read; leaving the page stops it |
| `#/flashcards` | The flashcard courses: one entry per `course.group`, in the order of the course list. A course file without a group is its own entry. No page links here |
| `#/g/<group>` | The course files of one group, ordered by id |
| `#/t/<id>` | One course file, played |
| `#/t/<id>/end` | The summary of the current run |
| `#/debug/p/<path>` | Editor access to a learning path, its shadow page: each lesson with how far its check has come - blocks OK of all, comments, blocks not checked, blocks checked on an earlier recording - marked done when every block is OK, each a link to the lesson's shadow page; the same counts for the whole path; and Get edits, green when every block of the path is OK, which downloads the edits of every lesson as one JSON file, `edits-<path>-<UTC time>.json`: `{ "schemaVersion": 1, "path", "title", "engine", "voice", "lessons": [ <a lesson's edits, as Get edits gives them> ] }`. The home button goes to the path. Shown only where the echelon bar says LAB or Local, where the path's page links to it as Editor access; anywhere else the address shows the main page |
| `#/debug/p/<path>/<lesson>` | The shadow page of a lesson, to check its audio: every block of the lesson as the lesson shows it, each with play, pause and stop for its own recording and the text that was spoken for it; a block without a recording says so; the play button of the block playing is green. Where the service stores the audio check (`flashcards.review-dir`), each block also has an OK box and a field for edits to the text and notes on pronunciation, saved as they change with the recording they were made on, so the check can be interrupted and resumed; a check made on an earlier recording of the block says so. Get edits, below the blocks, shows the lesson's checked blocks as JSON to copy; it is green once every block is marked OK. The bar goes to the shadow pages of the previous and the next lesson, and after the last to the path's; the home button goes to the path's. Shown only where the echelon bar says LAB or Local, where each lesson page links to it as Editor access; anywhere else the address shows the main page |

The home button goes from a lesson, or from a path's flashcards, to the path,
and from a path to the main page; from a course to the courses of its group, from a group to the flashcard
courses and from there to the main page; a course without a group goes to the
flashcard courses.

The usage statistics: on every route but the debug pages the player posts the
route to `/api/stats/event`. Where that answers 204, a notice above the bottom
bar says that a cookie with a random number tells visits apart and that no
name, account or IP address is stored, until the learner presses OK, which sets
the cookie `rs_notice=1` for a year. Where it answers 404 nothing is shown.

Every page carries a small "Public beta" line at the top and, at the bottom, a
cyan bar naming the echelon, read from the host name: a first label `lab`,
`dev`, `stg` or `rc` shows LAB, DEV, STG or RC; a loopback host (`localhost`, a name under
`.localhost`, `127.x.x.x`, `::1`) shows Local; any other host shows no bar.

## Configuration

| Property | Default | Meaning |
| --- | --- | --- |
| `server.address` | `127.0.0.1` | Bind address |
| `server.port` | `8080` | Port |
| `flashcards.courses-dir` | `courses` | Course directory; a relative path resolves against the working directory |
| `flashcards.lessons-dir` | empty | Learning path directory; empty for `lessons/` inside the course directory |
| `flashcards.audio-dir` | empty | Lesson audio directory; empty for `audio/` inside the course directory. Absent: no lesson is read aloud |
| `flashcards.review-dir` | empty | The audio check's directory: for each lesson, a file `<path id>/<lesson id>.json` with the OK and the comment of each block checked. Empty: the audio check is not offered and `/api/review` answers 404. From the environment: `FLASHCARDS_REVIEWDIR` |
| `flashcards.stats-dir` | empty | The usage statistics' directory: one file of events per UTC day, `events-<yyyy-MM-dd>.jsonl`, one JSON object per line - `t` (UTC time), `id` (the learner's random id), `k` (home, flashcards, group, path, lesson, run, end), `p`, `l`, `c`, `g` (path, lesson, course, group, where the kind has them), `cc` (country, `--` unknown), `m` (mobile). Empty: nothing is recorded, no cookie is set, and `/api/stats/event` and `/stats/report` answer 404. From the environment: `FLASHCARDS_STATSDIR` |
| `flashcards.stats-days` | `365` | Days the statistics are kept, today included; older files are deleted. Also the lifetime of the cookie `rs_learner` |
| `flashcards.geoip-file` | empty | The country table: the DB-IP IP to Country Lite CSV, `first,last,country` per line, IPv4 and IPv6, plain or gzipped (`.gz`). Read again when it changes, looked at every ten minutes. Empty or absent: every country is `--`. From the environment: `FLASHCARDS_GEOIPFILE` |
| `flashcards.group-order` | `Daml 3 Foundations,Daml 3 Application Developer` | Order of the groups in the course list, comma separated. Groups not named, and courses without a group, follow |

Set on the command line (`--server.port=9090`) or in `application.properties`
or `config/application.properties` in the working directory.

The directories are listed on every request: added, changed and removed course
and learning path files take effect without a restart. A file that fails
validation is logged once per change and left out of the list. `test.sh` fails
when any file in `courses/` or `courses/lessons/` is left out.

## API

| Request | Response |
| --- | --- |
| `GET /api/courses` | `[{ "id", "title", "group", "trainingId", "cntCards" }]`, valid courses ordered by `flashcards.group-order`, then by id |
| `GET /api/courses/{id}` | The course file as stored; 404 if unknown or invalid |
| `GET /api/paths` | `[{ "id", "title", "summary", "qualification", "flashcards", "cntLessons", "minutes" }]`, valid learning paths ordered by id |
| `GET /api/paths/{id}` | The learning path file as stored; 404 if unknown or invalid |
| `GET /api/audio/manifest.json` | The audio manifest, not cached: `{ "schemaVersion": 1, "engine", "voice", "paths": { <path id>: { <lesson id>: [ <file name> or null, ... ] } }, "texts": { <path id>: { <lesson id>: [ <spoken text> or null, ... ] } } }`, one entry per block of the lesson, in order. `paths`: null for a block with nothing to read or with no recording yet. `texts`: the text spoken for the block, null for a block with nothing to read. 404 without an audio directory |
| `GET /api/audio/{sha256}.mp3` | One recording, named by the SHA-256 of what shapes it, so it is cached for a year; range requests answer 206. Any other name is 404 |
| `GET /api/review/{path}/{lesson}` | The lesson's audio check: `{ "schemaVersion": 1, "path", "lesson", "blocks": { <block index>: { "recording", "ok", "comment", "updated" } } }`, the blocks checked, `recording` the one the check was made on or null, `updated` UTC. 404 for an unknown path or lesson, and everywhere without `flashcards.review-dir` |
| `POST /api/stats/event` | Body `{ "route": <the player's address without its '#'> }` and nothing else: `/`, `/flashcards`, `/g/<group>`, `/p/<path>`, `/p/<path>/<lesson>`, `/t/<course>`, `/t/<course>/end`, each segment as `encodeURIComponent` writes it, naming a group, path, lesson or course that exists. Records the event and answers 204 with the cookie `rs_learner` - the id the request carried, or a new random one - HttpOnly, SameSite=Lax, Secure when the request came over TLS (`X-Forwarded-Proto`), Max-Age `flashcards.stats-days`. The country is looked up from `X-Real-IP` when the request comes from loopback, else from the connection's address; the address is not kept. A user agent naming a bot, crawler, spider, slurp or headless browser: 204, nothing recorded, no cookie. 400 for any other body or address; 404 without `flashcards.stats-dir` |
| `GET /stats/report?from=<yyyy-MM-dd>&to=<yyyy-MM-dd>` | The report of the UTC days from .. to, by default every day kept: `{ "schemaVersion": 1, "from", "to", "daysKept", "generated", "learners", "events", "countries": [ { "country", "learners" } ] (by the learner's first event), "paths": [ { "id", "title", "lessons", "pageLearners", "tried" (opened a lesson), "finished" (opened every lesson), "unfinished", "finishMinutes", "perLesson": [ { "id", "title", "learners", "stoppedAfter" } ] } ], "courses": [ { "id", "title", "group", "learners", "learnersFinished", "runsStarted", "runsFinished", "runMinutes" } ], "usage": { "eventsByHourUtc", "eventsByWeekday" (Monday first), "learnersMobile", "learnersDesktop", "learnersReturning", "learnersByActiveDays", "newLearnersByMonth" } }`. A `...Minutes` is `{ "count", "p25", "median", "p75" }`, nearest rank, one decimal: a path from the first lesson opened to the event that completed the set, a run from its page to its summary - a summary pairs with the learner's latest unfinished start of that course. 400 for a day that is not a date or a from after the to; 404 without `flashcards.stats-dir`. The deployment puts `/stats` behind a password |
| `GET /stats`, `GET /stats/` | 302 to `/stats/index.html`, the page that renders the report |
| `PUT /api/review/{path}/{lesson}/{block}` | Stores the check of one block, body `{ "recording", "ok", "comment" }` and nothing else: `recording` null or a recording's name, `ok` true or false, `comment` at most 20,000 characters. Answers the entry as stored, with `updated`; a check that is not OK and has no comment is removed, and the answer is `{}`. 400 for any other body; 404 for an unknown path, lesson or block, and everywhere without `flashcards.review-dir` |

## Rules

- A comment, a javadoc or a document in this repository must not point at
  anything outside it. Keep the reason, drop the pointer.
- Source header: `Copyright 2026 bentzn`, `SPDX-License-Identifier: Apache-2.0`,
  author line. No generation timestamps. Every source file carries it.
- Java 21. No `var` unless essential. Lists `lst`, sets `set`, collections
  `coll`. No `mvn -q`.
- No LLM output at run time. The service serves course files as they are.
