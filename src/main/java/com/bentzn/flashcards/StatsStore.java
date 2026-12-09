package com.bentzn.flashcards;

import java.io.BufferedReader;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The usage statistics: one event per page a learner opens, kept for flashcards.stats-days days (default 365) in the
 * directory flashcards.stats-dir, one file per UTC day, {@code events-<yyyy-MM-dd>.jsonl}, one JSON object per line:
 *
 * <pre>
 * { "t": &lt;UTC time&gt;, "id": &lt;learner&gt;, "k": &lt;kind&gt;, "p": &lt;path&gt;, "l": &lt;lesson&gt;, "c": &lt;course&gt;,
 *   "g": &lt;group&gt;, "cc": &lt;country&gt;, "m": &lt;mobile&gt; }
 * </pre>
 *
 * The learner is the random id of the learner's cookie, nothing else. The kind is home, flashcards, group, path,
 * lesson, run (a flashcard course started) or end (its summary); p, l, c and g only where the kind has them. Only a
 * page of a valid learning path or course is recorded. The country is looked up from the address, which is not kept.
 * A day's file stops growing at {@link #BYTES_DAY_MAX}. Files older than the days kept are deleted. Empty, nothing
 * is recorded and every call is 404.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
@Component
public class StatsStore {

    static final int SCHEMA_VERSION = 1;
    static final long BYTES_DAY_MAX = 64L * 1024 * 1024;
    static final int LEN_ROUTE_MAX = 500;
    static final String KIND_HOME = "home";
    static final String KIND_FLASHCARDS = "flashcards";
    static final String KIND_GROUP = "group";
    static final String KIND_PATH = "path";
    static final String KIND_LESSON = "lesson";
    static final String KIND_RUN = "run";
    static final String KIND_END = "end";

    private static final Logger LOG = LoggerFactory.getLogger(StatsStore.class);
    private static final String PREFIX_FILE = "events-";
    private static final String EXT_FILE = ".jsonl";
    private static final Pattern PATTERN_FILE = Pattern.compile("events-(\\d{4}-\\d{2}-\\d{2})\\.jsonl");
    private static final String[] BUCKETS_DAYS = { "1", "2", "3-5", "6-10", "11+" };

    private final Path dir;
    private final int days;
    private final PathStore paths;
    private final CourseStore courses;
    private final JsonMapper mapper;
    private final Clock clock;
    private LocalDate dayPurged;
    private LocalDate dayFull;


    /**
     * One page a learner opened.
     *
     * @param kind home, flashcards, group, path, lesson, run or end
     * @param path the learning path of a path or a lesson, else null
     * @param lesson the lesson, else null
     * @param course the flashcard course of a run or an end, else null
     * @param group the group of a group, else null
     */
    public record Event(String kind, String path, String lesson, String course, String group) {
    }


    /**
     * @param dirStatsProp the statistics directory; empty when nothing is recorded
     * @param days the days kept, today included
     * @param paths the learning paths
     * @param courses the flashcard courses
     * @param mapper the JSON mapper
     */
    @Autowired
    public StatsStore(@Value("${flashcards.stats-dir:}") String dirStatsProp,
            @Value("${flashcards.stats-days:365}") int days, PathStore paths, CourseStore courses, JsonMapper mapper) {
        this(dirStatsProp, days, paths, courses, mapper, Clock.systemUTC());
    }


    StatsStore(String dirStatsProp, int days, PathStore paths, CourseStore courses, JsonMapper mapper, Clock clock) {
        this.dir = dirStatsProp == null || dirStatsProp.isBlank() ? null
                : Path.of(dirStatsProp).toAbsolutePath().normalize();
        this.days = Math.max(1, days);
        this.paths = paths;
        this.courses = courses;
        this.mapper = mapper;
        this.clock = clock;
        if (dir != null)
            LOG.info("Statistics directory: {}, {} days kept", dir, this.days);
    }


    /**
     * @return true where the statistics are recorded
     */
    public boolean isOn() {
        return dir != null;
    }


