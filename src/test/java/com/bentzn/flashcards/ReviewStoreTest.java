package com.bentzn.flashcards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.json.JsonMapper;

/**
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
class ReviewStoreTest {

    private static final JsonMapper MAPPER = new JsonMapper();

    private static final String PATH = """
            { "schemaVersion": 1, "path": { "title": "T", "summary": "s" },
              "lessons": [ { "id": "a", "title": "A", "minutes": 5, "body": [ { "p": "x" }, { "h": "y" } ] } ] }
            """;

    private static final String NAME_MP3 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef.mp3";


    private static ReviewStore store(Path dir, String dirReviewProp) throws IOException {
        Path dirLessons = Files.createDirectories(dir.resolve("courses").resolve("lessons"));
        Files.writeString(dirLessons.resolve("p.json"), PATH, StandardCharsets.UTF_8);
        return new ReviewStore(dirReviewProp, new PathStore(dir.resolve("courses").toString(), "", MAPPER), MAPPER);
    }


    private static Map<String, Object> entry(Object recording, Object ok, Object comment) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("recording", recording);
        entry.put("ok", ok);
        entry.put("comment", comment);
        return entry;
    }


    private static int status(Runnable call) {
        return assertThrows(ResponseStatusException.class, call::run).getStatusCode().value();
    }


    @SuppressWarnings("unchecked")
    private static Map<String, Object> blocks(Map<String, Object> doc) {
        return (Map<String, Object>) doc.get("blocks");
    }


    @Test
    void notOfferedWithoutADirectory(@TempDir Path dir) throws IOException {
        ReviewStore store = store(dir, "");
        assertEquals(404, status(() -> store.get("p", "a")));
        assertEquals(404, status(() -> store.put("p", "a", "0", entry(null, true, ""))));
    }


    @Test
    void storesAndResumes(@TempDir Path dir) throws IOException {
        String dirReview = dir.resolve("review").toString();
        ReviewStore store = store(dir, dirReview);
        assertTrue(blocks(store.get("p", "a")).isEmpty());

        Map<String, Object> saved = store.put("p", "a", "1", entry(NAME_MP3, false, "Say Daml as /ˈdæml̩/."));
        assertEquals(NAME_MP3, saved.get("recording"));
        assertTrue(saved.containsKey("updated"));
        store.put("p", "a", "0", entry(null, true, ""));
        assertTrue(Files.isRegularFile(dir.resolve("review").resolve("p").resolve("a.json")));

        Map<String, Object> doc = store(dir, dirReview).get("p", "a");
        assertEquals("p", doc.get("path"));
        assertEquals("a", doc.get("lesson"));
        assertEquals(List.of("0", "1"), List.copyOf(blocks(doc).keySet()));
        Map<?, ?> mapBlock = (Map<?, ?>) blocks(doc).get("1");
        assertEquals("Say Daml as /ˈdæml̩/.", mapBlock.get("comment"));
        assertEquals(false, mapBlock.get("ok"));
        assertEquals(NAME_MP3, mapBlock.get("recording"));
        assertEquals(true, ((Map<?, ?>) blocks(doc).get("0")).get("ok"));
    }


    @Test
    void anEntryNotOkAndWithoutCommentIsRemoved(@TempDir Path dir) throws IOException {
        ReviewStore store = store(dir, dir.resolve("review").toString());
        store.put("p", "a", "0", entry(NAME_MP3, true, ""));
        assertTrue(store.put("p", "a", "0", entry(NAME_MP3, false, "")).isEmpty());
        assertTrue(blocks(store.get("p", "a")).isEmpty());
    }


    @Test
    void refusesWhatIsNoBlockOrNoEntry(@TempDir Path dir) throws IOException {
        ReviewStore store = store(dir, dir.resolve("review").toString());
        Map<String, Object> ok = entry(null, true, "");
        assertEquals(404, status(() -> store.get("q", "a")));
        assertEquals(404, status(() -> store.get("../p", "a")));
        assertEquals(404, status(() -> store.get("p", "b")));
        assertEquals(404, status(() -> store.put("p", "a", "2", ok)));
        assertEquals(404, status(() -> store.put("p", "a", "01", ok)));
        assertEquals(404, status(() -> store.put("p", "a", "-1", ok)));

        assertEquals(400, status(() -> store.put("p", "a", "0", entry("x.mp3", true, ""))));
        assertEquals(400, status(() -> store.put("p", "a", "0", entry(null, "true", ""))));
        assertEquals(400, status(() -> store.put("p", "a", "0", entry(null, true, null))));
        assertEquals(400, status(() -> store.put("p", "a", "0",
                entry(null, true, "x".repeat(ReviewStore.LEN_COMMENT_MAX + 1)))));
        Map<String, Object> extra = entry(null, true, "");
        extra.put("more", 1);
        assertEquals(400, status(() -> store.put("p", "a", "0", extra)));
        Map<String, Object> missing = entry(null, true, "");
        missing.remove("comment");
        assertEquals(400, status(() -> store.put("p", "a", "0", missing)));
        assertEquals(400, status(() -> store.put("p", "a", "0", null)));
        assertFalse(Files.exists(dir.resolve("review").resolve("p")));
    }
}
