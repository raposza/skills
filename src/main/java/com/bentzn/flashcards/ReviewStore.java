package com.bentzn.flashcards;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The audio check of the lessons: for each block of a lesson, whether the owner found it OK and his comment, as made on
 * the shadow page of the lesson, kept so that the check can be interrupted and resumed. One file per lesson,
 * {@code <review directory>/<path id>/<lesson id>.json}:
 *
 * <pre>
 * { "schemaVersion": 1, "path": ..., "lesson": ...,
 *   "blocks": { &lt;block index&gt;: { "recording": ..., "ok": ..., "comment": ..., "updated": ... } } }
 * </pre>
 *
 * recording names the recording the entry was made on, null for a block without one; updated is the UTC time of the
 * last change. An entry that is not OK and has no comment is removed. Only a block of a lesson of a valid learning
 * path has an entry. The directory is flashcards.review-dir; empty, the audio check is not offered and every call is
 * 404. A file is written whole and put in place by a move.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
@Component
public class ReviewStore {

    static final int SCHEMA_VERSION = 1;
    static final int LEN_COMMENT_MAX = 20000;
    static final Pattern PATTERN_RECORDING = Pattern.compile("[0-9a-f]{64}\\.mp3");
    static final Pattern PATTERN_BLOCK = Pattern.compile("0|[1-9][0-9]{0,3}");

    private static final Logger LOG = LoggerFactory.getLogger(ReviewStore.class);
    private static final Set<String> SET_KEYS_ENTRY = Set.of("recording", "ok", "comment");
    private static final String EXT_JSON = ".json";
    private static final String EXT_TMP = ".tmp";
    private static final String KEY_BLOCKS = "blocks";

    private final Path dir;
    private final PathStore paths;
    private final JsonMapper mapper;


    /**
     * @param dirReviewProp the review directory; empty when the audio check is not offered
     * @param paths the learning paths
     * @param mapper the JSON mapper
     */
    public ReviewStore(@Value("${flashcards.review-dir:}") String dirReviewProp, PathStore paths, JsonMapper mapper) {
        this.dir = dirReviewProp == null || dirReviewProp.isBlank() ? null
                : Path.of(dirReviewProp).toAbsolutePath().normalize();
        this.paths = paths;
        this.mapper = mapper;
        if (dir != null)
            LOG.info("Review directory: {}", dir);
    }


    /**
     * @return the lesson's check: every entry stored, by block index; none stored, an empty set of blocks
     */
    public synchronized Map<String, Object> get(String idPath, String idLesson) {
        bodyOf(idPath, idLesson);
        return read(idPath, idLesson);
    }


