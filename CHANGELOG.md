<!-- Author Claude/bentzn -->
<!-- Copyright 2026 bentzn -->
<!-- SPDX-License-Identifier: Apache-2.0 -->
# Changelog

Releases before 0.1.12 carried no changelog; their history is the commit log.

## 0.1.13 - 2026-12-10

- The deployments Raposza runs carry the lesson audio, so a lesson can be read
  aloud there. The recordings are still not in this repository, and the
  service, the courses and the lessons are those of 0.1.12.

## 0.1.12 - 2026-12-09

- Learning paths: short lessons in order, each on a page of its own, listed on
  the main page. The first is Essentials, `courses/lessons/essentials.json`,
  with a flashcard course of its own, `essentials_flashcards`. The flashcard
  courses are listed at `#/flashcards`. The learning path API,
  `GET /api/paths` and `GET /api/paths/{id}`; the format is
  `docs/learning-path-schema.md`.
- The lesson audio: where the deployment provides an audio directory, a lesson
  is read aloud block by block, `GET /api/audio/manifest.json` and
  `GET /api/audio/{sha256}.mp3`. The recordings are not in this repository.
- Editor access: where `flashcards.review-dir` is set, a shadow page for each
  lesson and each path to check the audio block by block, kept by the service,
  `/api/review`.
- Usage statistics: where `flashcards.stats-dir` is set, the service records
  which pages an anonymous learner opens - a random id in a cookie, the country
  looked up from the address, which is not kept - and the player tells the
  learner so in a notice. The report is under `/stats`. See `SECURITY.md`.
- The body of knowledge the training is built from, `bok/bok.json`, and its
  format, `docs/bok-schema.md`; checked by the unit tests, not loaded by the
  service.
- The Daml 2 to 3 Bridge courses, `daml3_m1` .. `daml3_m4`, are no longer
  published.
