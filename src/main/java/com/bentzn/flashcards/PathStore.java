package com.bentzn.flashcards;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

/**
 * Learning path files, read through a {@link JsonFileCache}: listed on every request, cached until a file changes, an
 * invalid file logged and left out. The directory is flashcards.lessons-dir, by default the directory lessons inside
 * the course directory, so that wherever the course directory goes the lessons go with it. The list is ordered by id.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
@Component
public class PathStore {

    static final String DIR_LESSONS_DEFAULT = "lessons";

    private final JsonFileCache cache;


    /**
     * @param dirCoursesProp the course directory
     * @param dirLessonsProp the learning path directory; empty for lessons/ inside the course directory
     * @param mapper the JSON mapper
     */
    public PathStore(@Value("${flashcards.courses-dir}") String dirCoursesProp,
            @Value("${flashcards.lessons-dir:}") String dirLessonsProp, JsonMapper mapper) {
        this.cache = new JsonFileCache(dirOf(dirCoursesProp, dirLessonsProp), "Learning path", mapper,
                PathValidator::validate);
    }


    /**
     * @return the learning path directory, absolute and normalized
     */
    static Path dirOf(String dirCoursesProp, String dirLessonsProp) {
        Path dir = dirLessonsProp == null || dirLessonsProp.isBlank()
                ? Path.of(dirCoursesProp).resolve(DIR_LESSONS_DEFAULT)
                : Path.of(dirLessonsProp);
        return dir.toAbsolutePath().normalize();
    }


    /**
     * @return the valid learning paths, ordered by id
     */
    public List<PathInfo> list() {
        List<PathInfo> lstInfos = new ArrayList<>();
        for (String id : cache.ids()) {
            Map<String, Object> root = cache.get(id);
            if (root != null)
                lstInfos.add(toInfo(id, root));
        }
        return lstInfos;
    }


    /**
     * @param id file name without ".json"
     * @return the learning path, empty if unknown or invalid
     */
    public Optional<Map<String, Object>> get(String id) {
        return Optional.ofNullable(cache.get(id));
    }


    private static PathInfo toInfo(String id, Map<String, Object> root) {
        Map<?, ?> mapPath = (Map<?, ?>) root.get("path");
        List<?> lstLessons = (List<?>) root.get("lessons");
        long minutes = 0;
        for (Object lesson : lstLessons) {
            minutes += ((Number) ((Map<?, ?>) lesson).get("minutes")).longValue();
        }
        return new PathInfo(id, (String) mapPath.get("title"), (String) mapPath.get("summary"),
                (String) mapPath.get("qualification"), (String) mapPath.get("flashcards"), lstLessons.size(), minutes);
    }
}
