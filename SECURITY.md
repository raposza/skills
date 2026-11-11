<!-- Author Claude/bentzn -->
<!-- Copyright 2026 bentzn -->
<!-- SPDX-License-Identifier: Apache-2.0 -->
# Security

Reviewed 2026-11-11 for v0.1.10

## Reporting a vulnerability

Write to info@raposza.com. A report sent by any other route may not reach
anyone.

Include what you did, what happened and what you expected, in enough detail to
reproduce it. A proof of concept is welcome. A scanner report without one is not
a report.

No response time is promised. This is a small project, and a promise nobody can
keep is worse than no promise.

## What this is

A flashcard trainer: one Spring Boot jar that serves a static player and a
read-only course API. There is no login, no account, no stored score and no
write endpoint. Everything it serves is public by design.

## What listens

- One HTTP listener, bound to `127.0.0.1:8080` by default (`server.address`,
  `server.port`). The jar serves plain HTTP; TLS, if wanted, is terminated by
  a reverse proxy in front of it.
- Routes defined by the application: `GET /api/courses` and
  `GET /api/courses/{id}`. Everything else is static content from the jar -
  the player under `/` and the design assets under `/raposza/` - and Spring
  Boot's default error handling.
- No authentication and no authorization. Binding to an address other than
  loopback exposes the same read-only content to that network.

## Data

- The service reads course files (`*.json`) from `flashcards.courses-dir` and
  never writes. A course id must match `[A-Za-z0-9_-][A-Za-z0-9._-]*`, so it
  cannot contain a path separator or start with a dot and cannot name a file
  outside that directory.
- Whoever can write to the course directory decides what is served. It should
  be writable by the operator only.
- Every file is validated before it is served; a file that fails is logged and
  left out. A valid file is served as stored, every field included.
- The application logs course file names and validation errors. It does not
  log request contents.

## In the browser

- Course text is inserted as text nodes, never as HTML, so a course file cannot
  inject markup or script into the player.
- Reference links must be `https://` URLs; they open in a new tab with
  `rel="noopener noreferrer"`.
- The player's own scripts, styles and fonts come from the jar. The player sets
  no cookie and uses no browser storage.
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

- No rate limiting. The course directory is listed on every request; put a
  reverse proxy with limits in front of a public deployment.
- No size limit on course files beyond what the operator places in the
  directory.

## Build and dependencies

Built with Maven on `spring-boot-starter-parent` 4.1.1: `spring-boot-starter-webmvc`,
`raposza-design` 0.4.0 (design tokens and fonts), and `spring-boot-starter-test` for
the tests only; packaged by `spring-boot-maven-plugin`. Tomcat (11.0.27) and Jackson
(3.1.7) are set above the parent's managed versions for their security fixes, and the
Maven plugins and their own dependencies are raised past known advisories. Before each
release every dependency and plugin, with the hash of its bytes, is listed and reviewed.
