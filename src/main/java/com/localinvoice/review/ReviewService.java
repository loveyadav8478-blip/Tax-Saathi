package com.localinvoice.review;

import com.localinvoice.extraction.PdfText;
import com.localinvoice.intake.DocumentService;
import com.localinvoice.intake.DocumentStatus;
import com.localinvoice.validation.InvoiceStore;
import com.localinvoice.validation.InvoiceValidator;
import com.localinvoice.validation.InvoiceValues;
import com.localinvoice.validation.InvoiceValues.Line;
import com.localinvoice.validation.Issue;
import com.localinvoice.validation.Issue.Rule;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * What a person does with an invoice after the app has read it. Every change is checked by the same
 * rules as the model's answer, and the value before the change is kept.
 */
@Service
@Transactional
public class ReviewService {

    private static final Pattern LINE_POSITION = Pattern.compile("^lines\\[([0-9]+)]");

    private record LockedDocument(long documentId, DocumentStatus status, String periodStatus) {
    }

    private record StoredIssue(long id, Rule ruleCode, String field) {
    }

    private final JdbcClient jdbc;
    private final DocumentService documents;
    private final InvoiceValidator validator;
    private final InvoiceStore store;

    public ReviewService(JdbcClient jdbc, DocumentService documents, InvoiceValidator validator, InvoiceStore store) {
        this.jdbc = jdbc;
        this.documents = documents;
        this.validator = validator;
        this.store = store;
    }

    @Transactional(readOnly = true)
    public InvoiceView view(long clientId, long invoiceId) {
        InvoiceView.Invoice invoice = jdbc.sql("""
                SELECT id, document_id, supplier_gstin, supplier_name, buyer_gstin, invoice_number, invoice_date,
                       place_of_supply, taxable_value, cgst, sgst, igst, cess, round_off, total, financial_year,
                       status, version
                FROM invoice WHERE client_id = ? AND id = ?
                """).params(clientId, invoiceId).query(InvoiceView.Invoice.class).optional()
                .orElseThrow(ReviewService::notFound);
        List<InvoiceView.Line> lines = jdbc.sql("""
                SELECT line_number, description, hsn_sac, quantity, rate, taxable_value, gst_rate, cgst, sgst, igst
                FROM invoice_line WHERE client_id = ? AND invoice_id = ? ORDER BY line_number
                """).params(clientId, invoiceId).query(InvoiceView.Line.class).list();
        List<InvoiceView.Issue> issues = jdbc.sql("""
                SELECT id, rule_code, severity, field, expected, actual
                FROM validation_issue WHERE client_id = ? AND invoice_id = ? AND NOT resolved
                ORDER BY severity, id
                """).params(clientId, invoiceId)
                .query((row, index) -> new InvoiceView.Issue(row.getLong("id"), row.getString("rule_code"),
                        row.getString("severity"), row.getString("field"), row.getString("expected"),
                        row.getString("actual"), Rule.valueOf(row.getString("rule_code")).isAboutReading()))
                .list();
        List<InvoiceView.Correction> corrections = jdbc.sql("""
                SELECT DISTINCT ON (field_path) field_path AS field, ai_value, corrected_value
                FROM field_correction WHERE client_id = ? AND invoice_id = ?
                ORDER BY field_path, id DESC
                """).params(clientId, invoiceId).query(InvoiceView.Correction.class).list().stream()
                .filter(correction -> !Objects.equals(correction.aiValue(), correction.correctedValue()))
                .toList();
        InvoiceView.Run run = jdbc.sql("""
                SELECT model_name, prompt_version, duration_ms
                FROM extraction_run WHERE client_id = ? AND document_id = ? ORDER BY id DESC LIMIT 1
                """).params(clientId, invoice.documentId()).query(InvoiceView.Run.class).single();
        return new InvoiceView(invoice, lines, issues, corrections, run);
    }

    public void correct(long clientId, long invoiceId, InvoiceEdit edit) {
        edit.requireComplete();
        LockedDocument document = lock(clientId, invoiceId);
        requireOpen(document);

        InvoiceView current = view(clientId, invoiceId);
        requireVersion(current, edit.version());
        SortedMap<Integer, Line> oldLines = linesOf(current);
        SortedMap<Integer, Line> newLines = numberLines(clientId, invoiceId, oldLines, edit.lines());
        InvoiceValues oldValues = valuesOf(current, oldLines);
        InvoiceValues newValues = edit.toValues(List.copyOf(newLines.values()));

        List<FieldChanges.Change> changes = FieldChanges.between(oldValues, oldLines, newValues, newLines);
        saveCorrections(clientId, invoiceId, changes);
        settleDoubts(clientId, invoiceId, changes, newLines.keySet(),
                edit.checkedIssues() == null ? List.of() : edit.checkedIssues());

        PdfText pdf = readPdf(clientId, document.documentId());
        store.insertIssues(clientId, invoiceId, findTypingMistakes(newValues, changes, pdf));
        save(clientId, invoiceId, document.documentId(), edit.version(), newValues, newLines, pdf);
    }

