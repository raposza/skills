package com.bentzn.flashcards;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Course files in the courses directory. The directory is listed on every request, so files can be
 * added, changed and removed while the service runs. A parsed file is cached until its modification
 * time or size changes. Invalid files are logged once per change and left out. The list is ordered by
 * the position of each course's group in flashcards.group-order, then by id.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
@Component
public class CourseStore {

    private static final Logger LOG = LoggerFactory.getLogger(CourseStore.class);
    private static final String EXT_JSON = ".json";
    private static final Pattern PATTERN_ID = Pattern.compile("[A-Za-z0-9_-][A-Za-z0-9._-]*");

    private final Path dirCourses;
    private final JsonMapper mapper;
    private final List<String> lstGroupOrder;
    private final Map<String, Entry> mapCache = new ConcurrentHashMap<>();


    /**
     * Parsed state of one file.
     *
     * @param timeModified modification time when parsed
     * @param size file size when parsed
     * @param course parsed course, null if invalid
     */
    private record Entry(FileTime timeModified, long size, Map<String, Object> course) {
    }


    /**
     * @param dirCoursesProp the course directory
     * @param groupOrderProp group names, comma separated; groups not named follow
     * @param mapper the JSON mapper
     */
    public CourseStore(@Value("${flashcards.courses-dir}") String dirCoursesProp,
            @Value("${flashcards.group-order:}") String groupOrderProp, JsonMapper mapper) {
        this.dirCourses = Path.of(dirCoursesProp).toAbsolutePath().normalize();
        this.mapper = mapper;
        this.lstGroupOrder = parseGroupOrder(groupOrderProp);
        if (Files.isDirectory(dirCourses))
            LOG.info("Courses directory: {}", dirCourses);
        else
            LOG.warn("Courses directory does not exist: {}", dirCourses);
    }


    /**
     * @return valid courses, ordered by the position of their group in the group order, then by id; groups
     *         not in the group order, and courses without a group, come last
     */
    public List<CourseInfo> list() {
        List<String> lstIds = new ArrayList<>();
        if (Files.isDirectory(dirCourses)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dirCourses, "*" + EXT_JSON)) {
                for (Path file : stream) {
                    String id = idOf(file);
                    if (PATTERN_ID.matcher(id).matches() && Files.isRegularFile(file))
                        lstIds.add(id);
                }
            }
            catch (IOException e) {
                LOG.error("Cannot list {}", dirCourses, e);
            }
        }
        lstIds.sort(null);

        Set<String> setIds = new HashSet<>(lstIds);
        mapCache.keySet().retainAll(setIds);

        List<CourseInfo> lstInfos = new ArrayList<>();
        for (String id : lstIds) {
            Map<String, Object> course = load(id);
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
        if (id == null || !PATTERN_ID.matcher(id).matches())
            return Optional.empty();
        return Optional.ofNullable(load(id));
    }


    private Map<String, Object> load(String id) {
        Path file = dirCourses.resolve(id + EXT_JSON);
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
            return entry.course();

        Map<String, Object> course = parse(file);
        mapCache.put(id, new Entry(attrs.lastModifiedTime(), attrs.size(), course));
        return course;
    }


    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(Path file) {
        Object root;
        try {
            root = mapper.readValue(Files.readAllBytes(file), Object.class);
        }
        catch (IOException | JacksonException e) {
            LOG.warn("Course file {} not loaded: {}", file.getFileName(), e.getMessage());
            return null;
        }
        List<String> lstErrors = CourseValidator.validate(root);
        if (!lstErrors.isEmpty()) {
            LOG.warn("Course file {} not loaded, {} error(s):\n  {}", file.getFileName(), lstErrors.size(),
                    String.join("\n  ", lstErrors));
            return null;
        }
        LOG.info("Course file {} loaded", file.getFileName());
        return (Map<String, Object>) root;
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


    private static String idOf(Path file) {
        String name = file.getFileName().toString();
        return name.substring(0, name.length() - EXT_JSON.length());
    }
}
