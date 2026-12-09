package com.bentzn.flashcards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/**
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
class BokValidatorTest {

    private static final JsonMapper MAPPER = new JsonMapper();

    private static final String PENDING = "\"applicability\": { \"status\": \"pending\" }";

    private static final String VALID = """
            {
              "schemaVersion": 2,
              "version": "t",
              "levels": ["essentials", "foundation", "professional", "expert"],
              "profiles": [ { "id": "PROFILE-T", "title": "T", "networks": ["private"], "status": "unverified" } ],
              "domains": [
                { "id": "BOK-A01", "title": "A",
                  "depth": { "essentials": 1, "foundation": 2, "professional": 2, "expert": 2 } },
                { "id": "BOK-B03", "title": "B",
                  "depth": { "essentials": 0, "foundation": 0, "professional": 3, "expert": 4 } }
              ],
              "qualifications": [
                { "id": "Q-ESS", "title": "E", "level": "essentials", "tracks": ["devops"],
                  "instructionMinutes": 10, "examMinutes": 15, "proctored": false, "inventory": "complete",
                  "blocks": [ { "title": "b1", "minutes": 10, "objectives": ["OBJ-E01"] } ] },
                { "id": "Q-DOP", "title": "P", "level": "professional", "tracks": ["devops"],
                  "instructionMinutes": 20, "examMinutes": 90, "proctored": true, "inventory": "pending",
                  "blocks": [ { "title": "b2", "minutes": 20, "objectives": ["OBJ-P01.01"] } ] }
              ],
              "objectives": [
                { "id": "OBJ-E01", "qualification": "Q-ESS", "educational": "e", "domains": ["BOK-A01"],
                  "applicability": { "status": "pending" } },
                { "id": "OBJ-P01.01", "qualification": "Q-DOP", "educational": "p", "assessment": "a",
                  "domains": ["BOK-B03"], "applicability": { "status": "pending" } }
              ],
              "units": [
                { "id": "KU-A01.001", "domain": "BOK-A01", "level": "essentials", "depth": 1, "title": "u1",
                  "statement": "s1", "objectives": ["OBJ-E01"], "applicability": { "status": "pending" } },
                { "id": "KU-A01.002", "domain": "BOK-A01", "level": "essentials", "depth": 1, "title": "u2",
                  "statement": "s2", "objectives": ["OBJ-E01"], "prerequisites": ["KU-A01.001"],
                  "applicability": { "status": "pending" } }
              ]
            }
            """;


    private static List<String> errorsOf(String json) {
        return BokValidator.validate(MAPPER.readValue(json, Object.class));
    }


    @Test
    void validBok() {
        assertEquals(List.of(), errorsOf(VALID));
    }


    @Test
    void bundledBokIsValid() throws IOException {
        Object root = MAPPER.readValue(Files.readAllBytes(Path.of("bok", "bok.json")), Object.class);
        assertEquals(List.of(), BokValidator.validate(root));

        Map<?, ?> mapRoot = (Map<?, ?>) root;
        assertEquals(25, ((List<?>) mapRoot.get("domains")).size());
        Map<Object, Integer> mapCounts = new HashMap<>();
        for (Object objective : (List<?>) mapRoot.get("objectives")) {
            mapCounts.merge(((Map<?, ?>) objective).get("qualification"), 1, Integer::sum);
        }
        assertEquals(Map.of("Q-ESS", 11, "Q-TF", 18, "Q-DOP", 60, "Q-DOX", 42), mapCounts);

        Map<Object, Object> mapInventories = new HashMap<>();
        for (Object qualification : (List<?>) mapRoot.get("qualifications")) {
            mapInventories.put(((Map<?, ?>) qualification).get("id"), ((Map<?, ?>) qualification).get("inventory"));
        }
        assertEquals(Map.of("Q-ESS", "complete", "Q-TF", "pending", "Q-DOP", "pending", "Q-DOX", "pending"),
                mapInventories);
        assertEquals(23, ((List<?>) mapRoot.get("units")).size());
    }


    @Test
    void duplicateId() {
        assertInvalid(VALID.replace("\"id\": \"OBJ-P01.01\", \"qualification\"", "\"id\": \"OBJ-E01\", \"qualification\""),
                "duplicate id 'OBJ-E01'");
    }


    @Test
    void unknownDomain() {
        assertInvalid(VALID.replace("\"domains\": [\"BOK-B03\"]", "\"domains\": [\"BOK-Z99\"]"), "unknown domain 'BOK-Z99'");
    }


    @Test
    void domainOutOfScopeAtTheLevel() {
        assertInvalid(VALID.replace("\"domains\": [\"BOK-A01\"]", "\"domains\": [\"BOK-A01\", \"BOK-B03\"]"),
                "'BOK-B03' has depth 0 at essentials");
    }


    @Test
    void orphanObjective() {
        String extra = "{ \"id\": \"OBJ-P01.02\", \"qualification\": \"Q-DOP\", \"educational\": \"p\","
                + " \"assessment\": \"a\", \"domains\": [\"BOK-B03\"], " + PENDING + " }, ";
        assertInvalid(VALID.replace("{ \"id\": \"OBJ-P01.01\"", extra + "{ \"id\": \"OBJ-P01.01\""),
                "orphan objective, no block names 'OBJ-P01.02'");
    }


    @Test
    void blockNamesUnknownObjective() {
        assertInvalid(VALID.replace("\"minutes\": 10, \"objectives\": [\"OBJ-E01\"]",
                "\"minutes\": 10, \"objectives\": [\"OBJ-E01\", \"OBJ-E02\"]"), "unknown objective 'OBJ-E02'");
    }


    @Test
    void objectiveInTwoBlocks() {
        assertInvalid(VALID.replace("[\"OBJ-P01.01\"]", "[\"OBJ-P01.01\", \"OBJ-E01\"]"), "already in a block");
    }


    @Test
    void objectiveInAnotherQualificationsBlock() {
        assertInvalid(VALID.replace("\"qualification\": \"Q-ESS\"", "\"qualification\": \"Q-DOP\", \"assessment\": \"a\""),
                "not of its own qualification");
    }


    @Test
    void orphanDomain() {
        assertInvalid(VALID.replace("\"foundation\": 0", "\"foundation\": 2"),
                "orphan domain, 'BOK-B03' is in scope at foundation");
    }


    @Test
    void depthFalls() {
        assertInvalid(VALID.replace("\"professional\": 2, \"expert\": 2", "\"professional\": 2, \"expert\": 1"),
                "lower than at professional");
    }


    @Test
    void depthOutOfRange() {
        assertInvalid(VALID.replace("\"expert\": 4", "\"expert\": 5"), "must be an integer 0..4");
    }


    @Test
    void minutesAreNotTheSumOfTheBlocks() {
        assertInvalid(VALID.replace("\"minutes\": 20", "\"minutes\": 25"), "20 is not the sum of the blocks, 25");
    }


    @Test
    void proctoredNeedsAssessment() {
        assertInvalid(VALID.replace("\"assessment\": \"a\",", ""), "assessment: required");
    }


    @Test
    void unknownField() {
        assertInvalid(VALID.replace("\"educational\": \"e\"", "\"educational\": \"e\", \"note\": \"n\""),
                "unknown field 'note'");
    }


    @Test
    void applicability() {
        String verified = "\"applicability\": { \"status\": \"verified\", \"sourceUrl\": \"https://example.org/a\","
                + " \"section\": \"s\", \"retrievedUtc\": \"2026-01-31T12:00Z\", \"validatedUtc\": \"2026-01-31T12:00:00Z\" }";
        assertEquals(List.of(), errorsOf(VALID.replace(PENDING, verified)));
        assertInvalid(VALID.replace(PENDING, verified.replace(" \"section\": \"s\",", "")),
                "section: required when the status is verified");
        assertInvalid(VALID.replace(PENDING, verified.replace("https://", "http://")), "https://");
        assertInvalid(VALID.replace(PENDING, verified.replace("T12:00Z", "")), "must be UTC");
        assertInvalid(VALID.replace(PENDING, "\"applicability\": { \"status\": \"not_applicable\" }"),
                "rationale: required");
        assertEquals(List.of(), errorsOf(VALID.replace(PENDING,
                "\"applicability\": { \"status\": \"not_applicable\", \"rationale\": \"conceptual\" }")));
        assertInvalid(VALID.replace(PENDING, "\"applicability\": { \"status\": \"done\" }"), "status: must be one of");
    }


    @Test
    void wrongVersion() {
        assertInvalid(VALID.replace("\"schemaVersion\": 2", "\"schemaVersion\": 1"), "schemaVersion");
    }


    @Test
    void inventoryRequired() {
        assertInvalid(VALID.replace(" \"inventory\": \"complete\",", ""), "inventory: must be one of");
    }


    @Test
    void uncoveredObjectiveOfACompleteInventory() {
        assertInvalid(VALID.replace("\"inventory\": \"pending\"", "\"inventory\": \"complete\""),
                "uncovered objective, 'OBJ-P01.01'");
    }


    @Test
    void orphanUnit() {
        String orphan = VALID.replace("\"statement\": \"s1\", \"objectives\": [\"OBJ-E01\"]",
                "\"statement\": \"s1\", \"objectives\": []");
        assertInvalid(orphan, "orphan unit");
        assertEquals(List.of(), errorsOf(orphan.replace("\"objectives\": []", "\"objectives\": [], \"referenceOnly\": true")));
    }


    @Test
    void unitIdNotOfItsDomain() {
        assertInvalid(VALID.replace("\"id\": \"KU-A01.002\", \"domain\": \"BOK-A01\"",
                "\"id\": \"KU-A02.001\", \"domain\": \"BOK-A01\""), "does not belong to its domain 'BOK-A01'");
    }


    @Test
    void unitAgainstItsObjectives() {
        String later = VALID.replace("\"id\": \"KU-A01.002\", \"domain\": \"BOK-A01\", \"level\": \"essentials\"",
                "\"id\": \"KU-B03.001\", \"domain\": \"BOK-B03\", \"level\": \"professional\"");
        assertInvalid(later, "'OBJ-E01' does not name the unit's domain 'BOK-B03'");
        assertInvalid(later, "'OBJ-E01' is at essentials, before the unit's level professional");
        assertInvalid(VALID.replace("\"statement\": \"s2\", \"objectives\": [\"OBJ-E01\"]",
                "\"statement\": \"s2\", \"objectives\": [\"OBJ-E09\"]"), "unknown objective 'OBJ-E09'");
    }


    @Test
    void unitDepthAboveItsDomain() {
        assertInvalid(VALID.replace("\"depth\": 1, \"title\": \"u1\"", "\"depth\": 2, \"title\": \"u1\""),
                "inconsistent depth, 2 is above the depth of 'BOK-A01' at essentials, 1");
    }


    @Test
    void prerequisites() {
        assertInvalid(VALID.replace("[\"KU-A01.001\"]", "[\"KU-A01.009\"]"), "unknown prerequisite 'KU-A01.009'");
        assertInvalid(VALID.replace("\"statement\": \"s1\", \"objectives\": [\"OBJ-E01\"],",
                "\"statement\": \"s1\", \"objectives\": [\"OBJ-E01\"], \"prerequisites\": [\"KU-A01.002\"],"),
                "prerequisite cycle");
        assertInvalid(VALID.replace("[\"KU-A01.001\"]", "[\"KU-A01.002\"]"), "names itself");
    }


    @Test
    void missingOrNullValuesAreErrors() {
        assertInvalid(VALID.replace("\"networks\": [\"private\"], \"status\": \"unverified\"", "\"networks\": [\"private\"]"),
                "profiles[0].status: must be one of");
        assertInvalid(VALID.replace(PENDING, "\"applicability\": { }"), "applicability.status: must be one of");
        assertInvalid(VALID.replace("\"level\": \"essentials\", \"tracks\"", "\"tracks\""),
                "qualifications[0].level: must be one of");
        assertInvalid(VALID.replace("\"level\": \"essentials\", \"depth\": 1, \"title\": \"u1\"",
                "\"depth\": 1, \"title\": \"u1\""), "units[0].level: must be one of");
        assertInvalid(VALID.replace("\"tracks\": [\"devops\"]", "\"tracks\": [\"devops\", null]"),
                "'null' is a duplicate or not one of");
        assertInvalid(VALID.replace("\"networks\": [\"private\"]", "\"networks\": [null]"),
                "'null' is a duplicate or not one of");
    }


    private static void assertInvalid(String json, String fragment) {
        List<String> lstErrors = errorsOf(json);
        assertFalse(lstErrors.isEmpty(), "expected errors");
        assertTrue(lstErrors.stream().anyMatch(e -> e.contains(fragment)), lstErrors.toString());
    }
}
