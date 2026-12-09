package com.bentzn.flashcards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/**
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
class CourseValidatorTest {

    private static final JsonMapper MAPPER = new JsonMapper();

    private static final String VALID = """
            {
              "schemaVersion": 1,
              "course": { "title": "T" },
              "cards": [
                { "id": "c1", "prompt": "In `(f . g) x`?", "choices": [
                  { "text": "g", "correct": true },
                  { "text": "f", "correct": false },
                  { "text": "x", "correct": false } ], "show": 3, "explanation": "`f (g x)`" }
              ]
            }
            """;


    private static List<String> errorsOf(String json) {
        return CourseValidator.validate(MAPPER.readValue(json, Object.class));
    }


    @Test
    void validCourse() {
        assertEquals(List.of(), errorsOf(VALID));
    }


    @Test
    void bundledCoursesAreValid() throws IOException {
        int cntFiles = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of("courses"), "*.json")) {
            for (Path file : stream) {
                cntFiles++;
                List<String> lstErrors = CourseValidator.validate(MAPPER.readValue(Files.readAllBytes(file), Object.class));
                assertEquals(List.of(), lstErrors, file.toString());
            }
        }
        assertTrue(cntFiles > 0);
    }


    @Test
    void curriculumCourse() {
        assertEquals(List.of(), errorsOf(VALID.replace("\"show\": 3,", "\"show\": 3, \"curriculum_course\": \"F1\",")));
        assertEquals(List.of(), errorsOf(VALID.replace("\"show\": 3,", "\"show\": 3, \"curriculum_course\": null,")));
        assertInvalid(VALID.replace("\"show\": 3,", "\"show\": 3, \"curriculum_course\": \"\","), "curriculum_course");
        assertInvalid(VALID.replace("\"show\": 3,", "\"show\": 3, \"curriculum_course\": 1,"), "curriculum_course");
    }


    @Test
    void reference() {
        String ref = "\"show\": 3, \"reference\": { \"title\": \"Docs\", \"url\": \"https://example.org/a#b\" },";
        assertEquals(List.of(), errorsOf(VALID.replace("\"show\": 3,", ref)));
        assertInvalid(VALID.replace("\"show\": 3,", ref.replace("https://", "http://")), "https://");
        assertInvalid(VALID.replace("\"show\": 3,", ref.replace("\"title\": \"Docs\", ", "")), "reference.title: required");
        assertInvalid(VALID.replace("\"show\": 3,", ref.replace("\"title\"", "\"name\"")), "unknown field 'name'");
        assertInvalid(VALID.replace("\"show\": 3,", "\"show\": 3, \"reference\": \"https://example.org\","), "must be an object");
    }


    @Test
    void choiceExplanation() {
        String choice = "{ \"text\": \"f\", \"correct\": false }";
        assertEquals(List.of(), errorsOf(VALID.replace(choice,
                "{ \"text\": \"f\", \"correct\": false, \"explanation\": \"`f` runs second\" }")));
        assertInvalid(VALID.replace(choice, "{ \"text\": \"f\", \"correct\": false, \"explanation\": \"\" }"),
                "choices[1].explanation: must be a non-empty string");
        assertInvalid(VALID.replace(choice, "{ \"text\": \"f\", \"correct\": false, \"explanation\": \"`f\" }"),
                "choices[1].explanation: unpaired backtick");
    }


    @Test
    void twoCorrect() {
        assertInvalid(VALID.replace("\"f\", \"correct\": false", "\"f\", \"correct\": true"), "exactly one");
    }


    @Test
    void noCorrect() {
        assertInvalid(VALID.replace("\"g\", \"correct\": true", "\"g\", \"correct\": false"), "exactly one");
    }


    @Test
    void correctAsString() {
        assertInvalid(VALID.replace("\"correct\": true", "\"correct\": \"true\""), "required boolean");
    }


    @Test
    void showTooLarge() {
        assertInvalid(VALID.replace("\"show\": 3", "\"show\": 4"), "exceeds");
    }


    @Test
    void showTooSmall() {
        assertInvalid(VALID.replace("\"show\": 3", "\"show\": 1"), ">= 2");
    }


    @Test
    void unknownField() {
        assertInvalid(VALID.replace("\"explanation\"", "\"explaination\""), "unknown field 'explaination'");
    }


    @Test
    void duplicateChoiceText() {
        assertInvalid(VALID.replace("\"text\": \"x\"", "\"text\": \"f\""), "duplicate text");
    }


    @Test
    void unpairedBacktick() {
        assertInvalid(VALID.replace("\"`f (g x)`\"", "\"`f (g x)\""), "unpaired backtick");
    }


    @Test
    void codeFence() {
        assertEquals(List.of(), errorsOf(VALID.replace("\"In `(f . g) x`?\"", "\"Given:\\n```\\nf . g\\n```\\nWhat runs first?\"")));
        assertInvalid(VALID.replace("\"In `(f . g) x`?\"", "\"Given:\\n```\\nf . g`\\nWhat runs first?\""), "unpaired code fence");
    }


    @Test
    void wrongVersion() {
        assertInvalid(VALID.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2"), "schemaVersion");
    }


    private static void assertInvalid(String json, String fragment) {
        List<String> lstErrors = errorsOf(json);
        assertFalse(lstErrors.isEmpty(), "expected errors");
        assertTrue(lstErrors.stream().anyMatch(e -> e.contains(fragment)), lstErrors.toString());
    }
}
