<!-- Author Claude/bentzn -->
<!-- Copyright 2026 bentzn -->
<!-- SPDX-License-Identifier: Apache-2.0 -->
# Raposza Skills

A flashcard trainer. Each card shows its prompt alone first, so you can come up
with the answer yourself before the choices are revealed. Mobile first, no
login, no stored scores.

## Build, test, run

Java 21 and Maven.

    ./build.sh      target/flashcards.jar
    ./test.sh       build, start the jar, check the page and the course API
    ./run.sh        http://127.0.0.1:8080/

The courses are the JSON files in `courses/`; their format is
`docs/flashcard-course-schema.md`. Configuration and the API are in
`AGENTS.md`.
