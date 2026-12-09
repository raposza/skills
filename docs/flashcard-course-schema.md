<!-- Author Claude/bentzn -->
<!-- Copyright 2026 bentzn -->
<!-- SPDX-License-Identifier: Apache-2.0 -->
# Flashcard course format — schemaVersion 1

Format of the course file that the flashcard player loads. One file holds one course. A course holds an ordered list of
cards. Each card has one prompt, a pool of choices with exactly one correct, and an optional explanation.

The player uses "hidden multiple choice". The prompt is shown alone first. When the student asks for the choices, the
player shows the correct choice plus `show − 1` incorrect ones picked at random from the pool, in random order.
The cards are played in file order, every run; a redo of the missed cards keeps that order.

---

## 1. File rules

| Rule | Value |
|---|---|
| Encoding | UTF-8, no BOM |
| Syntax | Strict JSON (RFC 8259): no comments, no trailing commas |
| Extension | `.json` |
| One file | One course |
| Unknown fields | Not allowed. They are a validation error (catches typos such as `explaination`). New required fields, or changed meaning, require a new `schemaVersion`; optional fields can be added within version 1 (`curriculum_course`, added 2026-10-11; `reference`, added 2026-10-14; `explanation` on a choice, added 2026-12-06). Exception: `source`, see 3.5 |

---

## 2. Structure

```
{
  schemaVersion: 1
  course: { group?, title, trainingId? }
  cards: [
    {
      id
      prompt
      choices: [ { text, correct, explanation? }, ... ]
      show?
      explanation?
      source?: { unitId?, lmsUnitId?, topicId?, eo?, origin? }
      curriculum_course?
      reference?: { title, url }
    },
    ...
  ]
}
```

`?` = optional.

---

## 3. Field reference

### 3.1 Top level

| Field | Type | Req. | Rules |
|---|---|---|---|
| `schemaVersion` | integer | yes | Must be `1` |
| `course` | object | yes | See 3.2 |
| `cards` | array of card | yes | At least 1 card |

### 3.2 `course`

| Field | Type | Req. | Rules |
|---|---|---|---|
| `title` | string | yes | Non-empty. Shown as the course name |
| `group` | string | no | Non-empty if present. Groups related courses, e.g. a certification path |
| `trainingId` | string | no | Non-empty if present. External identifier. A string, even when numeric (`"182"`) |

### 3.3 Card

| Field | Type | Req. | Rules |
|---|---|---|---|
| `id` | string | yes | Non-empty, no whitespace. Unique within the file. Stable: never reused or renumbered (stored scores will reference it) |
| `prompt` | string | yes | Non-empty. The question. See section 5 for text conventions |
| `choices` | array of choice | yes | At least 2 entries. **Exactly one** has `correct: true`. Texts unique within the card |
| `show` | integer | no | Number of choices displayed. `2 ≤ show ≤ choices.length`. Default `4`, capped at `choices.length` |
| `explanation` | string | no | Non-empty if present. Shown after the student answers, whether the answer was right or wrong |
| `source` | object | no | Traceability back to the curriculum. Ignored by the player. See 3.4 |
| `curriculum_course` | string or null | no | Code of the curriculum course whose text covers the card's subject (e.g. `"F4"`, `"CAP"`); `null` = no course covers it. No whitespace. Ignored by the player |
| `reference` | object | no | Where the subject is documented. See 3.6 |

### 3.4 Choice

| Field | Type | Req. | Rules |
|---|---|---|---|
| `text` | string | yes | Non-empty, no leading or trailing whitespace. Unique within the card (exact, case-sensitive comparison) |
| `correct` | boolean | yes | JSON `true` / `false`, never the strings `"true"` / `"false"` |
| `explanation` | string | no | Non-empty if present. Why this choice is right, or what it gets wrong. Shown under the choice once the card is answered |

### 3.5 `source` (informational)

All fields are optional. The player never reads them. Extra fields are allowed here and nowhere else.

