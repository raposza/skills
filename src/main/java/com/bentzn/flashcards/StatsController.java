package com.bentzn.flashcards;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

/**
 * The usage statistics (see {@link StatsStore}); every call is 404 where flashcards.stats-dir is not set, but the
 * address of the report page.
 * <ul>
 * <li>POST /api/stats/event - { "route": the player's address without its '#' }: records that the learner opened
 * that page and answers 204. The learner is the random id in the cookie rs_learner, set here when the request has
 * none, for as long as the statistics are kept; it is HttpOnly. A browser whose user agent names a bot, crawler or
 * spider is not recorded. The country is looked up from the address nginx passes in X-Real-IP when the request comes
 * from loopback, else from the request's own address; the address is not kept.</li>
 * <li>GET /stats/report?from=&amp;to= - the report of the UTC days from .. to (yyyy-MM-dd), by default every day
 * kept. The deployment puts /stats/ behind a password.</li>
 * <li>GET /stats and /stats/ - to the report page, /stats/index.html</li>
 * </ul>
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
@RestController
public class StatsController {

    static final String COOKIE_LEARNER = "rs_learner";
    static final String PAGE_REPORT = "/stats/index.html";

    private static final Pattern PATTERN_LEARNER = Pattern
            .compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Pattern PATTERN_BOT = Pattern.compile("(?i)bot|crawl|spider|slurp|headless");
    private static final Pattern PATTERN_MOBILE = Pattern.compile("Mobi|Android|iPhone|iPad");
    private static final String KEY_ROUTE = "route";
    private static final String HEADER_REAL_IP = "X-Real-IP";
    private static final String HEADER_PROTO = "X-Forwarded-Proto";

    private final StatsStore store;
    private final GeoIp geoIp;


    public StatsController(StatsStore store, GeoIp geoIp) {
        this.store = store;
        this.geoIp = geoIp;
    }


    @PostMapping("/api/stats/event")
    public ResponseEntity<Void> event(@RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {
        if (!store.isOn())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Usage statistics are not recorded here");
        if (body == null || body.size() != 1 || !(body.get(KEY_ROUTE) instanceof String route))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The body must be { \"route\": <address> }");
        StatsStore.Event event = store.parse(route);
        if (event == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Not a page of the player: " + route);
        String agent = request.getHeader(HttpHeaders.USER_AGENT);
        if (agent != null && PATTERN_BOT.matcher(agent).find())
            return ResponseEntity.noContent().build();

        String idLearner = learnerOf(request);
        boolean isMobile = agent != null && PATTERN_MOBILE.matcher(agent).find();
        store.record(idLearner, event, geoIp.countryOf(addressOf(request)), isMobile);

        ResponseCookie cookie = ResponseCookie.from(COOKIE_LEARNER, idLearner)
                .maxAge(Duration.ofDays(store.days()))
                .path("/")
                .httpOnly(true)
                .sameSite("Lax")
                .secure(request.isSecure() || "https".equalsIgnoreCase(request.getHeader(HEADER_PROTO)))
                .build();
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie.toString()).build();
    }


    @GetMapping("/stats/report")
    public Map<String, Object> report(@RequestParam(name = "from", required = false) String fromProp,
            @RequestParam(name = "to", required = false) String toProp) {
        return store.report(fromProp, toProp);
    }


    @GetMapping({ "/stats", "/stats/" })
    public ResponseEntity<Void> page() {
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, PAGE_REPORT).build();
    }


    /**
     * @return the id in the learner's cookie, or a new random one when there is none or it is not an id
     */
    static String learnerOf(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (COOKIE_LEARNER.equals(cookie.getName()) && cookie.getValue() != null
                        && PATTERN_LEARNER.matcher(cookie.getValue()).matches())
                    return cookie.getValue();
            }
        }
        return UUID.randomUUID().toString();
    }


    /**
     * @return the address nginx names when the request comes from loopback, else the request's own address
     */
    static String addressOf(HttpServletRequest request) {
        String addrRemote = request.getRemoteAddr();
        String addrReal = request.getHeader(HEADER_REAL_IP);
        if (addrReal != null && !addrReal.isBlank() && isLoopback(addrRemote))
            return addrReal.strip();
        return addrRemote;
    }


    private static boolean isLoopback(String addr) {
        return addr != null && (addr.startsWith("127.") || addr.equals("::1") || addr.equals("0:0:0:0:0:0:0:1"));
    }
}
