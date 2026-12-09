<!-- Author Claude/bentzn -->
<!-- Copyright 2026 bentzn -->
<!-- SPDX-License-Identifier: Apache-2.0 -->
# Body of knowledge format — schemaVersion 2

Format of `bok/bok.json`: the domains of the body of knowledge, the qualifications, the objectives of each
qualification, and the knowledge units that teach them. It is the one source; any table of it elsewhere is a derived view. The service does not load it. The
unit tests validate it (`BokValidatorTest`), so a build with the tests fails on a file that breaks a rule below.

Strict JSON, UTF-8, no BOM. Unknown fields are a validation error everywhere.

---

## 1. Structure

```
{
  schemaVersion: 2
  version                       version of the content, a string
  levels: ["essentials", "foundation", "professional", "expert"]
  profiles:       [ { id, title, networks, status } ]
  domains:        [ { id, title, depth: { essentials, foundation, professional, expert } } ]
  qualifications: [ { id, title, level, tracks, instructionMinutes, examMinutes, proctored, inventory,
                      blocks: [ { title, minutes, objectives: [objective id, ...] } ] } ]
  objectives:     [ { id, qualification, educational, assessment?, domains: [domain id, ...], applicability } ]
  units:          [ { id, domain, level, depth, title, statement, objectives: [objective id, ...],
                      prerequisites?: [unit id, ...], referenceOnly?, applicability } ]
}
```

`?` = optional.

---

## 2. Identifiers

Stable: never reused or renumbered. Unique within their list.

| Kind | Pattern | Example |
|---|---|---|
| Domain | `BOK-` + letter + two digits | `BOK-A03` |
| Objective | `OBJ-` + letter + two digits, optionally `.` + two digits | `OBJ-E00`, `OBJ-P11.07` |
| Knowledge unit | `KU-` + the letter and two digits of its domain + `.` + three digits | `KU-A03.004` in `BOK-A03` |
| Qualification, profile | upper-case letters, digits and `-` | `Q-DOP`, `PROFILE-VALIDATOR` |

The prefixes keep the identifiers apart from the course codes of the flashcard courses (`F1`, `A3`).

---

## 3. Field reference

### 3.1 Domain

| Field | Rules |
|---|---|
| `title` | Non-empty string |
| `depth` | One integer per level, 0 to 4, and never lower than at the level before. 0 not required, 1 awareness, 2 technical explanation, 3 application and analysis, 4 evaluation and design |

### 3.2 Qualification

| Field | Rules |
|---|---|
| `level` | One of `levels` |
| `tracks` | Non-empty list of `developer`, `devops`, `rlc` |
| `instructionMinutes` | Integer > 0, and the sum of the `minutes` of the blocks |
| `examMinutes` | Integer > 0 |
| `proctored` | Boolean. `true`: every objective of the qualification carries an `assessment` |
| `inventory` | `pending` or `complete`. `complete`: every objective of the qualification is named by a unit |
| `blocks` | Non-empty. A block has a `title`, `minutes` > 0 and a non-empty list of objective ids |

### 3.3 Objective

| Field | Rules |
|---|---|
| `qualification` | Id of a qualification |
| `educational` | What the candidate can do; the educational objective |
| `assessment` | The observable assessment objective: the binding scope of the examination. Required when the qualification is proctored |
| `domains` | Non-empty list of domain ids, none twice |
| `applicability` | See 3.4 |

### 3.4 `applicability`

| Field | Rules |
|---|---|
| `status` | `verified`, `pending` or `not_applicable` |
| `canton`, `daml`, `splice` | Version or range, a string |
| `edition`, `deployment`, `revision`, `section` | String |
| `networks` | Non-empty list of `private`, `mainnet`, `testnet`, `devnet` |
| `sourceUrl` | `https://`, no whitespace: the exact page |
| `retrievedUtc`, `validatedUtc` | UTC, ISO 8601: `2026-01-31T12:00Z` |
| `rationale` | String |

`verified` requires `sourceUrl`, `section`, `retrievedUtc` and `validatedUtc`. `not_applicable` requires `rationale`.
Only `status` is required otherwise.

### 3.5 Profile

A baseline the applicability records are pinned against. `networks` as in 3.4, may be empty. `status` is `verified`,
`unverified` or `reference_only`.

### 3.6 Knowledge unit

One piece of knowledge, stated once and taught wherever an objective needs it. Lessons and questions are built from
units; a correction to a unit reaches every course that uses it.

| Field | Rules |
|---|---|
| `domain` | Id of a domain. The unit's id carries the domain's letter and digits |
| `level` | One of `levels`: the level at which the unit is first taught |
| `depth` | Integer 1 to 4, as in 3.1, at most the domain's depth at `level` |
| `title` | Non-empty string |
| `statement` | What is true, in the plain words of the unit's level: the knowledge itself, not a question or a lesson |
| `objectives` | Ids of the objectives the unit serves, none twice. Each names the unit's domain and belongs to a qualification at `level` or a later level. Empty only when `referenceOnly` is `true` |
| `prerequisites` | Ids of units a learner needs first, none twice, not the unit itself, none at a later level |
| `referenceOnly` | Boolean. `true`: kept for reference, taught by no objective |
| `applicability` | See 3.4 |

---

## 4. Rules across the lists

1. No identifier occurs twice in its list.
2. Every objective is named by exactly one block, and that block belongs to the objective's own qualification.
3. Every objective a block names exists.
4. Every domain an objective names exists, and its depth at the level of the objective's qualification is above 0.
5. A domain whose depth at a level is above 0 is named by an objective of a qualification at that level or an earlier
   one.
6. `instructionMinutes` is the sum of the block minutes.
7. Every prerequisite a unit names exists, and the prerequisites form no cycle.
8. A qualification whose `inventory` is `complete` has every one of its objectives named by at least one unit.