| Field | Type | Seen in examples |
|---|---|---|
| `unitId` | string | `"F1-U1"`, `"F1-U2"`, `"F1-U3"` |
| `lmsUnitId` | string | `"2879"`, `"2880"`, `"2881"` |
| `topicId` | string | `"1.1"`, `"2.1"`, `"3.2"` |
| `eo` | array of string | `["EO-1.2"]`, `[]` |
| `origin` | string | `"curriculum"`, `"mcq"` |

What these fields mean and which values are allowed is not defined here (see section 9).

### 3.6 `reference`

| Field | Type | Req. | Rules |
|---|---|---|---|
| `title` | string | yes | Non-empty. The link text |
| `url` | string | yes | `https://`, no whitespace. May carry a `#fragment`; a text fragment (`#:~:text=` plus a percent-encoded phrase from the page) scrolls to and highlights that phrase |

The player shows the link under the explanation, once the card is answered, and opens it in a new tab.

---

## 4. Rules that JSON Schema cannot express

A validator must also check these:

1. `cards[].id` is unique within the file.
2. `choices[].text` is unique within a card.
3. `choices[].text` has no leading or trailing whitespace.
4. If `show` is present, `show ≤ choices.length`.
5. Backticks come in pairs in `prompt`, `explanation`, every `choices[].text` and every `choices[].explanation` (see 5), and so do ```` ``` ```` code fences.

---

## 5. Text conventions

These apply to `prompt`, `choices[].text`, `choices[].explanation` and `explanation`.

- **Plain text.** HTML is never interpreted; `<b>` is shown as the literal characters `<b>`.
- **Inline code.** Wrap it in single backticks: `` `acc with balance = 0.0` ``. Backticks must come in pairs. A literal
  backtick cannot be written.
  - The player renders each backtick span as code, in the monospace font with ligatures off, so `->` stays `->`.
- **Code block.** Put code that is more than a name or a type on its own lines between ```` ``` ```` fences, in the
  prompt: `` "Given:\n```\nscale : Int -> Int -> Int\n```\nHow do you call it?" ``. The player shows it as a grey
  monospace block, left-aligned, with line breaks and indentation kept. One line break next to a fence is dropped.
- **Unicode** is used directly, not as escapes: `×`, `–`, `“ ”`, `…`.
- **Line breaks** (`\n`) are allowed in `prompt` only.
- **Length.** There is no hard limit, but the layout is designed for a phone:
  - prompt: one or two sentences
  - each choice: one line or a short sentence
  - explanation: one or two sentences
- **Hints** have no field of their own. Put them in the prompt, e.g. `"Past participle of “go” (I have …)"`.

---

## 6. Authoring guidance

- **Choice pool.** Give at least `show` choices. More choices than `show` means the student sees a different set each
  time. Example: the first Daml card has 6 choices and shows 4.
- **Distractors** should be plausible: common mistakes, near-misses, look-alikes (`Numeric 2` / `Numeric 18` against
  `Numeric 10`). Avoid joke answers and choices that obviously don't fit the question.
- **Self-contained choices.** Every choice must make sense on its own. It may be shown with any subset of the others, so
  never write "None of the above", "All of the above" or "Both A and B".
- **Explanation** says *why*, not only *what*. It is shown after wrong answers too, so it should teach the point.
- **Explanations per choice.** An `explanation` on each choice says why the right one is right and what each wrong
  one gets wrong. The player shows it under the choice after the answer, for every choice displayed.
- **Card id convention** in the Daml example: `<course>-<unit>-<topic>-c<nn>`, e.g. `F1-U1-1.1-c01`. The format does not
  enforce it.

---

## 7. Examples

### 7.1 Minimal course

```json
{
  "schemaVersion": 1,
  "course": { "title": "Multiplication 2–9" },
  "cards": [
    {
      "id": "MUL-c01",
      "prompt": "3 × 9",
      "choices": [
        { "text": "27", "correct": true },
        { "text": "24", "correct": false },
        { "text": "18", "correct": false },
        { "text": "36", "correct": false },
        { "text": "28", "correct": false }
      ]
    }
  ]
}
```

`show` is absent, so 4 of the 5 choices are shown: `27` plus 3 random others.

### 7.2 Full card

