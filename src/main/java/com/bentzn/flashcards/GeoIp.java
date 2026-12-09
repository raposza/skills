package com.bentzn.flashcards;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The country of an IP address, from a table of address ranges: one range per line, {@code first,last,country}, the
 * first and the last address of the range, IPv4 or IPv6, and the ISO 3166-1 alpha-2 code of its country - the CSV
 * form of the DB-IP IP to Country Lite database, plain or gzipped (a name ending in .gz). The file is
 * flashcards.geoip-file; empty or absent, every address is of an unknown country. The file is read again when it
 * changes, looked at no more often than every ten minutes; a file that cannot be read leaves the table as it was.
 * The address itself is never kept.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
@Component
public class GeoIp {

    /** the country of an address the table does not cover */
    static final String UNKNOWN = "--";

    private static final Logger LOG = LoggerFactory.getLogger(GeoIp.class);
    private static final long MS_CHECK = 10L * 60 * 1000;
    private static final Pattern PATTERN_IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");
    private static final Pattern PATTERN_IPV6 = Pattern.compile("[0-9A-Fa-f:.]*:[0-9A-Fa-f:.]*");
    private static final Pattern PATTERN_COUNTRY = Pattern.compile("[A-Z]{2}");

    private final Path file;
    private volatile Table table = Table.EMPTY;
    private volatile long msChecked;
    private FileTime timeLoaded;


    /**
     * @param fileGeoIpProp the range table; empty when no country is looked up
     */
    public GeoIp(@Value("${flashcards.geoip-file:}") String fileGeoIpProp) {
        this.file = fileGeoIpProp == null || fileGeoIpProp.isBlank() ? null
                : Path.of(fileGeoIpProp).toAbsolutePath().normalize();
        if (file != null) {
            LOG.info("Country table: {}", file);
            reload();
        }
    }


    /**
     * @param ip an IPv4 or IPv6 address, as text; nothing is looked up by name
     * @return the country's ISO 3166-1 alpha-2 code, or {@link #UNKNOWN}
     */
    public String countryOf(String ip) {
        if (file == null || ip == null)
            return UNKNOWN;
        long msNow = System.currentTimeMillis();
        if (msNow - msChecked > MS_CHECK)
            reload();
        byte[] bytes = bytesOf(ip.strip());
        if (bytes == null)
            return UNKNOWN;
        return table.countryOf(bytes);
    }


    /**
     * @return the address as 4 or 16 bytes, an IPv4-mapped IPv6 address as 4; null for anything that is not an address
     */
    static byte[] bytesOf(String ip) {
        String ipBare = ip;
        int idxScope = ipBare.indexOf('%');
        if (idxScope >= 0)
            ipBare = ipBare.substring(0, idxScope);
        if (ipBare.startsWith("[") && ipBare.endsWith("]"))
            ipBare = ipBare.substring(1, ipBare.length() - 1);
        if (!PATTERN_IPV4.matcher(ipBare).matches() && !PATTERN_IPV6.matcher(ipBare).matches())
            return null;
        if (PATTERN_IPV4.matcher(ipBare).matches()) {
            for (String octet : ipBare.split("\\.")) {
                if (Integer.parseInt(octet) > 255)
                    return null;
            }
        }
        try {
            // a literal address: getByName looks nothing up for it
            InetAddress addr = InetAddress.getByName(ipBare);
            if (addr instanceof Inet4Address || addr instanceof Inet6Address)
                return addr.getAddress();
            return null;
        }
        catch (UnknownHostException e) {
            return null;
        }
    }


    private synchronized void reload() {
        msChecked = System.currentTimeMillis();
        try {
            if (!Files.isRegularFile(file)) {
                if (timeLoaded != null)
                    LOG.warn("Country table {} is gone; the table loaded before stays", file);
                return;
            }
            FileTime timeFile = Files.getLastModifiedTime(file);
            if (timeFile.equals(timeLoaded))
                return;
            Table tableNew = load(file);
            table = tableNew;
            timeLoaded = timeFile;
            LOG.info("Country table {}: {} IPv4 and {} IPv6 ranges", file, tableNew.cntV4(), tableNew.cntV6());
        }
        catch (IOException | RuntimeException e) {
            LOG.error("Country table {} cannot be read: {}", file, e.getMessage());
        }
    }