    /**
     * @return the days kept, today included
     */
    public int days() {
        return days;
    }


    /**
     * @param route the player's address without its '#': "/", "/flashcards", "/g/&lt;group&gt;", "/p/&lt;path&gt;",
     *        "/p/&lt;path&gt;/&lt;lesson&gt;", "/t/&lt;course&gt;" or "/t/&lt;course&gt;/end", each segment as
     *        encodeURIComponent wrote it
     * @return the event, or null for any other address or a path, lesson, course or group that does not exist
     */
    public Event parse(String route) {
        if (route == null || route.length() > LEN_ROUTE_MAX)
            return null;
        String routeBare = route.startsWith("#") ? route.substring(1) : route;
        if (routeBare.isEmpty() || routeBare.equals("/"))
            return new Event(KIND_HOME, null, null, null, null);
        if (!routeBare.startsWith("/"))
            return null;
        String[] parts = routeBare.substring(1).split("/", -1);
        List<String> lstSeg = new ArrayList<>();
        for (String part : parts) {
            String seg = decode(part);
            if (seg == null || seg.isEmpty())
                return null;
            lstSeg.add(seg);
        }
        String head = lstSeg.get(0);
        int cnt = lstSeg.size();
        if (head.equals(KIND_FLASHCARDS) && cnt == 1)
            return new Event(KIND_FLASHCARDS, null, null, null, null);
        if (head.equals("g") && cnt == 2)
            return isGroup(lstSeg.get(1)) ? new Event(KIND_GROUP, null, null, null, lstSeg.get(1)) : null;
        if (head.equals("p") && cnt == 2)
            return paths.get(lstSeg.get(1)).isPresent() ? new Event(KIND_PATH, lstSeg.get(1), null, null, null) : null;
        if (head.equals("p") && cnt == 3)
            return lessonIdsOf(lstSeg.get(1)).contains(lstSeg.get(2))
                    ? new Event(KIND_LESSON, lstSeg.get(1), lstSeg.get(2), null, null)
                    : null;
        if (head.equals("t") && (cnt == 2 || (cnt == 3 && lstSeg.get(2).equals(KIND_END)))) {
            if (courses.get(lstSeg.get(1)).isEmpty())
                return null;
            return new Event(cnt == 2 ? KIND_RUN : KIND_END, null, null, lstSeg.get(1), null);
        }
        return null;
    }


    private static String decode(String part) {
        try {
            return URLDecoder.decode(part.replace("+", "%2B"), StandardCharsets.UTF_8);
        }
        catch (IllegalArgumentException e) {
            return null;
        }
    }


    private boolean isGroup(String group) {
        for (CourseInfo info : courses.list()) {
            if (group.equals(info.group()))
                return true;
        }
        return false;
    }


    /**
     * @return the ids of the path's lessons, in order; empty for an unknown path
     */
    private List<String> lessonIdsOf(String idPath) {
        List<String> lstIds = new ArrayList<>();
        Map<String, Object> root = paths.get(idPath).orElse(null);
        if (root == null)
            return lstIds;
        for (Object lesson : (List<?>) root.get("lessons")) {
            lstIds.add((String) ((Map<?, ?>) lesson).get("id"));
        }
        return lstIds;
    }