```json
{
  "id": "F1-U3-3.2-c01",
  "prompt": "In `(f . g) x`, which function runs first?",
  "choices": [
    { "text": "g", "correct": true },
    { "text": "f", "correct": false },
    { "text": "Both run on x independently", "correct": false },
    { "text": "Whichever is written first", "correct": false }
  ],
  "show": 4,
  "explanation": "`(f . g) x` is `f (g x)`: composition runs right to left.",
  "source": { "unitId": "F1-U3", "lmsUnitId": "2881", "topicId": "3.2", "eo": ["EO-3.3"], "origin": "curriculum" }
}
```

### 7.3 Invalid cards

| Problem | Fragment |
|---|---|
| Two correct choices | `{ "text": "g", "correct": true }, { "text": "f", "correct": true }` |
| No correct choice | every `correct` is `false` |
| `correct` as a string | `{ "text": "g", "correct": "true" }` |
| `show` below 2 | `"show": 1` |
| Misspelled field | `"explaination": "..."` |
| Duplicate choice text | `{ "text": "Int", ... }, { "text": "Int", ... }` |

---

## 8. JSON Schema (draft 2020-12)

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "flashcard-course.schema.json",
  "title": "Flashcard course, schemaVersion 1",
  "type": "object",
  "additionalProperties": false,
  "required": ["schemaVersion", "course", "cards"],
  "properties": {
    "schemaVersion": { "const": 1 },
    "course": {
      "type": "object",
      "additionalProperties": false,
      "required": ["title"],
      "properties": {
        "group": { "type": "string", "minLength": 1 },
        "title": { "type": "string", "minLength": 1 },
        "trainingId": { "type": "string", "minLength": 1 }
      }
    },
    "cards": {
      "type": "array",
      "minItems": 1,
      "items": { "$ref": "#/$defs/card" }
    }
  },
  "$defs": {
    "card": {
      "type": "object",
      "additionalProperties": false,
      "required": ["id", "prompt", "choices"],
      "properties": {
        "id": { "type": "string", "minLength": 1, "pattern": "^\\S+$" },
        "prompt": { "type": "string", "minLength": 1 },
        "choices": {
          "type": "array",
          "minItems": 2,
          "items": { "$ref": "#/$defs/choice" },
          "contains": { "properties": { "correct": { "const": true } } },
          "minContains": 1,
          "maxContains": 1
        },
        "show": { "type": "integer", "minimum": 2 },
        "explanation": { "type": "string", "minLength": 1 },
        "source": { "$ref": "#/$defs/source" },
        "curriculum_course": { "type": ["string", "null"], "pattern": "^\\S+$" },
        "reference": { "$ref": "#/$defs/reference" }
      }
    },
    "choice": {
      "type": "object",
      "additionalProperties": false,
      "required": ["text", "correct"],
      "properties": {
        "text": { "type": "string", "minLength": 1 },
        "correct": { "type": "boolean" },
        "explanation": { "type": "string", "minLength": 1 }
      }
    },
    "reference": {
      "type": "object",
      "additionalProperties": false,
      "required": ["title", "url"],
      "properties": {
        "title": { "type": "string", "minLength": 1 },
        "url": { "type": "string", "pattern": "^https://\\S+$" }
      }
    },
    "source": {
      "type": "object",
      "properties": {
        "unitId": { "type": "string" },
        "lmsUnitId": { "type": "string" },
        "topicId": { "type": "string" },
        "eo": { "type": "array", "items": { "type": "string" } },
        "origin": { "type": "string" }
      }
    }
  }
}
```

---

## 9. Open questions

1. **`source` fields.** What do `eo` and `origin` mean, and what values are allowed for `origin` besides `curriculum` and
   `mcq`?
2. **Course identity.** `course` has no id field. Stored scores will need a stable course key. Should `trainingId` be
   required and unique, or should a `course.id` be added?
3. **Card id scope.** Is `cards[].id` unique within the file only, or across all courses?
4. **Several correct choices.** Decided: no. A card has exactly one correct choice; the variation comes from which
   three of the five distractors are shown.