    /** Checks again first, because another invoice may have been approved since this one was read. */
    public void approve(long clientId, long invoiceId, Integer version) {
        LockedDocument document = lock(clientId, invoiceId);
        requireOpen(document);
        InvoiceView current = view(clientId, invoiceId);
        requireVersion(current, version);
        SortedMap<Integer, Line> lines = linesOf(current);
        save(clientId, invoiceId, document.documentId(), version, valuesOf(current, lines), lines,
                readPdf(clientId, document.documentId()));
        List<String> problems = jdbc.sql("""
                SELECT field || ': expected ' || coalesce(expected, '') FROM validation_issue
                WHERE client_id = ? AND invoice_id = ? AND severity = 'ERROR' AND NOT resolved ORDER BY id
                """).params(clientId, invoiceId).query(String.class).list();
        if (!problems.isEmpty()) {
            throw conflict("Not approved, because " + (problems.size() == 1 ? "a problem is" : "problems are")
                    + " left. " + String.join("; ", problems));
        }
        try {
            setStatus(clientId, document.documentId(), DocumentStatus.APPROVED);
        } catch (DuplicateKeyException e) {
            throw conflict("Not approved, because the same invoice is already approved.");
        }
    }

    /** Takes back an approval made by mistake. After the export it is too late. */
    public void reopen(long clientId, long invoiceId, Integer version) {
        LockedDocument document = lock(clientId, invoiceId);
        requireUnlockedPeriod(document);
        if (document.status() != DocumentStatus.APPROVED) {
            throw conflict("Only an approved invoice can be reopened.");
        }
        InvoiceView current = view(clientId, invoiceId);
        requireVersion(current, version);
        SortedMap<Integer, Line> lines = linesOf(current);
        save(clientId, invoiceId, document.documentId(), version, valuesOf(current, lines), lines,
                readPdf(clientId, document.documentId()));
    }

    /** For a second copy, or an invoice that is not the client's. Nothing is deleted. */
    public void leaveOut(long clientId, long documentId) {
        LockedDocument document = lockDocument(clientId, documentId);
        requireUnlockedPeriod(document);
        switch (document.status()) {
            case CLEAN, NEEDS_REVIEW, UNSUPPORTED -> setStatus(clientId, documentId, DocumentStatus.LEFT_OUT);
            case LEFT_OUT -> throw conflict("This file is already left out.");
            case APPROVED -> throw conflict("This invoice is approved. Reopen it first.");
            case EXPORTED -> throw conflict("This invoice is already exported.");
            case UPLOADED, QUEUED, EXTRACTING -> throw conflict("Wait until the app has read this file.");
        }
    }

    /** The books may have changed in the meantime, so the rules run again. */
    public void putBack(long clientId, long documentId) {
        LockedDocument document = lockDocument(clientId, documentId);
        requireUnlockedPeriod(document);
        if (document.status() != DocumentStatus.LEFT_OUT) {
            throw conflict("This file is not left out.");
        }
        Optional<Long> invoiceId = jdbc.sql("SELECT id FROM invoice WHERE client_id = ? AND document_id = ?")
                .params(clientId, documentId).query(Long.class).optional();
        if (invoiceId.isEmpty()) {
            setStatus(clientId, documentId, DocumentStatus.UNSUPPORTED);
            return;
        }
        InvoiceView current = view(clientId, invoiceId.get());
        SortedMap<Integer, Line> lines = linesOf(current);
        save(clientId, invoiceId.get(), documentId, current.invoice().version(), valuesOf(current, lines), lines,
                readPdf(clientId, documentId));
    }

