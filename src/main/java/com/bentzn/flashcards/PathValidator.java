package com.bentzn.flashcards;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Validates a parsed learning path file (schemaVersion 1) as described in docs/learning-path-schema.md. Works on the
 * untyped tree produced by Jackson (Map, List, String, Boolean, Integer/Long).
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
public final class PathValidator {

    public static final int SCHEMA_VERSION = 1;

    private static final Set<String> SET_KEYS_ROOT = Set.of("schemaVersion", "path", "lessons");
    private static final Set<String> SET_KEYS_PATH = Set.of("title", "qualification", "summary", "flashcards");
    private static final Set<String> SET_KEYS_LESSON = Set.of("id", "title", "minutes", "objectives", "units", "body");
    private static final List<String> LST_BLOCKS = List.of("h", "p", "ul");

    private static final String PATTERN_LESSON = "[a-z0-9][a-z0-9-]*";
    private static final String PATTERN_QUALIFICATION = "Q-[A-Z0-9][A-Z0-9-]*";
    private static final String PATTERN_OBJECTIVE = "OBJ-[A-Z][0-9]{2}(\\.[0-9]{2})?";
    private static final String PATTERN_UNIT = "KU-[A-Z][0-9]{2}\\.[0-9]{3}";
    private static final String PATTERN_COURSE = JsonFileCache.PATTERN_ID.pattern();
    private static final String FENCE = "```";


    private PathValidator() {
    }


    /**
     * @param root parsed JSON document
     * @return list of errors, empty if the learning path is valid
     */
    public static List<String> validate(Object root) {
        List<String> lstErrors = new ArrayList<>();
        if (!(root instanceof Map<?, ?> mapRoot)) {
            lstErrors.add("$: must be an object");
            return lstErrors;
        }
        checkKeys(mapRoot, SET_KEYS_ROOT, "$", lstErrors);

        Object versionSchema = mapRoot.get("schemaVersion");
        if (!isInteger(versionSchema) || ((Number) versionSchema).longValue() != SCHEMA_VERSION)
            lstErrors.add("schemaVersion: must be " + SCHEMA_VERSION);

        if (mapRoot.get("path") instanceof Map<?, ?> mapPath) {
            checkKeys(mapPath, SET_KEYS_PATH, "path", lstErrors);
            checkText(mapPath, "title", true, true, "path", lstErrors);
            checkText(mapPath, "summary", true, true, "path", lstErrors);
            if (mapPath.containsKey("qualification") && !(mapPath.get("qualification") instanceof String qualification
                    && qualification.matches(PATTERN_QUALIFICATION)))
                lstErrors.add("path.qualification: must be a string matching " + PATTERN_QUALIFICATION);
            if (mapPath.containsKey("flashcards") && !(mapPath.get("flashcards") instanceof String flashcards
                    && flashcards.matches(PATTERN_COURSE)))
                lstErrors.add("path.flashcards: must be a course id matching " + PATTERN_COURSE);
        }
        else {
            lstErrors.add("path: required object");
        }

        if (!(mapRoot.get("lessons") instanceof List<?> lstLessons) || lstLessons.isEmpty()) {
            lstErrors.add("lessons: required non-empty array");
            return lstErrors;
        }
        Set<String> setIds = new HashSet<>();
        for (int i = 0; i < lstLessons.size(); i++) {
            validateLesson(lstLessons.get(i), "lessons[" + i + "]", setIds, lstErrors);
        }
        return lstErrors;
    }


    private static void validateLesson(Object lesson, String path, Set<String> setIds, List<String> lstErrors) {
        if (!(lesson instanceof Map<?, ?> mapLesson)) {
            lstErrors.add(path + ": must be an object");
            return;
        }
        checkKeys(mapLesson, SET_KEYS_LESSON, path, lstErrors);

        Object id = mapLesson.get("id");
        if (!(id instanceof String strId) || !strId.matches(PATTERN_LESSON))
            lstErrors.add(path + ".id: required string matching " + PATTERN_LESSON);
        else if (!setIds.add(strId))
            lstErrors.add(path + ".id: duplicate id '" + strId + "'");

        checkText(mapLesson, "title", true, false, path, lstErrors);

        Object minutes = mapLesson.get("minutes");
        if (!isInteger(minutes) || ((Number) minutes).longValue() <= 0)
            lstErrors.add(path + ".minutes: required integer > 0");

        checkIds(mapLesson, "objectives", PATTERN_OBJECTIVE, path, lstErrors);
        checkIds(mapLesson, "units", PATTERN_UNIT, path, lstErrors);

        if (!(mapLesson.get("body") instanceof List<?> lstBody) || lstBody.isEmpty()) {
            lstErrors.add(path + ".body: required non-empty array");
            return;
        }
        for (int i = 0; i < lstBody.size(); i++) {
            validateBlock(lstBody.get(i), path + ".body[" + i + "]", lstErrors);
        }
    }


