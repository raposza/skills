package com.bentzn.flashcards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import jakarta.servlet.http.Cookie;
import tools.jackson.databind.json.JsonMapper;

/**
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
class StatsControllerTest {

    private static final JsonMapper MAPPER = new JsonMapper();
    private static final String ID = "0f8fad5b-d9cb-469f-a165-70867728950e";


    private static StatsController controller(Path dir, String dirStats) throws IOException {
        Path fileGeo = dir.resolve("geo.csv");
        Files.writeString(fileGeo, "85.240.0.0,85.247.255.255,PT\n8.8.8.0,8.8.8.255,US\n", StandardCharsets.UTF_8);
        StatsStore store = new StatsStore(dirStats, 365, new PathStore("courses", "", MAPPER),
                new CourseStore("courses", "", MAPPER), MAPPER);
        return new StatsController(store, new GeoIp(fileGeo.toString()));
    }


    private static MockHttpServletRequest request(String addrRemote) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/stats/event");
        request.setRemoteAddr(addrRemote);
        request.addHeader(HttpHeaders.USER_AGENT, "Mozilla/5.0 (Linux; Android 14) Mobile");
        return request;
    }


    private static List<String> lines(Path dirStats) throws IOException {
        try (Stream<Path> stream = Files.list(dirStats)) {
            Path file = stream.findFirst().orElseThrow();
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        }
    }


    @Test
    void setsAnIdAndKeepsIt(@TempDir Path dir) throws IOException {
        Path dirStats = dir.resolve("stats");
        StatsController controller = controller(dir, dirStats.toString());

        MockHttpServletRequest request = request("127.0.0.1");
        request.addHeader("X-Real-IP", "85.240.1.1");
        request.addHeader("X-Forwarded-Proto", "https");
        ResponseEntity<Void> res = controller.event(Map.of("route", "/"), request);
        assertEquals(204, res.getStatusCode().value());
        String cookie = res.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertTrue(cookie.startsWith(StatsController.COOKIE_LEARNER + "="));
        assertTrue(cookie.contains("HttpOnly"));
        assertTrue(cookie.contains("Secure"));
        assertTrue(cookie.contains("SameSite=Lax"));
        String id = cookie.substring(cookie.indexOf('=') + 1, cookie.indexOf(';'));

        MockHttpServletRequest requestAgain = request("127.0.0.1");
        requestAgain.setCookies(new Cookie(StatsController.COOKIE_LEARNER, id));
        controller.event(Map.of("route", "/flashcards"), requestAgain);

        List<String> lstLines = lines(dirStats);
        assertEquals(2, lstLines.size());
        Map<?, ?> first = MAPPER.readValue(lstLines.get(0), Map.class);
        Map<?, ?> second = MAPPER.readValue(lstLines.get(1), Map.class);
        assertEquals(id, first.get("id"));
        assertEquals(id, second.get("id"));
        assertEquals("PT", first.get("cc"));
        assertEquals(true, first.get("m"));
        assertFalse(lstLines.get(0).contains("85.240.1.1"));
    }


    @Test
    void trustsXRealIpFromLoopbackOnly() {
        MockHttpServletRequest request = request("8.8.8.8");
        request.addHeader("X-Real-IP", "85.240.1.1");
        assertEquals("8.8.8.8", StatsController.addressOf(request));
        MockHttpServletRequest requestLocal = request("::1");
        requestLocal.addHeader("X-Real-IP", "85.240.1.1");
        assertEquals("85.240.1.1", StatsController.addressOf(requestLocal));
    }


    @Test
    void anIdThatIsNoIdIsReplaced() {
        MockHttpServletRequest request = request("127.0.0.1");
        request.setCookies(new Cookie(StatsController.COOKIE_LEARNER, "../../etc"));
        assertNotEquals("../../etc", StatsController.learnerOf(request));
        MockHttpServletRequest requestGood = request("127.0.0.1");
        requestGood.setCookies(new Cookie(StatsController.COOKIE_LEARNER, ID));
        assertEquals(ID, StatsController.learnerOf(requestGood));
    }


    @Test
    void aBotIsNotRecorded(@TempDir Path dir) throws IOException {
        Path dirStats = dir.resolve("stats");
        StatsController controller = controller(dir, dirStats.toString());
        MockHttpServletRequest request = request("127.0.0.1");
        request.removeHeader(HttpHeaders.USER_AGENT);
        request.addHeader(HttpHeaders.USER_AGENT, "Googlebot/2.1");
        ResponseEntity<Void> res = controller.event(Map.of("route", "/"), request);
        assertEquals(204, res.getStatusCode().value());
        assertNull(res.getHeaders().getFirst(HttpHeaders.SET_COOKIE));
        assertFalse(Files.exists(dirStats));
    }


    @Test
    void refusesWhatIsNoEventAndAnswers404WhenOff(@TempDir Path dir) throws IOException {
        StatsController controller = controller(dir, dir.resolve("stats").toString());
        MockHttpServletRequest request = request("127.0.0.1");
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> controller.event(Map.of("route", "/p/no_such_path"), request)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> controller.event(Map.of("route", "/", "more", 1), request)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> controller.event(null, request)).getStatusCode().value());

        StatsController controllerOff = controller(dir, "");
        assertEquals(404, assertThrows(ResponseStatusException.class,
                () -> controllerOff.event(Map.of("route", "/"), request)).getStatusCode().value());
        assertEquals(302, controllerOff.page().getStatusCode().value());
        assertEquals(StatsController.PAGE_REPORT, controllerOff.page().getHeaders().getFirst(HttpHeaders.LOCATION));
    }
}
