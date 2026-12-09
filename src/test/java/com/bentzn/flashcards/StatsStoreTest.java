package com.bentzn.flashcards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.json.JsonMapper;

/**
 * Against the course and learning path files of this repository.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
class StatsStoreTest {

    private static final JsonMapper MAPPER = new JsonMapper();
    private static final String DIR_COURSES = "courses";
    private static final String PATH = "essentials";
    private static final String COURSE = "daml3_f1";


    /** a clock that is moved by the test */
    private static final class TestClock extends Clock {

        private Instant now;


        TestClock(String now) {
            this.now = Instant.parse(now);
        }


        void set(String nowNew) {
            now = Instant.parse(nowNew);
        }


        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }


        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }


        @Override
        public Instant instant() {
            return now;
        }
    }


    private static PathStore paths() {
        return new PathStore(DIR_COURSES, "", MAPPER);
    }


    private static CourseStore courses() {
        return new CourseStore(DIR_COURSES, "", MAPPER);
    }


    private static StatsStore store(String dirStats, int days, Clock clock) {
        return new StatsStore(dirStats, days, paths(), courses(), MAPPER, clock);
    }


    private static List<String> lessonIds() {
        List<String> lstIds = new ArrayList<>();
        for (Object lesson : (List<?>) paths().get(PATH).orElseThrow().get("lessons")) {
            lstIds.add((String) ((Map<?, ?>) lesson).get("id"));
        }
        return lstIds;
    }


    private static int status(Runnable call) {
        return assertThrows(ResponseStatusException.class, call::run).getStatusCode().value();
    }


    @Test
    void notRecordedWithoutADirectory() {
        StatsStore store = store("", 365, Clock.systemUTC());
        assertFalse(store.isOn());
        StatsStore.Event event = store.parse("/");
        assertEquals(404, status(() -> store.record("x", event, "PT", false)));
        assertEquals(404, status(() -> store.report(null, null)));
    }


    @Test
    void parsesThePagesOfThePlayerOnly() {
        StatsStore store = store("", 365, Clock.systemUTC());
        String lesson = lessonIds().get(0);
        String group = null;
        for (CourseInfo info : courses().list()) {
            if (COURSE.equals(info.id()))
                group = info.group();
        }
        assertEquals(StatsStore.KIND_HOME, store.parse("/").kind());
        assertEquals(StatsStore.KIND_HOME, store.parse("").kind());
        assertEquals(StatsStore.KIND_FLASHCARDS, store.parse("/flashcards").kind());
        assertEquals(new StatsStore.Event(StatsStore.KIND_PATH, PATH, null, null, null), store.parse("/p/" + PATH));
        assertEquals(new StatsStore.Event(StatsStore.KIND_LESSON, PATH, lesson, null, null),
                store.parse("#/p/" + PATH + "/" + lesson));
        assertEquals(new StatsStore.Event(StatsStore.KIND_RUN, null, null, COURSE, null), store.parse("/t/" + COURSE));
        assertEquals(new StatsStore.Event(StatsStore.KIND_END, null, null, COURSE, null),
                store.parse("/t/" + COURSE + "/end"));
        if (group != null)
            assertEquals(new StatsStore.Event(StatsStore.KIND_GROUP, null, null, null, group),
                    store.parse("/g/" + URLEncoder.encode(group, StandardCharsets.UTF_8).replace("+", "%20")));

        assertNull(store.parse("/p/no_such_path"));
        assertNull(store.parse("/p/" + PATH + "/no-such-lesson"));
        assertNull(store.parse("/p/../" + PATH));
        assertNull(store.parse("/t/no_such_course"));
        assertNull(store.parse("/t/" + COURSE + "/other"));
        assertNull(store.parse("/g/no such group"));
        assertNull(store.parse("/debug/p/" + PATH));
        assertNull(store.parse("/p/" + PATH + "/"));
        assertNull(store.parse("/p/%zz"));
        assertNull(store.parse("p/" + PATH));
        assertNull(store.parse("/" + "x".repeat(StatsStore.LEN_ROUTE_MAX)));
        assertNull(store.parse(null));
    }


    @Test
    @SuppressWarnings("unchecked")
    void reportsTriedFinishedRunsCountriesAndUsage(@TempDir Path dir) {
        TestClock clock = new TestClock("2026-12-07T10:00:00Z");
        StatsStore store = store(dir.resolve("stats").toString(), 365, clock);
        List<String> lstLessons = lessonIds();

        // a: every lesson, the first at 10:00 on the 7th, the last 30 minutes later on the 8th; a run of flashcards
        store.record("a", store.parse("/p/" + PATH), "PT", true);
        store.record("a", store.parse("/p/" + PATH + "/" + lstLessons.get(0)), "PT", true);
        clock.set("2026-12-08T09:00:00Z");
        store.record("a", store.parse("/t/" + COURSE), "PT", true);
        clock.set("2026-12-08T09:12:00Z");
        store.record("a", store.parse("/t/" + COURSE + "/end"), "PT", true);
        clock.set("2026-12-08T10:30:00Z");
        for (String lesson : lstLessons) {
            store.record("a", store.parse("/p/" + PATH + "/" + lesson), "PT", true);
        }
        // b: the first lesson only; a run never finished; a summary without a start
        clock.set("2026-12-08T11:00:00Z");
        store.record("b", store.parse("/p/" + PATH + "/" + lstLessons.get(0)), "DE", false);
        store.record("b", store.parse("/t/" + COURSE + "/end"), "DE", false);
        store.record("b", store.parse("/t/" + COURSE), "DE", false);
        // c: the main page only
        store.record("c", store.parse("/"), GeoIp.UNKNOWN, false);

        Map<String, Object> doc = store.report(null, "2026-12-08");
        assertEquals(3, doc.get("learners"));
        assertEquals("2025-12-09", doc.get("from"));

        Map<String, Object> mapPath = null;
        for (Map<String, Object> map : (List<Map<String, Object>>) doc.get("paths")) {
            if (PATH.equals(map.get("id")))
                mapPath = map;
        }
        assertNotNull(mapPath);
        assertEquals(1, mapPath.get("pageLearners"));
        assertEquals(2, mapPath.get("tried"));
        assertEquals(1, mapPath.get("finished"));
        assertEquals(1, mapPath.get("unfinished"));
        Map<String, Object> mapMinutes = (Map<String, Object>) mapPath.get("finishMinutes");
        assertEquals(1, mapMinutes.get("count"));
        assertEquals(24.0 * 60 + 30, mapMinutes.get("median"));
        List<Map<String, Object>> lstPerLesson = (List<Map<String, Object>>) mapPath.get("perLesson");
        assertEquals(2, lstPerLesson.get(0).get("learners"));
        assertEquals(1, lstPerLesson.get(0).get("stoppedAfter"));

        Map<String, Object> mapCourse = null;
        for (Map<String, Object> map : (List<Map<String, Object>>) doc.get("courses")) {
            if (COURSE.equals(map.get("id")))
                mapCourse = map;
        }
        assertNotNull(mapCourse);
        assertEquals(2, mapCourse.get("learners"));
        assertEquals(1, mapCourse.get("learnersFinished"));
        assertEquals(2, mapCourse.get("runsStarted"));
        assertEquals(1, mapCourse.get("runsFinished"));
        assertEquals(12.0, ((Map<String, Object>) mapCourse.get("runMinutes")).get("median"));

        List<Map<String, Object>> lstCountries = (List<Map<String, Object>>) doc.get("countries");
        assertEquals(3, lstCountries.size());
        assertEquals("--", lstCountries.get(0).get("country"));

        Map<String, Object> mapUsage = (Map<String, Object>) doc.get("usage");
        assertEquals(1, mapUsage.get("learnersMobile"));
        assertEquals(2, mapUsage.get("learnersDesktop"));
        assertEquals(1, mapUsage.get("learnersReturning"));
        assertEquals(3, ((Map<String, Object>) mapUsage.get("newLearnersByMonth")).get("2026-12"));

        Map<String, Object> docDay = store.report("2026-12-07", "2026-12-07");
        assertEquals(1, docDay.get("learners"));
        assertEquals(400, status(() -> store.report("2026-12-08", "2026-12-07")));
        assertEquals(400, status(() -> store.report("yesterday", null)));
    }


    @Test
    void deletesTheDaysNoLongerKept(@TempDir Path dir) throws IOException {
        Path dirStats = Files.createDirectories(dir.resolve("stats"));
        Path fileOld = Files.writeString(dirStats.resolve("events-2026-12-01.jsonl"), "{}\n");
        Path fileKept = Files.writeString(dirStats.resolve("events-2026-12-02.jsonl"), "garbage\n");
        Path fileOther = Files.writeString(dirStats.resolve("notes.txt"), "x");
        TestClock clock = new TestClock("2026-12-08T12:00:00Z");
        StatsStore store = store(dirStats.toString(), 7, clock);
        store.record("a", store.parse("/"), "PT", false);
        assertFalse(Files.exists(fileOld));
        assertTrue(Files.exists(fileKept));
        assertTrue(Files.exists(fileOther));
        assertTrue(Files.exists(dirStats.resolve("events-2026-12-08.jsonl")));
        assertEquals(1, store.report(null, null).get("events"));
    }
}
