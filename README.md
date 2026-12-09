<!-- Author Claude/bentzn -->
<!-- Copyright 2026 bentzn -->
<!-- SPDX-License-Identifier: Apache-2.0 -->
# Raposza Skills

Short lessons on Canton and Daml, in learning paths - the first is Essentials -
and a flashcard trainer whose cards show their prompt alone first, so you can
come up with the answer yourself before the choices are revealed. Mobile first,
no login, no stored scores.

## Build, test, run

Java 21 and Maven.

    ./build.sh      target/flashcards.jar
    ./test.sh       build, start the jar, check the page, the course API and the learning path API
    ./run.sh        http://127.0.0.1:8080/

The courses are the JSON files in `courses/`; their format is
`docs/flashcard-course-schema.md`. The learning paths are the JSON files in
`courses/lessons/`; their format is `docs/learning-path-schema.md`.
Configuration and the API are in `AGENTS.md`.
