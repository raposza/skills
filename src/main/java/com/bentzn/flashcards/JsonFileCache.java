package com.bentzn.flashcards;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The JSON files of one kind in one directory, each validated before it is used. The directory is listed on every
 * call, so files can be added, changed and removed while the service runs. A parsed file is cached until its
 * modification time or size changes. An invalid file is logged once per change and left out. Subdirectories are not
 * read.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
final class JsonFileCache {

    /** a file id: the file name without ".json"; no path separator, no leading dot */
    static final Pattern PATTERN_ID = Pattern.compile("[A-Za-z0-9_-][A-Za-z0-9._-]*");

    private static final Logger LOG = LoggerFactory.getLogger(JsonFileCache.class);
    private static final String EXT_JSON = ".json";

    private final Path dir;
    private final String kind;
    private final JsonMapper mapper;
    private final Function<Object, List<String>> validator;
    private final Map<String, Entry> mapCache = new ConcurrentHashMap<>();


    /**
     * Parsed state of one file.
     *
     * @param timeModified modification time when parsed
     * @param size file size when parsed
     * @param root parsed document, null if invalid
     */
    private record Entry(FileTime timeModified, long size, Map<String, Object> root) {
    }


    /**
     * @param dir the directory, absolute and normalized
     * @param kind what the files are, for the log: "Course" logs "Course file x.json loaded"
     * @param mapper the JSON mapper
     * @param validator parsed document -> errors, empty when valid
     */
    JsonFileCache(Path dir, String kind, JsonMapper mapper, Function<Object, List<String>> validator) {
        this.dir = dir;
        this.kind = kind;
        this.mapper = mapper;
        this.validator = validator;
        if (Files.isDirectory(dir))
            LOG.info("{} directory: {}", kind, dir);
        else
            LOG.warn("{} directory does not exist: {}", kind, dir);
    }


    Path dir() {
        return dir;
    }


    /**
     * @return the ids of the regular *.json files in the directory, sorted; valid or not
     */
    List<String> ids() {
        List<String> lstIds = new ArrayList<>();
        if (Files.isDirectory(dir)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*" + EXT_JSON)) {
                for (Path file : stream) {
                    String id = idOf(file);
                    if (PATTERN_ID.matcher(id).matches() && Files.isRegularFile(file))
                        lstIds.add(id);
                }
            }
            catch (IOException e) {
                LOG.error("Cannot list {}", dir, e);
            }
        }
        lstIds.sort(null);
        mapCache.keySet().retainAll(new HashSet<>(lstIds));
        return lstIds;
    }


    /**
     * @param id file name without ".json"
     * @return the parsed document, null if the id is malformed, the file is absent or it is invalid
     */
    Map<String, Object> get(String id) {
        if (id == null || !PATTERN_ID.matcher(id).matches())
            return null;
        Path file = dir.resolve(id + EXT_JSON);
        BasicFileAttributes attrs;
        try {
            attrs = Files.readAttributes(file, BasicFileAttributes.class);
        }
        catch (IOException e) {
            mapCache.remove(id);
            return null;
        }
        if (!attrs.isRegularFile())
            return null;

        Entry entry = mapCache.get(id);
        if (entry != null && entry.timeModified().equals(attrs.lastModifiedTime()) && entry.size() == attrs.size())
            return entry.root();

        Map<String, Object> root = parse(file);
        mapCache.put(id, new Entry(attrs.lastModifiedTime(), attrs.size(), root));
        return root;
    }


    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(Path file) {
        Object root;
        try {
            root = mapper.readValue(Files.readAllBytes(file), Object.class);
        }
        catch (IOException | JacksonException e) {
            LOG.warn("{} file {} not loaded: {}", kind, file.getFileName(), e.getMessage());
            return null;
        }
        List<String> lstErrors = validator.apply(root);
        if (!lstErrors.isEmpty()) {
            LOG.warn("{} file {} not loaded, {} error(s):\n  {}", kind, file.getFileName(), lstErrors.size(),
                    String.join("\n  ", lstErrors));
            return null;
        }
        LOG.info("{} file {} loaded", kind, file.getFileName());
        return (Map<String, Object>) root;
    }


    private static String idOf(Path file) {
        String name = file.getFileName().toString();
        return name.substring(0, name.length() - EXT_JSON.length());
    }
}
