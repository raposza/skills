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
 * Learning path API.
 * <ul>
 * <li>GET /api/paths - list of valid learning paths</li>
 * <li>GET /api/paths/{id} - one learning path file as stored (schemaVersion 1)</li>
 * </ul>
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
@RestController
@RequestMapping("/api/paths")
public class PathController {

    private final PathStore store;


    public PathController(PathStore store) {
        this.store = store;
    }


    @GetMapping
    public List<PathInfo> list() {
        return store.list();
    }


    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable("id") String id) {
        return store.get(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "Unknown learning path: " + id));
    }
}
