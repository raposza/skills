package com.bentzn.flashcards;

/**
 * One entry in the list of learning paths.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 *
 * @param id file name without ".json"
 * @param title path.title
 * @param summary path.summary
 * @param qualification path.qualification, null if absent
 * @param flashcards path.flashcards, the id of the path's flashcard course, null if absent
 * @param cntLessons number of lessons
 * @param minutes the lessons' minutes, summed
 */
public record PathInfo(String id, String title, String summary, String qualification, String flashcards, int cntLessons,
        long minutes) {
}
