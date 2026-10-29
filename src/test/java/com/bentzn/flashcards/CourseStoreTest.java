package com.bentzn.flashcards;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tools.jackson.databind.json.JsonMapper;

/**
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
class CourseStoreTest {

    private static final JsonMapper MAPPER = new JsonMapper();


    private static void write(Path dir, String id, String group) throws IOException {
        String course = group == null ? "{ \"title\": \"" + id + "\" }"
                : "{ \"title\": \"" + id + "\", \"group\": \"" + group + "\" }";
        String json = "{ \"schemaVersion\": 1, \"course\": " + course + ", \"cards\": [ { \"id\": \"c1\", \"prompt\": \"p\","
                + " \"choices\": [ { \"text\": \"a\", \"correct\": true }, { \"text\": \"b\", \"correct\": false } ] } ] }";
        Files.writeString(dir.resolve(id + ".json"), json, StandardCharsets.UTF_8);
    }


    private static List<String> idsOf(CourseStore store) {
        List<String> lst = new ArrayList<>();
        for (CourseInfo info : store.list()) {
            lst.add(info.id());
        }
        return lst;
    }


    @Test
    void groupOrderThenId(@TempDir Path dir) throws IOException {
        write(dir, "a1", "Later");
        write(dir, "a2", "Later");
        write(dir, "b1", "Unlisted");
        write(dir, "c0", null);
        write(dir, "f1", "First");
        write(dir, "f2", "First");
        CourseStore store = new CourseStore(dir.toString(), " First , Later ,", MAPPER);
        assertEquals(List.of("f1", "f2", "a1", "a2", "b1", "c0"), idsOf(store));
    }


    @Test
    void noGroupOrderIsIdOrder(@TempDir Path dir) throws IOException {
        write(dir, "f1", "First");
        write(dir, "a1", "Later");
        CourseStore store = new CourseStore(dir.toString(), "", MAPPER);
        assertEquals(List.of("a1", "f1"), idsOf(store));
    }


    @Test
    void parseGroupOrder() {
        assertEquals(List.of("A", "B c"), CourseStore.parseGroupOrder(" A ,, B c ,"));
        assertEquals(List.of(), CourseStore.parseGroupOrder(null));
    }
}
