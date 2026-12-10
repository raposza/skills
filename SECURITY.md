<!-- Author Claude/bentzn -->
<!-- Copyright 2026 bentzn -->
<!-- SPDX-License-Identifier: Apache-2.0 -->
# Security

Reviewed 2026-12-10 for v0.1.13

## Reporting a vulnerability

Write to info@raposza.com. A report sent by any other route may not reach
anyone.

Include what you did, what happened and what you expected, in enough detail to
reproduce it. A proof of concept is welcome. A scanner report without one is not
a report.

No response time is promised. This is a small project, and a promise nobody can
keep is worse than no promise.

## What this is

Learning paths and a flashcard trainer: one Spring Boot jar that serves a
static player and a read-only API for courses and learning paths. There is no login, no account and no stored score.
Two endpoints write, each only where the operator sets its directory: the audio check (`flashcards.review-dir`) and
the anonymous usage statistics (`flashcards.stats-dir`), both below.
Everything else it serves is public by design.

## What listens

- One HTTP listener, bound to `127.0.0.1:8080` by default (`server.address`,
  `server.port`). The jar serves plain HTTP; TLS, if wanted, is terminated by
  a reverse proxy in front of it.
- Routes defined by the application: `GET /api/courses`,
  `GET /api/courses/{id}`, `GET /api/paths`, `GET /api/paths/{id}`, `GET /api/audio/manifest.json` and
  `GET /api/audio/{sha256}.mp3`; and, where `flashcards.review-dir` is set,
  `GET /api/review/{path}/{lesson}` and `PUT /api/review/{path}/{lesson}/{block}`; `POST /api/stats/event`,
  `GET /stats/report` and `GET /stats`, which answer 404 - `/stats` redirects - unless `flashcards.stats-dir` is set.
  Everything else is static content from the jar -
  the player under `/`, the report page under `/stats/` and the design assets
  under `/raposza/` - and Spring Boot's default error handling.
- No authentication and no authorization. Binding to an address other than
  loopback exposes the same read-only content to that network.
- With `flashcards.review-dir` set, anyone who reaches the listener can read
  and overwrite the audio check. Set it only where access control in front of
  the service admits the operator alone.
- With `flashcards.stats-dir` set, anyone who reaches the listener can post
  events and read the report. The deployments Raposza runs put `/stats` behind
  a password in front of the service and leave `/api/stats/event` open, so a
  visitor can be counted but not read the counts. Posted events are not
  authenticated: anyone can add made-up ones, so the counts are what was
  posted, not proof of use.

## Data

- The service reads course files (`*.json`) from `flashcards.courses-dir` and
  learning path files (`*.json`) from `flashcards.lessons-dir`, by default
  `lessons/` inside the course directory, and never writes them. An id must match
  `[A-Za-z0-9_-][A-Za-z0-9._-]*`, so it cannot contain a path separator or
  start with a dot and cannot name a file outside its directory.
- The lesson audio is read from `flashcards.audio-dir`, by default `audio/`
  inside the course directory, and never written. Only `manifest.json` and a
  file named by 64 lowercase hex digits and `.mp3` are served from it; any
  other name is 404, so nothing else in it and nothing outside it is served.
  Without the directory every audio request is 404.
- Whoever can write to these directories decides what is served. It should
  be writable by the operator only.
- Where `flashcards.review-dir` is set, the service writes there, and nowhere
  else: one file per lesson, `<path id>/<lesson id>.json`, only for a path and
  a lesson it serves and a block the lesson has, so a request cannot name
  another file. A comment is at most 20,000 characters. Each file is written
  whole and moved into place.
- Where `flashcards.stats-dir` is set, the service appends one line per page a
  learner opens to one file per UTC day there, `events-<yyyy-MM-dd>.jsonl`, and
  writes nowhere else for it: the time, the learner's random id, which page
  (one of the player's addresses, for a learning path, lesson or course that
  exists; anything else is refused), the country and whether the browser says
  it is a mobile one. No IP address, no user agent, no name, no score. The
  country is looked up from the address in a table of address ranges,
  `flashcards.geoip-file`, and the address is then dropped; without the table
  every country is unknown. Files older than `flashcards.stats-days` (365 by
  default) are deleted. A day's file stops growing at 64 MiB; events of that
  day after it are dropped. A browser whose user agent names a bot, crawler or
  spider is not recorded. The address is taken from `X-Real-IP` only when the
  request comes from loopback - a reverse proxy on the same machine - and from
  the connection otherwise.
- Every file is validated before it is served; a file that fails is logged and
  left out. A valid file is served as stored, every field included.
- The application logs the names of the files it reads and validation errors. It does not
  log request contents.

## In the browser

- Course and lesson text is inserted as text nodes, never as HTML, so a file
  cannot inject markup or script into the player.
- Reference links must be `https://` URLs; they open in a new tab with
  `rel="noopener noreferrer"`.
- The player's own scripts, styles and fonts come from the jar. It uses no
  browser storage. Where the usage statistics are recorded it has two cookies:
  `rs_learner`, a random id set by the service - HttpOnly, SameSite=Lax, Secure
  behind TLS, for as long as the statistics are kept - that tells one
  learner's visits apart and is nothing else; and `rs_notice=1`, set by the
  page when the learner acknowledges the notice that tells them so. Where they
  are not recorded, the event is answered 404, and neither cookie is set nor
  the notice shown. The debug pages are not counted.
- The report page, `/stats/index.html`, inserts every value as text.
- The page also loads `/_gc/count.js`, with `data-goatcounter="/_gc/count"`,
  for visitor counting. The jar serves neither path: both belong to the
  deployment, which serves them from the page's own origin, and where nothing
  serves them the request fails and nothing is sent anywhere. The deployments
  Raposza runs serve GoatCounter there, self-hosted on the same machine; it
  sets no cookie and stores no IP address. A defect in that counting is
  reported here like any other.
- The application sets no security headers (Content-Security-Policy,
  X-Frame-Options and the like); set them at the reverse proxy.

## Limits

- No rate limiting. The course and learning path directories are listed on
  every request, and the usage statistics append a line per event; put a
  reverse proxy with limits in front of a public deployment. The 64 MiB a day
  of statistics is the only bound on what posted events can write.
- No size limit on course or learning path files beyond what the operator places in the
  directory.

## Build and dependencies

Built with Maven on `spring-boot-starter-parent` 4.1.1: `spring-boot-starter-webmvc`,
`raposza-design` 0.4.0 (design tokens and fonts), and `spring-boot-starter-test` for
the tests only; packaged by `spring-boot-maven-plugin`. Tomcat (11.0.27) and Jackson
(3.1.7) are set above the parent's managed versions for their security fixes, and the
Maven plugins and their own dependencies are raised past known advisories. Before each
release every dependency and plugin, with the hash of its bytes, is listed and reviewed.
