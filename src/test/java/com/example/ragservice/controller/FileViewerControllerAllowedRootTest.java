package com.example.ragservice.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FileViewerControllerAllowedRootTest {

    @TempDir
    Path tempDir;

    Path root;
    MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        root = Files.createDirectories(tempDir.resolve("root"));
        mvc = MockMvcBuilders.standaloneSetup(
                new FileViewerController(List.of(root.toString()), "s3cret")).build();
    }

    private static String b64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void fileUnderRootLoadsWithToken() throws Exception {
        Path f = Files.writeString(root.resolve("a.txt"), "hello-inside");
        mvc.perform(get("/api/v1/file-viewer/content").param("path", b64(f.toString()))
                        .header("X-File-Viewer-Token", "s3cret"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("hello-inside")));
    }

    @Test
    void missingOrWrongTokenRefused() throws Exception {
        Path f = Files.writeString(root.resolve("a.txt"), "hello-inside");
        mvc.perform(get("/api/v1/file-viewer/content").param("path", b64(f.toString())))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/file-viewer/content").param("path", b64(f.toString()))
                        .header("X-File-Viewer-Token", "nope"))
                .andExpect(status().isForbidden());
    }

    @Test
    void dotDotEscapeFromRootRefused() throws Exception {
        Files.writeString(tempDir.resolve("outside.txt"), "outside-secret");
        mvc.perform(get("/api/v1/file-viewer/content")
                        .param("path", b64(root + "/../outside.txt"))
                        .header("X-File-Viewer-Token", "s3cret"))
                .andExpect(status().isForbidden());
    }

    @Test
    void symlinkEscapeRefused() throws Exception {
        Path outside = Files.writeString(tempDir.resolve("outside.txt"), "outside-secret");
        Path link = Files.createSymbolicLink(root.resolve("link.txt"), outside);
        mvc.perform(get("/api/v1/file-viewer/download").param("path", b64(link.toString()))
                        .header("X-File-Viewer-Token", "s3cret"))
                .andExpect(status().isForbidden());
    }

    @Test
    void siblingPrefixDirectoryRefused() throws Exception {
        Path sib = Files.createDirectories(tempDir.resolve("root-evil"));
        Path f = Files.writeString(sib.resolve("x.txt"), "outside-secret");
        mvc.perform(get("/api/v1/file-viewer/info").param("path", b64(f.toString()))
                        .header("X-File-Viewer-Token", "s3cret"))
                .andExpect(status().isForbidden());
    }
}
