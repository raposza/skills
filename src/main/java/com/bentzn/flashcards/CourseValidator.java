package com.bentzn.flashcards;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Validates a parsed course file (schemaVersion 1) as described in docs/flashcard-course-schema.md.
 * Works on the untyped tree produced by Jackson (Map, List, String, Boolean, Integer/Long), so it has
 * no dependency on the JSON library.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
public final class CourseValidator {

    public static final int SCHEMA_VERSION = 1;

    private static final Set<String> SET_KEYS_ROOT = Set.of("schemaVersion", "course", "cards");
    private static final Set<String> SET_KEYS_COURSE = Set.of("group", "title", "trainingId");
    private static final Set<String> SET_KEYS_CARD = Set.of("id", "prompt", "choices", "show", "explanation", "source",
            "curriculum_course", "reference");
    private static final Set<String> SET_KEYS_CHOICE = Set.of("text", "correct", "explanation");
    private static final Set<String> SET_KEYS_REFERENCE = Set.of("title", "url");


    private CourseValidator() {
    }


    /**
     * @param root parsed JSON document
     * @return list of errors, empty if the course is valid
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

        Object course = mapRoot.get("course");
        if (course instanceof Map<?, ?> mapCourse) {
            checkKeys(mapCourse, SET_KEYS_COURSE, "course", lstErrors);
            checkText(mapCourse, "title", true, "course", lstErrors);
            checkText(mapCourse, "group", false, "course", lstErrors);
            checkText(mapCourse, "trainingId", false, "course", lstErrors);
        }
        else {
            lstErrors.add("course: required object");
        }

        Object cards = mapRoot.get("cards");
        if (!(cards instanceof List<?> lstCards) || lstCards.isEmpty()) {
            lstErrors.add("cards: required non-empty array");
            return lstErrors;
        }
        Set<String> setIds = new HashSet<>();
        for (int i = 0; i < lstCards.size(); i++) {
            validateCard(lstCards.get(i), "cards[" + i + "]", setIds, lstErrors);
        }
        return lstErrors;
    }


    private static void validateCard(Object card, String path, Set<String> setIds, List<String> lstErrors) {
        if (!(card instanceof Map<?, ?> mapCard)) {
            lstErrors.add(path + ": must be an object");
            return;
        }
        checkKeys(mapCard, SET_KEYS_CARD, path, lstErrors);

        Object id = mapCard.get("id");
        if (!(id instanceof String strId) || strId.isEmpty() || !strId.matches("\\S+"))
            lstErrors.add(path + ".id: required non-empty string without whitespace");
        else if (!setIds.add(strId))
            lstErrors.add(path + ".id: duplicate id '" + strId + "'");

        checkText(mapCard, "prompt", true, path, lstErrors);
        checkText(mapCard, "explanation", false, path, lstErrors);

        Object choices = mapCard.get("choices");
        int cntChoices = 0;
        if (!(choices instanceof List<?> lstChoices) || lstChoices.size() < 2) {
            lstErrors.add(path + ".choices: required array with at least 2 entries");
        }
        else {
            cntChoices = lstChoices.size();
            int cntCorrect = 0;
            Set<String> setTexts = new HashSet<>();
            for (int i = 0; i < lstChoices.size(); i++) {
                String pathChoice = path + ".choices[" + i + "]";
                if (!(lstChoices.get(i) instanceof Map<?, ?> mapChoice)) {
                    lstErrors.add(pathChoice + ": must be an object");
                    continue;
                }
                checkKeys(mapChoice, SET_KEYS_CHOICE, pathChoice, lstErrors);
                if (checkText(mapChoice, "text", true, pathChoice, lstErrors)) {
                    String text = (String) mapChoice.get("text");
                    if (!text.equals(text.strip()))
                        lstErrors.add(pathChoice + ".text: leading or trailing whitespace");
                    if (!setTexts.add(text))
                        lstErrors.add(pathChoice + ".text: duplicate text '" + text + "'");
                }
                checkText(mapChoice, "explanation", false, pathChoice, lstErrors);
                Object correct = mapChoice.get("correct");
                if (!(correct instanceof Boolean flagCorrect))
                    lstErrors.add(pathChoice + ".correct: required boolean");
                else if (flagCorrect)
                    cntCorrect++;
            }
            if (cntCorrect != 1)
                lstErrors.add(path + ".choices: exactly one choice must be correct, found " + cntCorrect);
        }

        if (mapCard.containsKey("show")) {
            Object show = mapCard.get("show");
            if (!isInteger(show) || ((Number) show).longValue() < 2)
                lstErrors.add(path + ".show: must be an integer >= 2");
            else if (cntChoices > 0 && ((Number) show).longValue() > cntChoices)
                lstErrors.add(path + ".show: " + show + " exceeds number of choices " + cntChoices);
        }

        if (mapCard.containsKey("source") && !(mapCard.get("source") instanceof Map))
            lstErrors.add(path + ".source: must be an object");

        if (mapCard.containsKey("curriculum_course")) {
            Object curriculumCourse = mapCard.get("curriculum_course");
            if (curriculumCourse != null
                    && (!(curriculumCourse instanceof String strCourse) || !strCourse.matches("\\S+")))
                lstErrors.add(path + ".curriculum_course: must be null or a non-empty string without whitespace");
        }

        if (mapCard.containsKey("reference"))
            validateReference(mapCard.get("reference"), path + ".reference", lstErrors);
    }


    private static void validateReference(Object reference, String path, List<String> lstErrors) {
        if (!(reference instanceof Map<?, ?> mapReference)) {
            lstErrors.add(path + ": must be an object");
            return;
        }
        checkKeys(mapReference, SET_KEYS_REFERENCE, path, lstErrors);
        checkText(mapReference, "title", true, path, lstErrors);
        if (checkText(mapReference, "url", true, path, lstErrors)) {
            String url = (String) mapReference.get("url");
            if (!url.matches("https://\\S+"))
                lstErrors.add(path + ".url: must be an https:// URL without whitespace");
        }
    }


    /**
     * Checks an optional or required non-empty string with paired backticks.
     *
     * @return true if the field is present and a valid string
     */
    private static boolean checkText(Map<?, ?> map, String key, boolean required, String path, List<String> lstErrors) {
        if (!map.containsKey(key)) {
            if (required)
                lstErrors.add(path + "." + key + ": required");
            return false;
        }
        Object value = map.get(key);
        if (!(value instanceof String text) || text.isEmpty()) {
            lstErrors.add(path + "." + key + ": must be a non-empty string");
            return false;
        }
        if (text.split("```", -1).length % 2 == 0) {
            lstErrors.add(path + "." + key + ": unpaired code fence");
            return false;
        }
        if (text.chars().filter(c -> c == '`').count() % 2 != 0) {
            lstErrors.add(path + "." + key + ": unpaired backtick");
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