    /**
     * Stores the entry of one block, or removes it when it is not OK and has no comment.
     *
     * @param block the block index, as in the address
     * @param body { "recording", "ok", "comment" }, nothing else
     * @return the entry as stored, with updated; empty when it was removed
     */
    public synchronized Map<String, Object> put(String idPath, String idLesson, String block, Map<String, Object> body) {
        List<?> lstBody = bodyOf(idPath, idLesson);
        if (block == null || !PATTERN_BLOCK.matcher(block).matches() || Integer.parseInt(block) >= lstBody.size())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown block: " + block);
        Map<String, Object> entry = entryOf(body);

        Map<String, Object> doc = read(idPath, idLesson);
        Map<String, Object> mapBlocks = new TreeMap<>(Comparator.comparingInt(Integer::parseInt));
        mapBlocks.putAll(blocksOf(doc));
        boolean isEmpty = !((Boolean) entry.get("ok")) && ((String) entry.get("comment")).isEmpty();
        if (isEmpty) {
            mapBlocks.remove(block);
        }
        else {
            entry.put("updated", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
            mapBlocks.put(block, entry);
        }
        doc.put(KEY_BLOCKS, mapBlocks);
        write(idPath, idLesson, doc);
        return isEmpty ? Map.of() : entry;
    }


    /**
     * @return the body of the lesson; 404 when the check is not offered or the path or the lesson is unknown
     */
    private List<?> bodyOf(String idPath, String idLesson) {
        if (dir == null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "The audio check is not offered here");
        Map<String, Object> root = paths.get(idPath).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown learning path: " + idPath));
        for (Object lesson : (List<?>) root.get("lessons")) {
            Map<?, ?> mapLesson = (Map<?, ?>) lesson;
            if (mapLesson.get("id").equals(idLesson))
                return (List<?>) mapLesson.get("body");
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown lesson: " + idLesson);
    }


    /**
     * @return the entry as it is stored: recording, ok, comment; 400 when the body is anything else
     */
    private static Map<String, Object> entryOf(Map<String, Object> body) {
        if (body == null || !body.keySet().equals(SET_KEYS_ENTRY))
            throw badRequest("The body must hold exactly " + SET_KEYS_ENTRY);
        Object recording = body.get("recording");
        if (recording != null && !(recording instanceof String name && PATTERN_RECORDING.matcher(name).matches()))
            throw badRequest("recording: null or the name of a recording");
        if (!(body.get("ok") instanceof Boolean))
            throw badRequest("ok: true or false");
        if (!(body.get("comment") instanceof String comment) || comment.length() > LEN_COMMENT_MAX)
            throw badRequest("comment: a string of at most " + LEN_COMMENT_MAX + " characters");
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("recording", recording);
        entry.put("ok", body.get("ok"));
        entry.put("comment", body.get("comment"));
        return entry;
    }


    private static ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }


    @SuppressWarnings("unchecked")
    private static Map<String, Object> blocksOf(Map<String, Object> doc) {
        return (Map<String, Object>) doc.get(KEY_BLOCKS);
    }


    private Path fileOf(String idPath, String idLesson) {
        return dir.resolve(idPath).resolve(idLesson + EXT_JSON);
    }


    /**
     * @return the stored check of the lesson, or a new one; 500 when the file cannot be read, which is then left as it
     *         is
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> read(String idPath, String idLesson) {
        Path file = fileOf(idPath, idLesson);
        if (Files.isRegularFile(file)) {
            Object root;
            try {
                root = mapper.readValue(Files.readAllBytes(file), Object.class);
            }
            catch (IOException | JacksonException e) {
                LOG.error("Review file {} cannot be read: {}", file, e.getMessage());
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "The stored check cannot be read");
            }
            if (root instanceof Map<?, ?> mapRoot && mapRoot.get(KEY_BLOCKS) instanceof Map<?, ?>)
                return new LinkedHashMap<>((Map<String, Object>) mapRoot);
            LOG.error("Review file {} is not a check of a lesson", file);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "The stored check cannot be read");
        }
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("schemaVersion", SCHEMA_VERSION);
        doc.put("path", idPath);
        doc.put("lesson", idLesson);
        doc.put(KEY_BLOCKS, new LinkedHashMap<String, Object>());
        return doc;
    }


    /**
     * Writes the check of the lesson to a file of its own beside the lesson's file, then moves it in place.
     */
    private void write(String idPath, String idLesson, Map<String, Object> doc) {
        Path file = fileOf(idPath, idLesson);
        Path fileTmp = null;
        try {
            Files.createDirectories(file.getParent());
            fileTmp = Files.createTempFile(file.getParent(), "." + idLesson, EXT_TMP);
            Files.write(fileTmp, mapper.writeValueAsBytes(doc));
            try {
                Files.move(fileTmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            catch (AtomicMoveNotSupportedException e) {
                Files.move(fileTmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        catch (IOException | JacksonException e) {
            LOG.error("Review file {} cannot be written: {}", file, e.getMessage());
            if (fileTmp != null) {
                try {
                    Files.deleteIfExists(fileTmp);
                }
                catch (IOException eDelete) {
                    LOG.error("Cannot delete {}", fileTmp, eDelete);
                }
            }
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "The check cannot be stored");
        }
    }
}