    /** Runs every rule on the values, and stores the values, the new issues and the status that follows. */
    private void save(long clientId, long invoiceId, long documentId, int version, InvoiceValues values,
            SortedMap<Integer, Line> lines, PdfText pdf) {
        List<StoredIssue> doubts = new ArrayList<>();
        for (StoredIssue issue : openIssues(clientId, invoiceId)) {
            if (issue.ruleCode().isAboutReading()) {
                doubts.add(issue);
            } else {
                jdbc.sql("DELETE FROM validation_issue WHERE client_id = ? AND id = ?")
                        .params(clientId, issue.id()).update();
            }
        }
        List<Integer> numbers = List.copyOf(lines.keySet());
        Set<String> alreadyReported = new HashSet<>();
        for (StoredIssue doubt : doubts) {
            alreadyReported.add(numberToPosition(doubt.field(), numbers));
        }
        List<Issue> issues = new ArrayList<>();
        for (Issue issue : validator.validate(clientId, documentId, values, pdf::containsAmount, alreadyReported)) {
            issues.add(new Issue(issue.rule(), issue.severity(), positionToNumber(issue.field(), numbers),
                    issue.expected(), issue.actual()));
        }
        store.insertIssues(clientId, invoiceId, issues);

        boolean hasErrors = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM validation_issue
                               WHERE client_id = ? AND invoice_id = ? AND severity = 'ERROR' AND NOT resolved)
                """).params(clientId, invoiceId).query(Boolean.class).single();
        DocumentStatus status = hasErrors ? DocumentStatus.NEEDS_REVIEW : DocumentStatus.CLEAN;
        if (!store.update(clientId, invoiceId, version, values, lines, status.name())) {
            throw staleVersion();
        }
        setStatus(clientId, documentId, status);
    }

    private void setStatus(long clientId, long documentId, DocumentStatus status) {
        jdbc.sql("UPDATE invoice SET status = ? WHERE client_id = ? AND document_id = ?")
                .params(status.name(), clientId, documentId).update();
        jdbc.sql("UPDATE document SET status = ? WHERE client_id = ? AND id = ?")
                .params(status.name(), clientId, documentId).update();
    }

    /** The document row is the lock, the same one that "Process again" takes. */
    private LockedDocument lock(long clientId, long invoiceId) {
        long documentId = jdbc.sql("SELECT document_id FROM invoice WHERE client_id = ? AND id = ?")
                .params(clientId, invoiceId).query(Long.class).optional().orElseThrow(ReviewService::notFound);
        return lockDocument(clientId, documentId);
    }

    private LockedDocument lockDocument(long clientId, long documentId) {
        return jdbc.sql("""
                SELECT document.id AS document_id, document.status, filing_period.status AS period_status
                FROM document
                JOIN filing_period ON filing_period.client_id = document.client_id
                                  AND filing_period.id = document.filing_period_id
                WHERE document.client_id = ? AND document.id = ?
                FOR UPDATE OF document
                """).params(clientId, documentId).query(LockedDocument.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "This client has no such document."));
    }

    private static void requireOpen(LockedDocument document) {
        requireUnlockedPeriod(document);
        switch (document.status()) {
            case CLEAN, NEEDS_REVIEW -> { }
            case APPROVED -> throw conflict("This invoice is approved. Reopen it to change it.");
            case EXPORTED -> throw conflict("This invoice is already exported.");
            case LEFT_OUT -> throw conflict("This invoice is left out. Put it back to change it.");
            default -> throw conflict("This invoice is being read again. Wait until that is done.");
        }
    }

    private static void requireUnlockedPeriod(LockedDocument document) {
        if (document.periodStatus().equals("LOCKED")) {
            throw conflict("This month is locked.");
        }
    }

    private static void requireVersion(InvoiceView current, Integer version) {
        if (version == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The version is required.");
        }
        if (current.invoice().version() != version) {
            throw staleVersion();
        }
    }

    /** An item keeps its number for good, so the history of "lines[3]" always means the same item. */
    private SortedMap<Integer, Line> numberLines(long clientId, long invoiceId, SortedMap<Integer, Line> oldLines,
            List<InvoiceEdit.LineEdit> edits) {
        int highest = jdbc.sql("""
                SELECT coalesce(max(CAST(substring(field_path FROM '^lines\\[([0-9]+)\\]') AS INTEGER)), 0)
                FROM field_correction WHERE client_id = ? AND invoice_id = ?
                """).params(clientId, invoiceId).query(Integer.class).single();
        if (!oldLines.isEmpty()) {
            highest = Math.max(highest, oldLines.lastKey());
        }
        SortedMap<Integer, Line> lines = new TreeMap<>();
        for (InvoiceEdit.LineEdit edit : edits) {
            Integer number = edit.lineNumber();
            if (number == null) {
                highest++;
                number = highest;
            } else if (!oldLines.containsKey(number) || lines.containsKey(number)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "There is no item " + number + ".");
            }
            lines.put(number, edit.toLine("Item " + number));
        }
        return lines;
    }

    private void saveCorrections(long clientId, long invoiceId, List<FieldChanges.Change> changes) {
        for (FieldChanges.Change change : changes) {
            // A second correction still points back to the value before the first one.
            List<InvoiceView.Correction> first = jdbc.sql("""
                    SELECT field_path AS field, ai_value, corrected_value FROM field_correction
                    WHERE client_id = ? AND invoice_id = ? AND field_path = ? ORDER BY id LIMIT 1
                    """).params(clientId, invoiceId, change.field()).query(InvoiceView.Correction.class).list();
            String aiValue = first.isEmpty() ? change.before() : first.getFirst().aiValue();
            jdbc.sql("""
                    INSERT INTO field_correction (client_id, invoice_id, field_path, ai_value, corrected_value)
                    VALUES (?, ?, ?, ?, ?)
                    """).params(clientId, invoiceId, change.field(), aiValue, change.after()).update();
        }
    }

    /** A doubt about the reading ends when the person changes the value, confirms it or removes the item. */
    private void settleDoubts(long clientId, long invoiceId, List<FieldChanges.Change> changes,
            Set<Integer> lineNumbers, List<Long> checkedIssues) {
        Set<String> changed = new HashSet<>();
        for (FieldChanges.Change change : changes) {
            changed.add(change.field());
        }
        for (StoredIssue issue : openIssues(clientId, invoiceId)) {
            if (!issue.ruleCode().isAboutReading()) {
                continue;
            }
            Matcher line = LINE_POSITION.matcher(issue.field());
            boolean removed = line.find() && !lineNumbers.contains(Integer.valueOf(line.group(1)));
            if (removed || changed.contains(issue.field()) || checkedIssues.contains(issue.id())) {
                jdbc.sql("UPDATE validation_issue SET resolved = TRUE WHERE client_id = ? AND id = ?")
                        .params(clientId, issue.id()).update();
            }
        }
    }

    private List<StoredIssue> openIssues(long clientId, long invoiceId) {
        return jdbc.sql("""
                SELECT id, rule_code, coalesce(field, '') AS field FROM validation_issue
                WHERE client_id = ? AND invoice_id = ? AND NOT resolved ORDER BY id
                """).params(clientId, invoiceId).query(StoredIssue.class).list();
    }

    /** The person has the last word, so a value that is not in the PDF is only a warning. */
    private static List<Issue> findTypingMistakes(InvoiceValues values, List<FieldChanges.Change> changes,
            PdfText pdf) {
        List<Issue> issues = new ArrayList<>();
        for (FieldChanges.Change change : changes) {
            boolean printed = switch (change.field()) {
                case "supplierGstin", "buyerGstin", "invoiceNumber" -> pdf.containsText(orEmpty(change.after()));
                case "invoiceDate" -> values.invoiceDate() == null || pdf.containsDate(values.invoiceDate());
                case "total" -> values.amounts().total() == null || pdf.containsAmount(values.amounts().total());
                default -> true;
            };
            if (!printed) {
                issues.add(Issue.warning(Rule.NOT_IN_DOCUMENT, change.field(), "a value printed in the PDF",
                        change.after()));
            }
        }
        return issues;
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private PdfText readPdf(long clientId, long documentId) {
        try {
            return PdfText.read(Files.readAllBytes(documents.file(clientId, documentId).file()));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the stored PDF", e);
        }
    }

    /** The rules count items from 1. The screen and the history use the item's own number. */
    private static String positionToNumber(String field, List<Integer> numbers) {
        Matcher line = LINE_POSITION.matcher(field);
        if (!line.find()) {
            return field;
        }
        return "lines[" + numbers.get(Integer.parseInt(line.group(1)) - 1) + "]" + field.substring(line.end());
    }

    private static String numberToPosition(String field, List<Integer> numbers) {
        Matcher line = LINE_POSITION.matcher(field);
        if (!line.find()) {
            return field;
        }
        return "lines[" + (numbers.indexOf(Integer.valueOf(line.group(1))) + 1) + "]" + field.substring(line.end());
    }

    private static SortedMap<Integer, Line> linesOf(InvoiceView view) {
        SortedMap<Integer, Line> lines = new TreeMap<>();
        for (InvoiceView.Line line : view.lines()) {
            lines.put(line.lineNumber(), new Line(line.description(), line.hsnSac(), line.quantity(), line.rate(),
                    line.taxableValue(), line.gstRate(), line.cgst(), line.sgst(), line.igst()));
        }
        return lines;
    }

    private static InvoiceValues valuesOf(InvoiceView view, SortedMap<Integer, Line> lines) {
        InvoiceView.Invoice invoice = view.invoice();
        return new InvoiceValues(invoice.supplierGstin(), invoice.supplierName(), invoice.buyerGstin(),
                invoice.invoiceNumber(), invoice.invoiceDate(), invoice.placeOfSupply(),
                new InvoiceValues.Amounts(invoice.taxableValue(), invoice.cgst(), invoice.sgst(), invoice.igst(),
                        invoice.cess(), invoice.roundOff(), invoice.total()),
                List.copyOf(lines.values()));
    }

    private static ResponseStatusException staleVersion() {
        return conflict("This invoice was changed in another tab. Load it again to see the new values.");
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "This client has no such invoice.");
    }
}
