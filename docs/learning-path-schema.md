<!-- Author Claude/bentzn -->
<!-- Copyright 2026 bentzn -->
<!-- SPDX-License-Identifier: Apache-2.0 -->
# Learning path format — schemaVersion 1

Format of a learning path file: one path, such as Essentials, and its lessons in order. A lesson is text for now:
headings, paragraphs and lists. The service serves the file as stored; the player shows the path's lessons on one
page and each lesson on a page of its own.

The files are `*.json` in the directory `lessons/` inside the course directory (`flashcards.lessons-dir` overrides
it). The file name without `.json` is the path's id: `lessons/essentials.json` is `essentials`.

---

## 1. File rules

| Rule | Value |
|---|---|
| Encoding | UTF-8, no BOM |
| Syntax | Strict JSON (RFC 8259): no comments, no trailing commas |
| Unknown fields | Not allowed anywhere. They are a validation error |

---

## 2. Structure

```
{
  schemaVersion: 1
  path: { title, qualification?, summary, flashcards? }
  lessons: [
    {
      id
      title
      minutes
      objectives?: [objective id, ...]
      units?: [knowledge unit id, ...]
      body: [ { h: text } | { p: text } | { ul: [text, ...] }, ... ]
    },
    ...
  ]
}
```

`?` = optional.

---

## 3. Field reference

### 3.1 `path`

| Field | Rules |
|---|---|
| `title` | Non-empty. Shown as the path's name |
| `qualification` | Id of the qualification in `bok/bok.json` the path prepares for, e.g. `Q-ESS`: `Q-` and upper-case letters, digits and `-` |
| `summary` | Non-empty. One or two sentences: what the path covers and for whom |
| `flashcards` | Id of a course in the course directory (`essentials_flashcards` for `essentials_flashcards.json`): the path's flashcards. The path's page shows them as one more item after the lessons |

### 3.2 Lesson

| Field | Rules |
|---|---|
| `id` | Lower-case letters, digits and `-`, starting with a letter or digit. Unique within the file. Stable: it is the lesson's address |
| `title` | Non-empty |
| `minutes` | Integer > 0: the time the lesson is meant to take |
| `objectives` | Non-empty if present. Ids of the objectives in `bok/bok.json` the lesson serves (`OBJ-E00`), none twice |
| `units` | Non-empty if present. Ids of the knowledge units in `bok/bok.json` the lesson teaches (`KU-A01.001`), in the order taught, none twice |
| `body` | Non-empty. The lesson text, block by block |

### 3.3 Body blocks

A block is an object with exactly one field.

| Block | Shown as |
|---|---|
| `{ "h": text }` | A heading inside the lesson |
| `{ "p": text }` | A paragraph |
| `{ "ul": [text, ...] }` | A bulleted list; at least one item |

---

## 4. Text conventions

Every text is non-empty and has no leading or trailing whitespace. It is plain text: HTML is never interpreted.
Inline code is wrapped in single backticks, in pairs. A paragraph may also hold a code block between ```` ``` ````
fences, as in the course format; headings, list items, titles and the summary may not.

---

## 5. Rules checked against the body of knowledge

The service does not load `bok/bok.json`. The unit tests (`LearningPathBokTest`) check every learning path that names a
qualification:

1. One lesson per block of the qualification, in the same order, with the block's minutes and objectives.
2. Every unit a lesson names exists, is at the qualification's level and serves one of the lesson's objectives.
3. A unit's prerequisites at the same level are taught earlier: in an earlier lesson, or earlier in the same lesson's
   `units`. A prerequisite at an earlier level is the earlier qualification's.
4. Every unit at the qualification's level is taught.
5. When the path names `flashcards`: every choice of every card has an `explanation`, and every card's `source` names
   its `units` and either its `lesson` (a lesson id) or `integration: true`. A lesson's card tests only units taught
   by the end of that lesson, and at least one of the lesson's own; an integration card tests only units the path
   teaches. Every lesson has at least one card.

---

## 6. Example

```json
{
  "schemaVersion": 1,
  "path": { "title": "Essentials", "qualification": "Q-ESS", "summary": "Canton in plain language." },
  "lessons": [
    {
      "id": "why-canton",
      "title": "Why Canton exists",
      "minutes": 5,
      "objectives": ["OBJ-E00", "OBJ-E01"],
      "units": ["KU-A01.001"],
      "body": [
        { "h": "Ledgers" },
        { "p": "A ledger is a record of who owns what and who owes what to whom." },
        { "ul": ["A ledger records who owns what.", "A shared ledger replaces separate copies."] }
      ]
    }
  ]
}
```
