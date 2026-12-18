package com.localinvoice.export;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ExportController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ExportService export;

    public ExportController(ExportService export) {
        this.export = export;
    }

    /** A POST, because it marks invoices as exported. Any web page could trigger a GET with an image tag. */
    @PostMapping("/api/clients/{clientId}/periods/{periodId}/export.xlsx")
    public ResponseEntity<byte[]> export(@PathVariable long clientId, @PathVariable long periodId)
            throws IOException {
        ExportService.ExportedFile file = export.export(clientId, periodId);
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.filename(), StandardCharsets.UTF_8).build().toString())
                .body(file.content());
    }
}
