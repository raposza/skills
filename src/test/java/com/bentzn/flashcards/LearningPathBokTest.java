package com.bentzn.flashcards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/**
 * Every learning path in courses/lessons/ against the body of knowledge, docs/learning-path-schema.md section 5: a path
 * that names a qualification has one lesson per block of it, with the block's minutes and objectives; every unit it
 * names is at the qualification's level, serves one of its lesson's objectives and comes after its prerequisites at that
 * level; every unit at that level is taught. Its flashcards, when it names a course: every choice explained; every card
 * tied to a lesson, or to the integration point, and testing only units taught by then; every lesson with a card.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
class LearningPathBokTest {

    private static final JsonMapper MAPPER = new JsonMapper();
    private static final Path DIR_LESSONS = Path.of("courses", PathStore.DIR_LESSONS_DEFAULT);


    private static Map<?, ?> read(Path file) throws IOException {
        return (Map<?, ?>) MAPPER.readValue(Files.readAllBytes(file), Object.class);
    }


    private static Set<Object> setOf(Object lst) {
        return new HashSet<>((List<?>) lst);
    }


    @Test
    void theEssentialsPathIsThere() {
        assertTrue(Files.isRegularFile(DIR_LESSONS.resolve("essentials.json")));
    }


    @Test
    void everyPathAgainstTheBodyOfKnowledge() throws IOException {
        Map<?, ?> bok = read(Path.of("bok", "bok.json"));
        Map<Object, Map<?, ?>> mapQualifications = new HashMap<>();
        for (Object qualification : (List<?>) bok.get("qualifications")) {
            mapQualifications.put(((Map<?, ?>) qualification).get("id"), (Map<?, ?>) qualification);
        }
        Map<Object, Map<?, ?>> mapUnits = new HashMap<>();
        for (Object unit : (List<?>) bok.get("units")) {
            mapUnits.put(((Map<?, ?>) unit).get("id"), (Map<?, ?>) unit);
        }

        List<Path> lstFiles = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(DIR_LESSONS, "*.json")) {
            stream.forEach(lstFiles::add);
        }
        assertFalse(lstFiles.isEmpty());
        for (Path file : lstFiles) {
            Map<?, ?> root = read(file);
            assertEquals(List.of(), PathValidator.validate(root), file.toString());
            Object idQualification = ((Map<?, ?>) root.get("path")).get("qualification");
            if (idQualification != null)
                check(file.getFileName().toString(), root, mapQualifications.get(idQualification), mapUnits);
        }
    }


    private static void check(String name, Map<?, ?> root, Map<?, ?> mapQualification, Map<Object, Map<?, ?>> mapUnits)
            throws IOException {
        assertNotNull(mapQualification, name + ": unknown qualification");
        Object level = mapQualification.get("level");
        List<?> lstBlocks = (List<?>) mapQualification.get("blocks");
        List<?> lstLessons = (List<?>) root.get("lessons");
        assertEquals(lstBlocks.size(), lstLessons.size(), name + ": one lesson per block");

        Set<Object> setTaught = new HashSet<>();
        // lesson id -> its own units; lesson id -> the units taught by the end of it
        Map<Object, Set<Object>> mapOwn = new HashMap<>();
        Map<Object, Set<Object>> mapTaughtBy = new HashMap<>();
        for (int i = 0; i < lstLessons.size(); i++) {
            Map<?, ?> mapBlock = (Map<?, ?>) lstBlocks.get(i);
            Map<?, ?> mapLesson = (Map<?, ?>) lstLessons.get(i);
            String where = name + " " + mapLesson.get("id");
            assertEquals(((Number) mapBlock.get("minutes")).intValue(), ((Number) mapLesson.get("minutes")).intValue(),
                    where + ": minutes");
            Set<Object> setObjectives = mapLesson.get("objectives") == null ? Set.of() : setOf(mapLesson.get("objectives"));
            assertEquals(setOf(mapBlock.get("objectives")), setObjectives, where + ": objectives");

            List<?> lstUnits = mapLesson.get("units") == null ? List.of() : (List<?>) mapLesson.get("units");
            mapOwn.put(mapLesson.get("id"), new HashSet<>(lstUnits));
            for (Object idUnit : lstUnits) {
                Map<?, ?> mapUnit = mapUnits.get(idUnit);
                assertNotNull(mapUnit, where + ": unknown unit " + idUnit);
                assertEquals(level, mapUnit.get("level"), where + ": " + idUnit + " is not at " + level);
                Set<Object> setServed = setOf(mapUnit.get("objectives"));
                setServed.retainAll(setObjectives);
                assertFalse(setServed.isEmpty(), where + ": " + idUnit + " serves none of the lesson's objectives");
                if (mapUnit.get("prerequisites") instanceof List<?> lstPrerequisites) {
                    for (Object idPrerequisite : lstPrerequisites) {
                        Map<?, ?> mapPrerequisite = mapUnits.get(idPrerequisite);
                        boolean earlierLevel = mapPrerequisite != null && BokValidator.LST_LEVELS
                                .indexOf(mapPrerequisite.get("level")) < BokValidator.LST_LEVELS.indexOf(level);
                        assertTrue(setTaught.contains(idPrerequisite) || earlierLevel,
                                where + ": " + idUnit + " needs " + idPrerequisite + " taught before it");
                    }
                }
                setTaught.add(idUnit);
            }
            mapTaughtBy.put(mapLesson.get("id"), new HashSet<>(setTaught));
        }

        Set<Object> setAtLevel = new HashSet<>();
        for (Map.Entry<Object, Map<?, ?>> entry : mapUnits.entrySet()) {
            if (level.equals(entry.getValue().get("level")))
                setAtLevel.add(entry.getKey());
        }
        assertEquals(setAtLevel, setTaught, name + ": every unit at " + level + " taught");

        Object idCourse = ((Map<?, ?>) root.get("path")).get("flashcards");
        if (idCourse != null)
            checkFlashcards(name, idCourse, mapOwn, mapTaughtBy, setTaught);
    }


    private static void checkFlashcards(String name, Object idCourse, Map<Object, Set<Object>> mapOwn,
            Map<Object, Set<Object>> mapTaughtBy, Set<Object> setTaught) throws IOException {
        Path file = Path.of("courses", idCourse + ".json");
        assertTrue(Files.isRegularFile(file), name + ": no flashcard course " + file);
        Map<?, ?> course = read(file);
        assertEquals(List.of(), CourseValidator.validate(course), file.toString());

        Set<Object> setLessonsCarded = new HashSet<>();
        for (Object card : (List<?>) course.get("cards")) {
            Map<?, ?> mapCard = (Map<?, ?>) card;
            String where = file.getFileName() + " " + mapCard.get("id");
            for (Object choice : (List<?>) mapCard.get("choices")) {
                assertNotNull(((Map<?, ?>) choice).get("explanation"), where + ": a choice without an explanation");
            }
            assertTrue(mapCard.get("source") instanceof Map, where + ": no source");
            Map<?, ?> mapSource = (Map<?, ?>) mapCard.get("source");
            assertTrue(mapSource.get("units") instanceof List<?> lst && !lst.isEmpty(), where + ": no source.units");
            Set<Object> setUnits = setOf(mapSource.get("units"));

            Object lesson = mapSource.get("lesson");
            if (lesson == null) {
                assertEquals(Boolean.TRUE, mapSource.get("integration"), where + ": neither a lesson nor the integration point");
                assertTrue(setTaught.containsAll(setUnits), where + ": tests a unit the path does not teach");
                continue;
            }
            assertTrue(mapTaughtBy.containsKey(lesson), where + ": unknown lesson " + lesson);
            assertTrue(mapTaughtBy.get(lesson).containsAll(setUnits), where + ": tests a unit not taught by the end of " + lesson);
            Set<Object> setOwn = new HashSet<>(setUnits);
            setOwn.retainAll(mapOwn.get(lesson));
            assertFalse(setOwn.isEmpty(), where + ": tests none of the units of " + lesson);
            setLessonsCarded.add(lesson);
        }
        assertEquals(mapOwn.keySet(), setLessonsCarded, name + ": every lesson has a flashcard");
    }
}
