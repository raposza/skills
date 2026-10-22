package com.bentzn.flashcards;

/**
 * One entry in the course list.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 *
 * @param id file name without ".json"
 * @param title course.title
 * @param group course.group, null if absent
 * @param trainingId course.trainingId, null if absent
 * @param cntCards number of cards
 */
public record CourseInfo(String id, String title, String group, String trainingId, int cntCards) {
}