    /**
     * Records one event, now; dropped when today's file is full. 404 when nothing is recorded here.
     *
     * @param idLearner the learner's random id
     * @param country the country code, or {@link GeoIp#UNKNOWN}
     * @param isMobile true when the browser says it is a mobile one
     */
    public synchronized void record(String idLearner, Event event, String country, boolean isMobile) {
        requireOn();
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        if (!today.equals(dayPurged))
            purge(today);
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("t", now.toString());
        line.put("id", idLearner);
        line.put("k", event.kind());
        putIf(line, "p", event.path());
        putIf(line, "l", event.lesson());
        putIf(line, "c", event.course());
        putIf(line, "g", event.group());
        line.put("cc", country);
        line.put("m", isMobile);
        Path file = fileOf(today);
        try {
            Files.createDirectories(dir);
            if (Files.isRegularFile(file) && Files.size(file) >= BYTES_DAY_MAX) {
                if (!today.equals(dayFull))
                    LOG.warn("Statistics file {} is full at {} bytes; events of the day are dropped", file,
                            BYTES_DAY_MAX);
                dayFull = today;
                return;
            }
            Files.writeString(file, mapper.writeValueAsString(line) + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        catch (IOException | JacksonException e) {
            LOG.error("Statistics file {} cannot be written: {}", file, e.getMessage());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "The event cannot be stored");
        }
    }


    private static void putIf(Map<String, Object> line, String key, String value) {
        if (value != null)
            line.put(key, value);
    }


    private void requireOn() {
        if (dir == null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Usage statistics are not recorded here");
    }


    private Path fileOf(LocalDate day) {
        return dir.resolve(PREFIX_FILE + day + EXT_FILE);
    }


    /**
     * Deletes the files of the days no longer kept.
     */
    private void purge(LocalDate today) {
        dayPurged = today;
        if (!Files.isDirectory(dir))
            return;
        LocalDate dayFirstKept = today.minusDays(days - 1L);
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path file : stream) {
                LocalDate day = dayOf(file);
                if (day != null && day.isBefore(dayFirstKept)) {
                    Files.deleteIfExists(file);
                    LOG.info("Statistics file {} deleted: older than {} days", file, days);
                }
            }
        }
        catch (IOException e) {
            LOG.error("Statistics directory {} cannot be purged: {}", dir, e.getMessage());
        }
    }


    private static LocalDate dayOf(Path file) {
        Matcher matcher = PATTERN_FILE.matcher(file.getFileName().toString());
        if (!matcher.matches())
            return null;
        try {
            return LocalDate.parse(matcher.group(1));
        }
        catch (DateTimeParseException e) {
            return null;
        }
    }


    /**
     * @param fromProp the first UTC day, yyyy-MM-dd; null or empty for the first day kept
     * @param toProp the last UTC day; null or empty for today
     * @return the report of the days from .. to; 400 for a day that is not a date or a from after the to
     */
    public Map<String, Object> report(String fromProp, String toProp) {
        requireOn();
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDate dayTo = dayOrDefault(toProp, today);
        LocalDate dayFrom = dayOrDefault(fromProp, today.minusDays(days - 1L));
        if (dayFrom.isAfter(dayTo))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from is after to");
        return report(readEvents(dayFrom, dayTo), dayFrom, dayTo);
    }


