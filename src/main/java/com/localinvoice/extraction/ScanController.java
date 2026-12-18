package com.localinvoice.extraction;

import com.localinvoice.intake.DocumentService;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Shows what the app can see in a PDF. It helps explain a wrong result while developing. */
@RestController
public class ScanController {

    public record ScanView(
            Set<String> gstins,
            Set<String> invalidGstins,
            Set<String> invoiceNumbers,
            Set<LocalDate> dates,
            List<BigDecimal> amounts,
            String text) {
    }

    private final DocumentService documents;

    public ScanController(DocumentService documents) {
        this.documents = documents;
    }

    /** Scans on request, because the result follows from the file and would only go stale if stored. */
    @GetMapping("/api/clients/{clientId}/documents/{documentId}/scan")
    public ScanView scan(@PathVariable long clientId, @PathVariable long documentId) throws IOException {
        Path file = documents.file(clientId, documentId).file();
        byte[] content = Files.readAllBytes(file);
        PdfText pdf;
        try {
            pdf = PdfText.read(content);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "This file cannot be read as a PDF.");
        }
        PatternScan scan = PatternScan.of(pdf.text());
        return new ScanView(scan.gstins(), scan.invalidGstins(), scan.invoiceNumbers(), scan.dates(),
                scan.amountsLargestFirst(), pdf.text());
    }
}
