package com.example.ragservice.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/file-viewer")
@CrossOrigin(origins = "http://localhost:3000")
public class FileViewerController {

    private static final Logger logger = LoggerFactory.getLogger(FileViewerController.class);

    static final String TOKEN_HEADER = "X-File-Viewer-Token";

    private final List<Path> allowedRoots;
    private final String apiToken;

    /**
     * Safe by default: with no allowed roots or no token configured every request is refused.
     */
    public FileViewerController(
            @Value("${rag.file-viewer.allowed-roots:}") List<String> allowedRoots,
            @Value("${rag.file-viewer.api-token:}") String apiToken) {
        this.allowedRoots = allowedRoots.stream()
                .filter(r -> r != null && !r.isBlank())
                .map(r -> {
                    try {
                        return Paths.get(r.trim()).toRealPath();
                    } catch (IOException | RuntimeException e) {
                        logger.warn("Ignoring unusable file-viewer root: {}", r);
                        return null;
                    }
                })
                .filter(Objects::nonNull)
                .toList();
        this.apiToken = apiToken == null ? "" : apiToken;
    }

    private boolean isAuthorized(String token) {
        if (apiToken.isEmpty() || token == null) {
            return false;
        }
        return MessageDigest.isEqual(apiToken.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Resolves the requested path to its real path (symlinks and ".." resolved) and returns it
     * only if it lies under an allowed root; otherwise null. Non-existent files yield null too.
     */
    private Path resolveAllowed(Path requested) {
        try {
            Path real = requested.toRealPath();
            for (Path root : allowedRoots) {
                if (real.startsWith(root)) {
                    return real;
                }
            }
        } catch (IOException | RuntimeException e) {
            // fall through
        }
        return null;
    }

    private static ResponseEntity<?> unauthorized() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Access denied"));
    }

    /**
     * Serves file content for viewing in the browser
     * 
     * @param encodedPath Base64 encoded file path for security
     * @return File content with appropriate headers
     */
    @GetMapping("/content")
    public ResponseEntity<?> getFileContent(@RequestParam String path,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        try {
            // Decode the base64 encoded path
            String decodedPath = new String(Base64.getDecoder().decode(path));
            if (!isAuthorized(token)) {
                return unauthorized();
            }
            Path filePath = resolveAllowed(Paths.get(decodedPath));
            if (filePath == null) {
                // Same answer for "outside roots" and "missing": do not reveal file existence
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Access denied"));
            }
            
            logger.info("Serving file content for: {}", decodedPath);
            
            // Security checks
            if (!Files.exists(filePath)) {
                return ResponseEntity.notFound().build();
            }
            
            if (!Files.isRegularFile(filePath)) {
                return ResponseEntity.badRequest().body(Map.of("error", "Path is not a regular file"));
            }
            
            // Check if file is readable
            if (!Files.isReadable(filePath)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "File is not readable"));
            }
            
            // Get file info
            long fileSize = Files.size(filePath);
            String fileName = filePath.getFileName().toString();
            String mimeType = Files.probeContentType(filePath);
            
            // Default to text/plain if MIME type cannot be determined
            if (mimeType == null) {
                mimeType = "text/plain";
            }
            
            logger.debug("File info - Name: {}, Size: {}, MIME: {}", fileName, fileSize, mimeType);
            
            // Always return JSON for UI consumption
            String content;
            try {
                if (mimeType.startsWith("text/")) {
                    // For text files, read the actual content
                    content = Files.readString(filePath);
                    // Limit content size to prevent memory issues
                    if (content.length() > 50000) {
                        content = content.substring(0, 50000) + "\n\n... [Content truncated at 50,000 characters]";
                    }
                } else if (mimeType.equals("application/pdf")) {
                    // For PDFs, return metadata only since rendering PDF content as text
                    // in the browser isn't very useful
                    content = "[PDF Content - " + fileSize + " bytes - Click 'Download' to view the PDF file]";
                } else {
                    // For other binary files, return a message
                    content = "[Binary File - " + mimeType + " - " + fileSize + " bytes - Click 'Download' to view the file]";
                }
                
                Map<String, Object> response = new HashMap<>();
                response.put("fileName", fileName);
                response.put("filePath", decodedPath);
                response.put("fileSize", fileSize);
                response.put("mimeType", mimeType);
                response.put("content", content);
                response.put("isTextFile", mimeType.startsWith("text/"));
                response.put("isPdfFile", mimeType.equals("application/pdf"));
                response.put("isBinaryFile", !mimeType.startsWith("text/") && !mimeType.equals("application/pdf"));
                
                return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(response);
                    
            } catch (IOException e) {
                logger.error("Failed to read file content: {}", decodedPath, e);
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Failed to read file content: " + e.getMessage()));
            }
            
        } catch (IllegalArgumentException e) {
            logger.warn("Invalid base64 encoded path: {}", path);
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid path encoding"));
        } catch (Exception e) {
            logger.error("Error serving file content for path: {}", path, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("error", "Internal server error: " + e.getMessage()));
        }
    }
    
    /**
     * Gets file information without content
     * 
     * @param encodedPath Base64 encoded file path
     * @return File metadata
     */
    @GetMapping("/info")
    public ResponseEntity<?> getFileInfo(@RequestParam String path,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        try {
            String decodedPath = new String(Base64.getDecoder().decode(path));
            if (!isAuthorized(token)) {
                return unauthorized();
            }
            Path filePath = resolveAllowed(Paths.get(decodedPath));
            if (filePath == null) {
                // Same answer for "outside roots" and "missing": do not reveal file existence
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Access denied"));
            }
            
            logger.info("Getting file info for: {}", decodedPath);
            
            if (!Files.exists(filePath)) {
                return ResponseEntity.notFound().build();
            }
            
            if (!Files.isRegularFile(filePath)) {
                return ResponseEntity.badRequest().body(Map.of("error", "Path is not a regular file"));
            }
            
            long fileSize = Files.size(filePath);
            String fileName = filePath.getFileName().toString();
            String mimeType = Files.probeContentType(filePath);
            
            if (mimeType == null) {
                mimeType = "application/octet-stream";
            }
            
            Map<String, Object> response = new HashMap<>();
            response.put("fileName", fileName);
            response.put("filePath", decodedPath);
            response.put("fileSize", fileSize);
            response.put("mimeType", mimeType);
            response.put("lastModified", Files.getLastModifiedTime(filePath).toString());
            
            return ResponseEntity.ok(response);
            
        } catch (IllegalArgumentException e) {
            logger.warn("Invalid base64 encoded path: {}", path);
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid path encoding"));
        } catch (Exception e) {
            logger.error("Error getting file info for path: {}", path, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("error", "Internal server error: " + e.getMessage()));
        }
    }
    
    /**
     * Downloads a file as binary content
     * 
     * @param encodedPath Base64 encoded file path
     * @return File as downloadable resource
     */
    @GetMapping("/download")
    public ResponseEntity<?> downloadFile(@RequestParam String path,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        try {
            String decodedPath = new String(Base64.getDecoder().decode(path));
            if (!isAuthorized(token)) {
                return unauthorized();
            }
            Path filePath = resolveAllowed(Paths.get(decodedPath));
            if (filePath == null) {
                // Same answer for "outside roots" and "missing": do not reveal file existence
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Access denied"));
            }
            
            logger.info("Downloading file: {}", decodedPath);
            
            // Security checks
            if (!Files.exists(filePath)) {
                return ResponseEntity.notFound().build();
            }
            
            if (!Files.isRegularFile(filePath)) {
                return ResponseEntity.badRequest().body(Map.of("error", "Path is not a regular file"));
            }
            
            if (!Files.isReadable(filePath)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "File is not readable"));
            }
            
            String fileName = filePath.getFileName().toString();
            String mimeType = Files.probeContentType(filePath);
            
            if (mimeType == null) {
                mimeType = "application/octet-stream";
            }
            
            Resource resource = new FileSystemResource(filePath);
            
            return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                .contentType(MediaType.parseMediaType(mimeType))
                .body(resource);
                
        } catch (IllegalArgumentException e) {
            logger.warn("Invalid base64 encoded path for download: {}", path);
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid path encoding"));
        } catch (Exception e) {
            logger.error("Error downloading file for path: {}", path, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("error", "Internal server error: " + e.getMessage()));
        }
    }
}