    private static LocalDate dayOrDefault(String dayProp, LocalDate dayDefault) {
        if (dayProp == null || dayProp.isBlank())
            return dayDefault;
        try {
            return LocalDate.parse(dayProp.strip());
        }
        catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Not a date, yyyy-MM-dd: " + dayProp);
        }
    }


    /**
     * One recorded event, as read back.
     */
    private record Rec(Instant time, String id, String kind, String path, String lesson, String course,
            String country, boolean isMobile) {
    }


    /**
     * @return the events of the days, in the order they were recorded; a line that cannot be read is skipped
     */
    private List<Rec> readEvents(LocalDate dayFrom, LocalDate dayTo) {
        List<Rec> lstRecs = new ArrayList<>();
        if (!Files.isDirectory(dir))
            return lstRecs;
        TreeMap<LocalDate, Path> mapFiles = new TreeMap<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path file : stream) {
                LocalDate day = dayOf(file);
                if (day != null && !day.isBefore(dayFrom) && !day.isAfter(dayTo))
                    mapFiles.put(day, file);
            }
        }
        catch (IOException e) {
            LOG.error("Statistics directory {} cannot be listed: {}", dir, e.getMessage());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "The statistics cannot be read");
        }
        for (Path file : mapFiles.values()) {
            try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    Rec rec = recOf(line);
                    if (rec != null)
                        lstRecs.add(rec);
                }
            }
            catch (IOException e) {
                LOG.error("Statistics file {} cannot be read: {}", file, e.getMessage());
            }
        }
        return lstRecs;
    }


    private Rec recOf(String line) {
        if (line.isBlank())
            return null;
        try {
            Map<?, ?> map = mapper.readValue(line, Map.class);
            if (!(map.get("t") instanceof String time) || !(map.get("id") instanceof String id)
                    || !(map.get("k") instanceof String kind))
                return null;
            return new Rec(Instant.parse(time), id, kind, str(map.get("p")), str(map.get("l")), str(map.get("c")),
                    map.get("cc") instanceof String country ? country : GeoIp.UNKNOWN,
                    Boolean.TRUE.equals(map.get("m")));
        }
        catch (JacksonException | DateTimeParseException e) {
            return null;
        }
    }


    private static String str(Object value) {
        return value instanceof String s ? s : null;
    }


    /**
     * @return the report of the events
     */
    private Map<String, Object> report(List<Rec> lstRecs, LocalDate dayFrom, LocalDate dayTo) {
        Map<String, List<Rec>> mapByLearner = new LinkedHashMap<>();
        for (Rec rec : lstRecs) {
            mapByLearner.computeIfAbsent(rec.id(), k -> new ArrayList<>()).add(rec);
        }

        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("schemaVersion", SCHEMA_VERSION);
        doc.put("from", dayFrom.toString());
        doc.put("to", dayTo.toString());
        doc.put("daysKept", days);
        doc.put("generated", clock.instant().truncatedTo(ChronoUnit.SECONDS).toString());
        doc.put("learners", mapByLearner.size());
        doc.put("events", lstRecs.size());
        doc.put("countries", countries(mapByLearner));
        doc.put("paths", pathsReport(mapByLearner));
        doc.put("courses", coursesReport(mapByLearner));
        doc.put("usage", usage(lstRecs, mapByLearner));
        return doc;
    }


    /**
     * @return per country the learners whose first event came from it, most first
     */
    private static List<Map<String, Object>> countries(Map<String, List<Rec>> mapByLearner) {
        Map<String, Integer> mapCnt = new HashMap<>();
        for (List<Rec> lstRecs : mapByLearner.values()) {
            mapCnt.merge(lstRecs.get(0).country(), 1, Integer::sum);
        }
        return ranked(mapCnt, "country");
    }


    private static List<Map<String, Object>> ranked(Map<String, Integer> mapCnt, String key) {
        List<Map.Entry<String, Integer>> lstEntries = new ArrayList<>(mapCnt.entrySet());
        lstEntries.sort(Map.Entry.<String, Integer>comparingByValue().reversed()
                .thenComparing(Map.Entry.comparingByKey()));
        List<Map<String, Object>> lst = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : lstEntries) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put(key, entry.getKey());
            row.put("learners", entry.getValue());
            lst.add(row);
        }
        return lst;
    }


    /**
     * Per learning path: the learners who opened its page, who opened a lesson (tried), who opened every lesson
     * (finished) and how long that took from their first lesson, and per lesson the learners who opened it and the
     * learners who had not finished and opened no lesson of the path after it.
     */
    private List<Map<String, Object>> pathsReport(Map<String, List<Rec>> mapByLearner) {
        List<Map<String, Object>> lst = new ArrayList<>();
        for (PathInfo info : paths.list()) {
            Map<String, Object> root = paths.get(info.id()).orElse(null);
            if (root == null)
                continue;
            List<Map<?, ?>> lstLessons = new ArrayList<>();
            for (Object lesson : (List<?>) root.get("lessons")) {
                lstLessons.add((Map<?, ?>) lesson);
            }
            Map<String, Integer> mapIdx = new HashMap<>();
            for (int i = 0; i < lstLessons.size(); i++) {
                mapIdx.put((String) lstLessons.get(i).get("id"), i);
            }
            int[] cntOpened = new int[lstLessons.size()];
            int[] cntStoppedAfter = new int[lstLessons.size()];
            int cntPage = 0;
            int cntTried = 0;
            int cntFinished = 0;
            List<Double> lstMinutes = new ArrayList<>();
            for (List<Rec> lstRecs : mapByLearner.values()) {
                Set<Integer> setSeen = new HashSet<>();
                boolean isPage = false;
                Instant timeFirst = null;
                Instant timeDone = null;
                int idxLast = -1;
                for (Rec rec : lstRecs) {
                    if (!info.id().equals(rec.path()))
                        continue;
                    if (KIND_PATH.equals(rec.kind()))
                        isPage = true;
                    Integer idx = KIND_LESSON.equals(rec.kind()) ? mapIdx.get(rec.lesson()) : null;
                    if (idx == null)
                        continue;
                    if (timeFirst == null)
                        timeFirst = rec.time();
                    setSeen.add(idx);
                    idxLast = idx;
                    if (timeDone == null && setSeen.size() == lstLessons.size())
                        timeDone = rec.time();
                }
                if (isPage)
                    cntPage++;
                if (timeFirst == null)
                    continue;
                cntTried++;
                for (int idx : setSeen) {
                    cntOpened[idx]++;
                }
                if (timeDone != null) {
                    cntFinished++;
                    lstMinutes.add(Duration.between(timeFirst, timeDone).getSeconds() / 60.0);
                }
                else {
                    cntStoppedAfter[idxLast]++;
                }
            }
            List<Map<String, Object>> lstRows = new ArrayList<>();
            for (int i = 0; i < lstLessons.size(); i++) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", lstLessons.get(i).get("id"));
                row.put("title", lstLessons.get(i).get("title"));
                row.put("learners", cntOpened[i]);
                row.put("stoppedAfter", cntStoppedAfter[i]);
                lstRows.add(row);
            }
            Map<String, Object> mapPath = new LinkedHashMap<>();
            mapPath.put("id", info.id());
            mapPath.put("title", info.title());
            mapPath.put("lessons", lstLessons.size());
            mapPath.put("pageLearners", cntPage);
            mapPath.put("tried", cntTried);
            mapPath.put("finished", cntFinished);
            mapPath.put("unfinished", cntTried - cntFinished);
            mapPath.put("finishMinutes", spread(lstMinutes));
            mapPath.put("perLesson", lstRows);
            lst.add(mapPath);
        }
        return lst;
    }


    /**
     * Per flashcard course: the learners who started a run, the runs started and finished, the learners who
     * finished one, and how long a finished run took. A run starts with its page and finishes with its summary; a
     * summary pairs with the learner's latest unfinished start of the same course.
     */
    private List<Map<String, Object>> coursesReport(Map<String, List<Rec>> mapByLearner) {
        List<Map<String, Object>> lst = new ArrayList<>();
        for (CourseInfo info : courses.list()) {
            int cntLearners = 0;
            int cntLearnersFinished = 0;
            int cntRuns = 0;
            int cntRunsFinished = 0;
            List<Double> lstMinutes = new ArrayList<>();
            for (List<Rec> lstRecs : mapByLearner.values()) {
                Instant timeOpen = null;
                boolean isStarted = false;
                boolean isFinished = false;
                for (Rec rec : lstRecs) {
                    if (!info.id().equals(rec.course()))
                        continue;
                    if (KIND_RUN.equals(rec.kind())) {
                        cntRuns++;
                        isStarted = true;
                        timeOpen = rec.time();
                    }
                    else if (KIND_END.equals(rec.kind()) && timeOpen != null) {
                        cntRunsFinished++;
                        isFinished = true;
                        lstMinutes.add(Duration.between(timeOpen, rec.time()).getSeconds() / 60.0);
                        timeOpen = null;
                    }
                }
                if (isStarted)
                    cntLearners++;
                if (isFinished)
                    cntLearnersFinished++;
            }
            Map<String, Object> mapCourse = new LinkedHashMap<>();
            mapCourse.put("id", info.id());
            mapCourse.put("title", info.title());
            mapCourse.put("group", info.group());
            mapCourse.put("learners", cntLearners);
            mapCourse.put("learnersFinished", cntLearnersFinished);
            mapCourse.put("runsStarted", cntRuns);
            mapCourse.put("runsFinished", cntRunsFinished);
            mapCourse.put("runMinutes", spread(lstMinutes));
            lst.add(mapCourse);
        }
        return lst;
    }


    /**
     * @return count, p25, median and p75 of the minutes, nearest rank, to one decimal; null figures when empty
     */
    static Map<String, Object> spread(List<Double> lstMinutes) {
        List<Double> lstSorted = new ArrayList<>(lstMinutes);
        lstSorted.sort(Comparator.naturalOrder());
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("count", lstSorted.size());
        map.put("p25", rank(lstSorted, 25));
        map.put("median", rank(lstSorted, 50));
        map.put("p75", rank(lstSorted, 75));
        return map;
    }


    private static Double rank(List<Double> lstSorted, int pct) {
        if (lstSorted.isEmpty())
            return null;
        int idx = (int) Math.ceil(pct / 100.0 * lstSorted.size()) - 1;
        double value = lstSorted.get(Math.max(0, idx));
        return Math.round(value * 10) / 10.0;
    }


    /**
     * Events per UTC hour and per weekday (Monday first), learners by the device of their first event, learners by
     * the days they were active, returning learners (active on more than one day), and new learners per month (the
     * month of their first event in the report).
     */
    private static Map<String, Object> usage(List<Rec> lstRecs, Map<String, List<Rec>> mapByLearner) {
        int[] cntHour = new int[24];
        int[] cntWeekday = new int[7];
        for (Rec rec : lstRecs) {
            ZonedDateTime time = rec.time().atZone(ZoneOffset.UTC);
            cntHour[time.getHour()]++;
            cntWeekday[time.getDayOfWeek().getValue() - 1]++;
        }
        int cntMobile = 0;
        int cntReturning = 0;
        Map<String, Integer> mapDays = new LinkedHashMap<>();
        for (String bucket : BUCKETS_DAYS) {
            mapDays.put(bucket, 0);
        }
        TreeMap<String, Integer> mapMonths = new TreeMap<>();
        for (List<Rec> lstLearner : mapByLearner.values()) {
            if (lstLearner.get(0).isMobile())
                cntMobile++;
            Set<LocalDate> setDays = new HashSet<>();
            for (Rec rec : lstLearner) {
                setDays.add(LocalDate.ofInstant(rec.time(), ZoneOffset.UTC));
            }
            if (setDays.size() > 1)
                cntReturning++;
            mapDays.merge(bucketOf(setDays.size()), 1, Integer::sum);
            mapMonths.merge(LocalDate.ofInstant(lstLearner.get(0).time(), ZoneOffset.UTC).toString().substring(0, 7),
                    1, Integer::sum);
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("eventsByHourUtc", toList(cntHour));
        map.put("eventsByWeekday", toList(cntWeekday));
        map.put("learnersMobile", cntMobile);
        map.put("learnersDesktop", mapByLearner.size() - cntMobile);
        map.put("learnersReturning", cntReturning);
        map.put("learnersByActiveDays", mapDays);
        map.put("newLearnersByMonth", mapMonths);
        return map;
    }


    private static String bucketOf(int cntDays) {
        if (cntDays <= 1)
            return BUCKETS_DAYS[0];
        if (cntDays == 2)
            return BUCKETS_DAYS[1];
        if (cntDays <= 5)
            return BUCKETS_DAYS[2];
        if (cntDays <= 10)
            return BUCKETS_DAYS[3];
        return BUCKETS_DAYS[4];
    }


    private static List<Integer> toList(int[] values) {
        List<Integer> lst = new ArrayList<>();
        for (int value : values) {
            lst.add(value);
        }
        return lst;
    }
}
