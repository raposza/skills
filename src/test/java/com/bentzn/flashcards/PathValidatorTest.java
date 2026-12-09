package com.bentzn.flashcards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/**
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
class PathValidatorTest {

    private static final JsonMapper MAPPER = new JsonMapper();

    private static final String VALID = """
            {
              "schemaVersion": 1,
              "path": { "title": "Essentials", "qualification": "Q-ESS", "summary": "s" },
              "lessons": [
                { "id": "one", "title": "One", "minutes": 5, "objectives": ["OBJ-E00"], "units": ["KU-A01.001"],
                  "body": [ { "h": "Head" }, { "p": "Text with `code`." }, { "ul": ["a", "b"] } ] },
                { "id": "two", "title": "Two", "minutes": 5, "body": [ { "p": "x" } ] }
              ]
            }
            """;


    private static List<String> errorsOf(String json) {
        return PathValidator.validate(MAPPER.readValue(json, Object.class));
    }


    private static void assertInvalid(String json, String fragment) {
        List<String> lstErrors = errorsOf(json);
        assertFalse(lstErrors.isEmpty(), "expected errors");
        assertTrue(lstErrors.stream().anyMatch(e -> e.contains(fragment)), lstErrors.toString());
    }


    @Test
    void validPath() {
        assertEquals(List.of(), errorsOf(VALID));
    }


    @Test
    void fencesOnlyInParagraphs() {
        assertEquals(List.of(), errorsOf(VALID.replace("\"p\": \"x\"", "\"p\": \"Given:\\n```\\nf x\\n```\"")));
        assertInvalid(VALID.replace("\"h\": \"Head\"", "\"h\": \"```x```\""), "code fence not allowed here");
        assertInvalid(VALID.replace("[\"a\", \"b\"]", "[\"a\", \"```b```\"]"), "code fence not allowed here");
    }


    @Test
    void wrongVersion() {
        assertInvalid(VALID.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2"), "schemaVersion: must be 1");
    }


    @Test
    void unknownField() {
        assertInvalid(VALID.replace("\"title\": \"Two\"", "\"title\": \"Two\", \"note\": \"n\""), "unknown field 'note'");
    }


    @Test
    void missingSummary() {
        assertInvalid(VALID.replace(", \"summary\": \"s\"", ""), "path.summary: required");
    }


    @Test
    void badQualification() {
        assertInvalid(VALID.replace("\"Q-ESS\"", "\"ESS\""), "path.qualification: must be a string matching");
    }


    @Test
    void flashcards() {
        assertEquals(List.of(), errorsOf(VALID.replace("\"summary\": \"s\"", "\"summary\": \"s\", \"flashcards\": \"essentials_flashcards\"")));
        assertInvalid(VALID.replace("\"summary\": \"s\"", "\"summary\": \"s\", \"flashcards\": \"../x\""),
                "path.flashcards: must be a course id");
    }


    @Test
    void lessonIds() {
        assertInvalid(VALID.replace("\"id\": \"two\"", "\"id\": \"one\""), "duplicate id 'one'");
        assertInvalid(VALID.replace("\"id\": \"two\"", "\"id\": \"Two 2\""), "lessons[1].id: required string matching");
    }


    @Test
    void minutes() {
        assertInvalid(VALID.replace("\"title\": \"Two\", \"minutes\": 5", "\"title\": \"Two\", \"minutes\": 0"),
                "lessons[1].minutes: required integer > 0");
    }


    @Test
    void objectivesAndUnits() {
        assertInvalid(VALID.replace("\"KU-A01.001\"", "\"KU-A1\""), "'KU-A1' does not match");
        assertInvalid(VALID.replace("[\"OBJ-E00\"]", "[\"OBJ-E00\", \"OBJ-E00\"]"), "duplicate 'OBJ-E00'");
        assertInvalid(VALID.replace("[\"OBJ-E00\"]", "[]"), "objectives: must be a non-empty array");
    }


    @Test
    void blocks() {
        assertInvalid(VALID.replace("{ \"h\": \"Head\" }", "{ \"h\": \"Head\", \"p\": \"x\" }"), "exactly one of");
        assertInvalid(VALID.replace("{ \"h\": \"Head\" }", "{ \"img\": \"x\" }"), "exactly one of");
        assertInvalid(VALID.replace("[\"a\", \"b\"]", "[]"), "ul: required non-empty array");
        assertInvalid(VALID.replace("[\"a\", \"b\"]", "[\"a\", 3]"), "ul[1]: must be a non-empty string");
        assertInvalid(VALID.replace("[ { \"p\": \"x\" } ]", "[]"), "lessons[1].body: required non-empty array");
    }


    @Test
    void unpairedBacktick() {
        assertInvalid(VALID.replace("`code`.", "`code."), "unpaired backtick");
    }
}
