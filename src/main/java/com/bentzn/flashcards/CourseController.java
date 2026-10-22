package com.bentzn.flashcards;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Course API.
 * <ul>
 * <li>GET /api/courses - list of valid courses</li>
 * <li>GET /api/courses/{id} - one course file as stored (schemaVersion 1)</li>
 * </ul>
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
@RestController
@RequestMapping("/api/courses")
public class CourseController {

    private final CourseStore store;


    public CourseController(CourseStore store) {
        this.store = store;
    }


    @GetMapping
    public List<CourseInfo> list() {
        return store.list();
    }


    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable("id") String id) {
        return store.get(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown course: " + id));
    }
}
