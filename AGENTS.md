<!-- Author Claude/bentzn -->
<!-- Copyright 2026 bentzn -->
<!-- SPDX-License-Identifier: Apache-2.0 -->
# AGENTS.md

Operational notes for an AI assistant working in this repository.

## What this is

Raposza Skills: a flashcard trainer. Hidden multiple choice - the prompt is
shown alone, so the learner can come up with the answer before the choices are
revealed. Mobile first, no login, no stored scores.

One Spring Boot jar serves the player (`/`) and the course API
(`/api/courses`). The courses are the JSON files in `courses/`.

## Layout

```
pom.xml                     Spring Boot 4, Java 21, one jar: target/flashcards.jar
build.sh                    mvn -B clean package
test.sh                     build with the unit tests, start the jar, check the page and the API
run.sh                      run locally on courses/, http://127.0.0.1:8080/
courses/                    the course files, schemaVersion 1
docs/flashcard-course-schema.md   the course format; the authority on it
src/main/java/...           FlashcardsApplication, CourseController, CourseStore, CourseInfo, CourseValidator
src/main/resources/static/  the player: index.html, css/style.css, js/app.js
```

## The player

| Route | Shows |
| --- | --- |
| `#/` | The main page: one entry per `course.group`. A course file without a group is its own entry |
| `#/g/<group>` | The course files of one group, ordered by id |
| `#/t/<id>` | One course file, played |
| `#/t/<id>/end` | The summary of the current run |

## Configuration

| Property | Default | Meaning |
| --- | --- | --- |
| `server.address` | `127.0.0.1` | Bind address |
| `server.port` | `8080` | Port |
| `flashcards.courses-dir` | `courses` | Course directory; a relative path resolves against the working directory |

Set on the command line (`--server.port=9090`) or in `application.properties`
or `config/application.properties` in the working directory.

The directory is listed on every request: added, changed and removed course
files take effect without a restart. A file that fails validation is logged
once per change and left out of the list. `test.sh` fails when any file in
`courses/` is left out.

## API

| Request | Response |
| --- | --- |
| `GET /api/courses` | `[{ "id", "title", "group", "trainingId", "cntCards" }]`, valid courses ordered by id |
| `GET /api/courses/{id}` | The course file as stored; 404 if unknown or invalid |

## Rules

- A comment, a javadoc or a document in this repository must not point at
  anything outside it. Keep the reason, drop the pointer.
- Source header: `Copyright 2026 bentzn`, `SPDX-License-Identifier: Apache-2.0`,
  author line. No generation timestamps. Every source file carries it.
- Java 21. No `var` unless essential. Lists `lst`, sets `set`, collections
  `coll`. No `mvn -q`.
- No LLM output at run time. The service serves course files as they are.
