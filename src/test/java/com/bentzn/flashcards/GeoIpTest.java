package com.bentzn.flashcards;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
class GeoIpTest {

    // out of order on purpose, with a quoted line and lines that are no range
    private static final String CSV = """
            8.8.8.0,8.8.8.255,US
            1.0.0.0,1.0.0.255,AU
            "85.240.0.0","85.247.255.255","PT"
            2001:4860::,2001:4860:ffff:ffff:ffff:ffff:ffff:ffff,US
            2a01:c000::,2a01:cfff:ffff:ffff:ffff:ffff:ffff:ffff,PT
            ip_start,ip_end,country
            1.2.3.4,2001::,DE
            not,an,address
            """;


    @Test
    void looksUpIpv4AndIpv6(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("dbip-country-lite.csv");
        Files.writeString(file, CSV, StandardCharsets.UTF_8);
        GeoIp geoIp = new GeoIp(file.toString());
        assertEquals("US", geoIp.countryOf("8.8.8.8"));
        assertEquals("AU", geoIp.countryOf("1.0.0.0"));
        assertEquals("AU", geoIp.countryOf("1.0.0.255"));
        assertEquals("PT", geoIp.countryOf("85.240.1.1"));
        assertEquals("PT", geoIp.countryOf("::ffff:85.240.1.1"));
        assertEquals("US", geoIp.countryOf("2001:4860:4860::8888"));
        assertEquals("PT", geoIp.countryOf("[2a01:c022:1234::1]"));
        assertEquals(GeoIp.UNKNOWN, geoIp.countryOf("1.0.1.0"));
        assertEquals(GeoIp.UNKNOWN, geoIp.countryOf("0.0.0.1"));
        assertEquals(GeoIp.UNKNOWN, geoIp.countryOf("2001:4861::1"));
        assertEquals(GeoIp.UNKNOWN, geoIp.countryOf("example.com"));
        assertEquals(GeoIp.UNKNOWN, geoIp.countryOf("300.1.1.1"));
        assertEquals(GeoIp.UNKNOWN, geoIp.countryOf(""));
        assertEquals(GeoIp.UNKNOWN, geoIp.countryOf(null));
    }


    @Test
    void readsAGzippedTable(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("dbip-country-lite.csv.gz");
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(file))) {
            out.write(CSV.getBytes(StandardCharsets.UTF_8));
        }
        assertEquals("PT", new GeoIp(file.toString()).countryOf("85.247.255.255"));
    }


    @Test
    void withoutATableEveryCountryIsUnknown(@TempDir Path dir) {
        assertEquals(GeoIp.UNKNOWN, new GeoIp("").countryOf("8.8.8.8"));
        assertEquals(GeoIp.UNKNOWN, new GeoIp(dir.resolve("absent.csv").toString()).countryOf("8.8.8.8"));
    }


    @Test
    void parsesOnlyLiteralAddresses() {
        assertArrayEquals(new byte[] { 127, 0, 0, 1 }, GeoIp.bytesOf("127.0.0.1"));
        assertEquals(16, GeoIp.bytesOf("::1").length);
        assertEquals(16, GeoIp.bytesOf("fe80::1%eth0").length);
        assertNull(GeoIp.bytesOf("localhost"));
        assertNull(GeoIp.bytesOf("1.2.3"));
        assertNull(GeoIp.bytesOf("256.0.0.0"));
    }
}
