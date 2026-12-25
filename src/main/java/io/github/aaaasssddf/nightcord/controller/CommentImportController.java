package io.github.aaaasssddf.nightcord.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import io.github.aaaasssddf.nightcord.dto.ErrorResponse;
import io.github.aaaasssddf.nightcord.service.CommentImportService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

@RestController
public class CommentImportController {
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private final ObjectReader reader;
    private final CommentImportParser parser;
    private final CommentImportService service;

    public CommentImportController(ObjectMapper json, CommentImportParser parser, CommentImportService service) {
        this.reader = json.readerFor(JsonNode.class)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        this.parser = parser;
        this.service = service;
    }

    @PostMapping(path = "/api/admin/imports/comments", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> importComments(HttpServletRequest request) throws IOException {
        byte[] data = request.getInputStream().readNBytes(MAX_BYTES + 1);
        if (data.length > MAX_BYTES) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(new ErrorResponse("Import exceeds 4 MiB"));
        }
        try {
            return ResponseEntity.ok(service.execute(parser.parse(reader.readValue(data))));
        } catch (JsonProcessingException malformed) {
            throw new IllegalArgumentException("Invalid JSON import");
        }
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("Import conflicts with existing data. No changes committed."));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorResponse> databaseFailure() {
        return ResponseEntity.internalServerError().body(new ErrorResponse("Import failed. No changes committed."));
    }
}
