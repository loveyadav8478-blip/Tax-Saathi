package com.localinvoice.extraction;

import com.localinvoice.AppProperties;
import com.localinvoice.intake.PdfSignature;
import com.localinvoice.intake.UnsupportedReason;
import com.localinvoice.validation.InvoiceValues;
import com.localinvoice.validation.Issue;
import java.io.IOException;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Reads one PDF, without saving anything. The app and the benchmark share it, so the benchmark
 * measures what the app really does.
 */
@Component
public class Extractor {

    /**
     * Either a reason why the file cannot be read, or the values with the doubts about them.
     *
     * @param pageCount null when the file could not be opened
     */
    public record Outcome(Integer pageCount, UnsupportedReason unsupportedReason, PdfText pdf,
            InvoiceValues values, List<Issue> doubts, JsonNode rawOutput, Duration duration) {

        /** Fields with a known problem, which the rules do not also report as missing. */
        public Set<String> doubtedFields() {
            Set<String> fields = new HashSet<>();
            for (Issue issue : doubts) {
                fields.add(issue.field());
            }
            return fields;
        }
    }

    private final InvoiceReader reader;

    Extractor(InvoiceReader reader) {
        this.reader = reader;
    }

    /** For the benchmark, which needs one reader for each model. */
    public static Extractor with(ChatModel model, AppProperties properties) throws IOException {
        return new Extractor(new InvoiceReader(new ModelClient(model, properties), properties));
    }

    public Outcome extract(byte[] content, String clientGstin) {
        if (!PdfSignature.isPresentIn(content)) {
            return unsupported(null, UnsupportedReason.NOT_A_PDF);
        }
        PdfText pdf;
        try {
            pdf = PdfText.read(content);
        } catch (IOException e) {
            return unsupported(null, UnsupportedReason.DAMAGED);
        }
        if (pdf.passwordProtected()) {
            return unsupported(null, UnsupportedReason.PASSWORD_PROTECTED);
        }
        if (pdf.pageCount() == 0) {
            return unsupported(null, UnsupportedReason.NO_PAGES);
        }
        if (!pdf.hasTextLayer()) {
            return unsupported(pdf.pageCount(), UnsupportedReason.SCANNED);
        }
        Optional<UnsupportedReason> problem = DocumentTypeCheck.findProblem(pdf);
        if (problem.isPresent()) {
            return unsupported(pdf.pageCount(), problem.get());
        }
        long start = System.nanoTime();
        InvoiceReader.Reading reading = reader.read(pdf);
        Duration duration = Duration.ofNanos(System.nanoTime() - start);
        ExtractedInvoice resolved = DisagreementResolver.resolve(pdf, clientGstin, reading.invoice());
        return new Outcome(pdf.pageCount(), null, pdf, resolved.values(), resolved.issues(), reading.rawOutput(),
                duration);
    }

    private static Outcome unsupported(Integer pageCount, UnsupportedReason reason) {
        return new Outcome(pageCount, reason, null, null, List.of(), null, Duration.ZERO);
    }
}
