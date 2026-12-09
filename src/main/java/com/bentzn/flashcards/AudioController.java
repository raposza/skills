package com.bentzn.flashcards;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The lesson audio: the recordings, one MP3 per lesson block, and the manifest that names the recording of each block.
 * Both are made at build time and placed in the audio directory, flashcards.audio-dir, by default the directory audio
 * inside the course directory. Where there is no audio directory every request is 404, and the player reads nothing
 * aloud.
 * <ul>
 * <li>GET /api/audio/manifest.json - the manifest, not cached</li>
 * <li>GET /api/audio/{sha256}.mp3 - one recording; its name is its content's hash, so it is cached for a year</li>
 * </ul>
 * Any other name is 404: nothing outside the directory, and nothing else in it, is served.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
@RestController
@RequestMapping("/api/audio")
public class AudioController {

    static final String DIR_AUDIO_DEFAULT = "audio";
    static final String FILE_MANIFEST = "manifest.json";
    static final Pattern PATTERN_NAME = Pattern.compile("manifest\\.json|[0-9a-f]{64}\\.mp3");

    private static final MediaType TYPE_MP3 = MediaType.parseMediaType("audio/mpeg");
    private static final Duration AGE_RECORDING = Duration.ofDays(365);

    private final Path dir;


    /**
     * @param dirCoursesProp the course directory
     * @param dirAudioProp the audio directory; empty for audio/ inside the course directory
     */
    public AudioController(@Value("${flashcards.courses-dir}") String dirCoursesProp,
            @Value("${flashcards.audio-dir:}") String dirAudioProp) {
        this.dir = dirOf(dirCoursesProp, dirAudioProp);
    }


    /**
     * @return the audio directory, absolute and normalized
     */
    static Path dirOf(String dirCoursesProp, String dirAudioProp) {
        Path dirAudio = dirAudioProp == null || dirAudioProp.isBlank()
                ? Path.of(dirCoursesProp).resolve(DIR_AUDIO_DEFAULT)
                : Path.of(dirAudioProp);
        return dirAudio.toAbsolutePath().normalize();
    }


    /**
     * @param dirAudio the audio directory
     * @param name the name asked for
     * @return the file, empty when the name is not the manifest's or a recording's, or no such regular
     *         file exists
     */
    static Optional<Path> fileOf(Path dirAudio, String name) {
        if (name == null || !PATTERN_NAME.matcher(name).matches())
            return Optional.empty();
        Path file = dirAudio.resolve(name);
        return Files.isRegularFile(file) ? Optional.of(file) : Optional.empty();
    }


    @GetMapping("/{name}")
    public ResponseEntity<Resource> get(@PathVariable("name") String name) {
        Path file = fileOf(dir, name).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "Unknown audio: " + name));
        boolean isJson = FILE_MANIFEST.equals(name);
        return ResponseEntity.ok()
                .contentType(isJson ? MediaType.APPLICATION_JSON : TYPE_MP3)
                .cacheControl(isJson ? CacheControl.noCache() : CacheControl.maxAge(AGE_RECORDING).cachePublic())
                .body(new FileSystemResource(file));
    }
}
