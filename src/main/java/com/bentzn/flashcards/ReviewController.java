package com.bentzn.flashcards;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The audio check API, for the shadow page of a lesson; offered only where flashcards.review-dir is set, else every
 * call is 404 (see {@link ReviewStore}).
 * <ul>
 * <li>GET /api/review/{path}/{lesson} - the lesson's check: the entry of every block checked</li>
 * <li>PUT /api/review/{path}/{lesson}/{block} - stores the entry of one block: { "recording", "ok", "comment" }; an
 * entry that is not OK and has no comment is removed</li>
 * </ul>
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
@RestController
@RequestMapping("/api/review")
public class ReviewController {

    private final ReviewStore store;


    public ReviewController(ReviewStore store) {
        this.store = store;
    }


    @GetMapping("/{path}/{lesson}")
    public Map<String, Object> get(@PathVariable("path") String idPath, @PathVariable("lesson") String idLesson) {
        return store.get(idPath, idLesson);
    }


    @PutMapping("/{path}/{lesson}/{block}")
    public Map<String, Object> put(@PathVariable("path") String idPath, @PathVariable("lesson") String idLesson,
            @PathVariable("block") String block, @RequestBody Map<String, Object> body) {
        return store.put(idPath, idLesson, block, body);
    }
}
