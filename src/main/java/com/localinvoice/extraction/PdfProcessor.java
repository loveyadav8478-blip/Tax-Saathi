package com.localinvoice.extraction;

import com.localinvoice.clients.ClientService;
import com.localinvoice.intake.DocumentProcessor;
import com.localinvoice.intake.DocumentStatus;
import com.localinvoice.validation.InvoiceStore;
import com.localinvoice.validation.InvoiceValidator;
import com.localinvoice.validation.Issue;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Reads and checks one queued file. The status comes from the rules alone, never from the model's
 * own opinion of its answer.
 */
@Component
class PdfProcessor implements DocumentProcessor {

    private final Extractor extractor;
    private final ClientService clients;
    private final InvoiceValidator validator;
    private final ExtractionStore store;
    private final InvoiceStore invoices;

    PdfProcessor(Extractor extractor, ClientService clients, InvoiceValidator validator, ExtractionStore store,
            InvoiceStore invoices) {
        this.extractor = extractor;
        this.clients = clients;
        this.validator = validator;
        this.store = store;
        this.invoices = invoices;
    }

    @Override
    public Result process(long clientId, long documentId, Path file) throws IOException {
        // A disk problem throws here and is worth retrying. A damaged PDF is not, so it gets a reason.
        byte[] content = Files.readAllBytes(file);
        Extractor.Outcome outcome = extractor.extract(content, clients.requireClient(clientId).gstin());
        if (outcome.unsupportedReason() != null) {
            // Also removes values left from a run before the file was refused.
            return Result.unsupported(outcome.pageCount(), outcome.unsupportedReason(), invoices::clear);
        }
        List<Issue> issues = new ArrayList<>(outcome.doubts());
        issues.addAll(validator.validate(clientId, documentId, outcome.values(), outcome.pdf()::containsAmount,
                outcome.doubtedFields()));
        DocumentStatus status = issues.stream().anyMatch(Issue::isError)
                ? DocumentStatus.NEEDS_REVIEW : DocumentStatus.CLEAN;
        ExtractedInvoice checked = new ExtractedInvoice(outcome.values(), List.copyOf(issues));
        return Result.read(status, outcome.pageCount(), (client, document) ->
                store.save(client, document, outcome.rawOutput(), outcome.duration(), checked, status));
    }
}