    /**
     * @return the table the file holds; a line that is not a range is skipped
     */
    static Table load(Path file) throws IOException {
        List<Range> lstV4 = new ArrayList<>();
        List<Range> lstV6 = new ArrayList<>();
        Map<String, Short> mapCodes = new HashMap<>();
        List<String> lstCodes = new ArrayList<>();
        try (InputStream in = open(file);
                BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.replace("\"", "").split(",");
                if (fields.length < 3)
                    continue;
                String country = fields[2].strip();
                if (!PATTERN_COUNTRY.matcher(country).matches())
                    continue;
                byte[] bytesFirst = bytesOf(fields[0].strip());
                byte[] bytesLast = bytesOf(fields[1].strip());
                if (bytesFirst == null || bytesLast == null || bytesFirst.length != bytesLast.length)
                    continue;
                Short idxCode = mapCodes.get(country);
                if (idxCode == null) {
                    idxCode = (short) lstCodes.size();
                    mapCodes.put(country, idxCode);
                    lstCodes.add(country);
                }
                Range range = new Range(hi(bytesFirst), lo(bytesFirst), hi(bytesLast), lo(bytesLast), idxCode);
                if (bytesFirst.length == 4)
                    lstV4.add(range);
                else
                    lstV6.add(range);
            }
        }
        return new Table(Ranges.of(lstV4), Ranges.of(lstV6), lstCodes.toArray(new String[0]));
    }


    private static InputStream open(Path file) throws IOException {
        InputStream in = Files.newInputStream(file);
        if (file.getFileName().toString().endsWith(".gz"))
            return new GZIPInputStream(in, 1 << 16);
        return in;
    }


    /** @return the first 8 bytes of a 16-byte address, unsigned; 0 for a 4-byte one */
    private static long hi(byte[] bytes) {
        if (bytes.length == 4)
            return 0;
        return toLong(bytes, 0);
    }


    /** @return the last 8 bytes of a 16-byte address, or the 4 bytes of an IPv4 address, unsigned */
    private static long lo(byte[] bytes) {
        if (bytes.length == 4)
            return toLong(bytes, 0) >>> 32;
        return toLong(bytes, 8);
    }


    private static long toLong(byte[] bytes, int off) {
        long value = 0;
        int cntBytes = Math.min(8, bytes.length - off);
        for (int i = 0; i < cntBytes; i++) {
            value = (value << 8) | (bytes[off + i] & 0xffL);
        }
        return value << (8 * (8 - cntBytes));
    }


    private record Range(long firstHi, long firstLo, long lastHi, long lastLo, short idxCode) {
    }


    /**
     * Ranges sorted by their first address, as parallel arrays.
     */
    private record Ranges(long[] firstHi, long[] firstLo, long[] lastHi, long[] lastLo, short[] idxCode) {

        static final Ranges EMPTY = new Ranges(new long[0], new long[0], new long[0], new long[0], new short[0]);


        static Ranges of(List<Range> lstRanges) {
            lstRanges.sort(Comparator.comparing(Range::firstHi, Long::compareUnsigned)
                    .thenComparing(Range::firstLo, Long::compareUnsigned));
            int cnt = lstRanges.size();
            Ranges ranges = new Ranges(new long[cnt], new long[cnt], new long[cnt], new long[cnt], new short[cnt]);
            for (int i = 0; i < cnt; i++) {
                Range range = lstRanges.get(i);
                ranges.firstHi[i] = range.firstHi();
                ranges.firstLo[i] = range.firstLo();
                ranges.lastHi[i] = range.lastHi();
                ranges.lastLo[i] = range.lastLo();
                ranges.idxCode[i] = range.idxCode();
            }
            return ranges;
        }


        int size() {
            return firstHi.length;
        }


        /** @return the index of the range holding the address, -1 when none does */
        int find(long hi, long lo) {
            int idxLow = 0;
            int idxHigh = size() - 1;
            int idxFound = -1;
            while (idxLow <= idxHigh) {
                int idxMid = (idxLow + idxHigh) >>> 1;
                if (compare(firstHi[idxMid], firstLo[idxMid], hi, lo) <= 0) {
                    idxFound = idxMid;
                    idxLow = idxMid + 1;
                }
                else {
                    idxHigh = idxMid - 1;
                }
            }
            if (idxFound < 0 || compare(hi, lo, lastHi[idxFound], lastLo[idxFound]) > 0)
                return -1;
            return idxFound;
        }


        private static int compare(long hiA, long loA, long hiB, long loB) {
            int cmp = Long.compareUnsigned(hiA, hiB);
            return cmp != 0 ? cmp : Long.compareUnsigned(loA, loB);
        }
    }


    /**
     * The IPv4 and the IPv6 ranges, and the country codes they name.
     */
    record Table(Ranges v4, Ranges v6, String[] codes) {

        static final Table EMPTY = new Table(Ranges.EMPTY, Ranges.EMPTY, new String[0]);


        int cntV4() {
            return v4.size();
        }


        int cntV6() {
            return v6.size();
        }


        String countryOf(byte[] bytes) {
            Ranges ranges = bytes.length == 4 ? v4 : v6;
            int idx = ranges.find(hi(bytes), lo(bytes));
            return idx < 0 ? UNKNOWN : codes[ranges.idxCode()[idx]];
        }
    }
}