    /**
     * A block is an object with exactly one key: h (a heading), p (a paragraph) or ul (a list of items).
     */
    private static void validateBlock(Object block, String path, List<String> lstErrors) {
        if (!(block instanceof Map<?, ?> mapBlock) || mapBlock.size() != 1
                || !LST_BLOCKS.contains(mapBlock.keySet().iterator().next())) {
            lstErrors.add(path + ": must be an object with exactly one of " + LST_BLOCKS);
            return;
        }
        if (mapBlock.containsKey("h")) {
            checkText(mapBlock, "h", true, false, path, lstErrors);
            return;
        }
        if (mapBlock.containsKey("p")) {
            checkText(mapBlock, "p", true, true, path, lstErrors);
            return;
        }
        if (!(mapBlock.get("ul") instanceof List<?> lstItems) || lstItems.isEmpty()) {
            lstErrors.add(path + ".ul: required non-empty array");
            return;
        }
        for (int i = 0; i < lstItems.size(); i++) {
            checkString(lstItems.get(i), false, path + ".ul[" + i + "]", lstErrors);
        }
    }


    /**
     * Checks an optional list of ids: non-empty, every entry a string matching the pattern, none twice.
     */
    private static void checkIds(Map<?, ?> map, String key, String pattern, String path, List<String> lstErrors) {
        if (!map.containsKey(key))
            return;
        if (!(map.get(key) instanceof List<?> lstIds) || lstIds.isEmpty()) {
            lstErrors.add(path + "." + key + ": must be a non-empty array");
            return;
        }
        Set<Object> setSeen = new HashSet<>();
        for (Object id : lstIds) {
            if (!(id instanceof String strId) || !strId.matches(pattern))
                lstErrors.add(path + "." + key + ": '" + id + "' does not match " + pattern);
            else if (!setSeen.add(strId))
                lstErrors.add(path + "." + key + ": duplicate '" + strId + "'");
        }
    }


    /**
     * Checks an optional or required string field.
     *
     * @return true if the field is present and valid
     */
    private static boolean checkText(Map<?, ?> map, String key, boolean required, boolean allowFences, String path,
            List<String> lstErrors) {
        if (!map.containsKey(key)) {
            if (required)
                lstErrors.add(path + "." + key + ": required");
            return false;
        }
        return checkString(map.get(key), allowFences, path + "." + key, lstErrors);
    }


    /**
     * Checks a string: non-empty, no leading or trailing whitespace, backticks in pairs, and code fences in pairs
     * where they are allowed and absent where they are not.
     *
     * @return true if the value is valid
     */
    private static boolean checkString(Object value, boolean allowFences, String path, List<String> lstErrors) {
        if (!(value instanceof String text) || text.isEmpty() || !text.equals(text.strip())) {
            lstErrors.add(path + ": must be a non-empty string without leading or trailing whitespace");
            return false;
        }
        if (text.contains(FENCE) && !allowFences) {
            lstErrors.add(path + ": code fence not allowed here");
            return false;
        }
        if (text.split(FENCE, -1).length % 2 == 0) {
            lstErrors.add(path + ": unpaired code fence");
            return false;
        }
        if (text.chars().filter(c -> c == '`').count() % 2 != 0) {
            lstErrors.add(path + ": unpaired backtick");
            return false;
        }
        return true;
    }


    private static void checkKeys(Map<?, ?> map, Set<String> setAllowed, String path, List<String> lstErrors) {
        for (Object key : map.keySet()) {
            if (!setAllowed.contains(key))
                lstErrors.add(path + ": unknown field '" + key + "'");
        }
    }


    private static boolean isInteger(Object value) {
        return value instanceof Integer || value instanceof Long;
    }
}
