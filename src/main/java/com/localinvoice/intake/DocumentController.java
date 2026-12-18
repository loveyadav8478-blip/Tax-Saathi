package com.localinvoice.intake;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/clients/{clientId}")
public class DocumentController {

    private final DocumentService documents;

    public DocumentController(DocumentService documents) {
        this.documents = documents;
    }

    @PostMapping("/periods/{periodId}/documents")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public List<UploadResult> upload(@PathVariable long clientId, @PathVariable long periodId,
            @RequestParam("files") List<MultipartFile> files) throws IOException {
        return documents.upload(clientId, periodId, files);
    }

    @GetMapping("/periods/{periodId}/documents")
    public List<DocumentView> list(@PathVariable long clientId, @PathVariable long periodId,
            @RequestParam(required = false) DocumentStatus status) {
        return documents.list(clientId, periodId, status);
    }

    @GetMapping("/periods/{periodId}/summary")
    public Map<DocumentStatus, Long> summary(@PathVariable long clientId, @PathVariable long periodId) {
        return documents.summary(clientId, periodId);
    }

    /** Only real PDFs open in the browser. Anything else is downloaded, so it cannot run as a page. */
    @GetMapping("/documents/{documentId}/file")
    public ResponseEntity<Resource> file(@PathVariable long clientId, @PathVariable long documentId)
            throws IOException {
        DocumentService.StoredDocument document = documents.file(clientId, documentId);
        boolean pdf = PdfSignature.isPresentIn(document.file());
        ContentDisposition disposition = (pdf ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(document.filename(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .contentType(pdf ? MediaType.APPLICATION_PDF : MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(document.file()));
    }

    @PostMapping("/documents/{documentId}/reprocess")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public DocumentView reprocess(@PathVariable long clientId, @PathVariable long documentId) {
        return documents.reprocess(clientId, documentId);
    }
}
