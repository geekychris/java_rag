package com.example.ragservice.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * With default configuration (no allowed roots, no credentials) the file viewer
 * must not serve files outside indexed roots.
 */
@WebMvcTest(FileViewerController.class)
class FileViewerControllerTest {

    private static final String SECRET = "TOP-SECRET-OUTSIDE-ROOT";

    @Autowired
    private MockMvc mockMvc;

    @TempDir
    Path tempDir;

    private static String b64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    private void assertRefused(String endpoint, String rawPath) throws Exception {
        MvcResult r = mockMvc.perform(get("/api/v1/file-viewer/" + endpoint).param("path", b64(rawPath)))
                .andReturn();
        int status = r.getResponse().getStatus();
        String body = r.getResponse().getContentAsString();
        assertFalse(body.contains(SECRET), endpoint + " leaked file content for " + rawPath);
        assertTrue(status == 401 || status == 403 || status == 404,
                endpoint + " should refuse " + rawPath + " but returned " + status);
    }

    @Test
    void contentRefusesFileOutsideIndexedRoots() throws Exception {
        Path outside = Files.writeString(tempDir.resolve("secret.txt"), SECRET);
        assertRefused("content", outside.toString());
    }

    @Test
    void contentRefusesDotDotEscape() throws Exception {
        Path outside = Files.writeString(tempDir.resolve("secret.txt"), SECRET);
        Path sub = Files.createDirectories(tempDir.resolve("a/b"));
        assertRefused("content", sub + "/../../secret.txt");
        assertTrue(Files.exists(outside));
    }

    @Test
    void contentRefusesEtcPasswd() throws Exception {
        MvcResult r = mockMvc.perform(get("/api/v1/file-viewer/content").param("path", b64("/etc/passwd")))
                .andReturn();
        assertFalse(r.getResponse().getContentAsString().contains("root:"),
                "/etc/passwd content was served");
    }

    @Test
    void infoAndDownloadRefuseFileOutsideIndexedRoots() throws Exception {
        Path outside = Files.writeString(tempDir.resolve("secret.txt"), SECRET);
        assertRefused("info", outside.toString());
        assertRefused("download", outside.toString());
    }
}
