package com.bentzn.flashcards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tools.jackson.databind.json.JsonMapper;

/**
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
class PathStoreTest {

    private static final JsonMapper MAPPER = new JsonMapper();

    private static final String PATH = """
            { "schemaVersion": 1, "path": { "title": "T", "summary": "s" },
              "lessons": [ { "id": "a", "title": "A", "minutes": 5, "body": [ { "p": "x" } ] },
                           { "id": "b", "title": "B", "minutes": 7, "body": [ { "p": "y" } ] } ] }
            """;


    @Test
    void listsValidPathsOnly(@TempDir Path dir) throws IOException {
        Path dirLessons = Files.createDirectory(dir.resolve("lessons"));
        Files.writeString(dirLessons.resolve("good.json"), PATH, StandardCharsets.UTF_8);
        Files.writeString(dirLessons.resolve("bad.json"), PATH.replace("\"minutes\": 5", "\"minutes\": 0"),
                StandardCharsets.UTF_8);
        Files.writeString(dirLessons.resolve("note.txt"), "x", StandardCharsets.UTF_8);
        PathStore store = new PathStore(dir.toString(), "", MAPPER);

        assertEquals(List.of(new PathInfo("good", "T", "s", null, null, 2, 12)), store.list());
        assertTrue(store.get("good").isPresent());
        assertTrue(store.get("bad").isEmpty());
        assertTrue(store.get("../lessons/good").isEmpty());
        assertTrue(store.get("missing").isEmpty());
    }


    @Test
    void lessonsDirectory(@TempDir Path dir) {
        assertEquals(dir.resolve("lessons"), PathStore.dirOf(dir.toString(), ""));
        assertEquals(dir.resolve("other"), PathStore.dirOf(dir.resolve("courses").toString(), dir.resolve("other").toString()));
    }


    @Test
    void courseListIgnoresTheLessonsDirectory(@TempDir Path dir) throws IOException {
        Path dirLessons = Files.createDirectory(dir.resolve("lessons"));
        Files.writeString(dirLessons.resolve("good.json"), PATH, StandardCharsets.UTF_8);
        assertEquals(List.of(), new CourseStore(dir.toString(), "", MAPPER).list());
    }
}
