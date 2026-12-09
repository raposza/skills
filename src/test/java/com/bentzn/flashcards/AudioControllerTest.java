package com.bentzn.flashcards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
class AudioControllerTest {

    private static final String NAME_MP3 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef.mp3";


    @Test
    void audioDirectory(@TempDir Path dir) {
        assertEquals(dir.resolve("audio"), AudioController.dirOf(dir.toString(), ""));
        assertEquals(dir.resolve("other"), AudioController.dirOf(dir.resolve("courses").toString(),
                dir.resolve("other").toString()));
    }


    @Test
    void servesTheManifestAndRecordingsOnly(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("manifest.json"), "{}", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("review.json"), "{}", StandardCharsets.UTF_8);
        Files.write(dir.resolve(NAME_MP3), new byte[] { 1, 2, 3 });
        Files.writeString(dir.resolve("note.txt"), "x", StandardCharsets.UTF_8);
        Files.write(dir.resolve(NAME_MP3.toUpperCase().replace(".MP3", ".mp3")), new byte[] { 1 });
        Files.createDirectory(dir.resolve("sub"));

        assertEquals(Optional.of(dir.resolve("manifest.json")), AudioController.fileOf(dir, "manifest.json"));
        assertTrue(AudioController.fileOf(dir, "review.json").isEmpty());
        assertEquals(Optional.of(dir.resolve(NAME_MP3)), AudioController.fileOf(dir, NAME_MP3));
        assertTrue(AudioController.fileOf(dir, "note.txt").isEmpty());
        assertTrue(AudioController.fileOf(dir, NAME_MP3.toUpperCase().replace(".MP3", ".mp3")).isEmpty());
        assertTrue(AudioController.fileOf(dir, "../" + NAME_MP3).isEmpty());
        assertTrue(AudioController.fileOf(dir, NAME_MP3.substring(1)).isEmpty());
        assertTrue(AudioController.fileOf(dir, "sub").isEmpty());
        assertTrue(AudioController.fileOf(dir, null).isEmpty());
        assertTrue(AudioController.fileOf(dir.resolve("absent"), "manifest.json").isEmpty());
    }
}
