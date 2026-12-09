package com.bentzn.flashcards;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

/**
 * Course files in the courses directory, read through a {@link JsonFileCache}: listed on every request, cached until
 * a file changes, an invalid file logged and left out. The list is ordered by the position of each course's group in
 * flashcards.group-order, then by id.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
@Component
public class CourseStore {

    private final JsonFileCache cache;
    private final List<String> lstGroupOrder;


    /**
     * @param dirCoursesProp the course directory
     * @param groupOrderProp group names, comma separated; groups not named follow
     * @param mapper the JSON mapper
     */
    public CourseStore(@Value("${flashcards.courses-dir}") String dirCoursesProp,
            @Value("${flashcards.group-order:}") String groupOrderProp, JsonMapper mapper) {
        this.cache = new JsonFileCache(Path.of(dirCoursesProp).toAbsolutePath().normalize(), "Course", mapper,
                CourseValidator::validate);
        this.lstGroupOrder = parseGroupOrder(groupOrderProp);
    }


    /**
     * @return valid courses, ordered by the position of their group in the group order, then by id; groups
     *         not in the group order, and courses without a group, come last
     */
    public List<CourseInfo> list() {
        List<CourseInfo> lstInfos = new ArrayList<>();
        for (String id : cache.ids()) {
            Map<String, Object> course = cache.get(id);
            if (course != null)
                lstInfos.add(toInfo(id, course));
        }
        // List.sort is stable, so the id order holds within a rank
        lstInfos.sort(Comparator.comparingInt(this::rankOf));
        return lstInfos;
    }


    /**
     * @param id file name without ".json"
     * @return the course, empty if unknown or invalid
     */
    public Optional<Map<String, Object>> get(String id) {
        return Optional.ofNullable(cache.get(id));
    }


    private static CourseInfo toInfo(String id, Map<String, Object> course) {
        Map<?, ?> mapCourse = (Map<?, ?>) course.get("course");
        List<?> lstCards = (List<?>) course.get("cards");
        return new CourseInfo(id, (String) mapCourse.get("title"), (String) mapCourse.get("group"),
                (String) mapCourse.get("trainingId"), lstCards.size());
    }


    private int rankOf(CourseInfo info) {
        int idx = info.group() == null ? -1 : lstGroupOrder.indexOf(info.group());
        return idx < 0 ? lstGroupOrder.size() : idx;
    }


    /**
     * @param groupOrderProp group names, comma separated, null or empty for none
     * @return the trimmed, non-empty names in order
     */
    static List<String> parseGroupOrder(String groupOrderProp) {
        if (groupOrderProp == null)
            return List.of();
        List<String> lst = new ArrayList<>();
        for (String group : groupOrderProp.split(",")) {
            String groupTrimmed = group.trim();
            if (!groupTrimmed.isEmpty())
                lst.add(groupTrimmed);
        }
        return List.copyOf(lst);
    }
}
