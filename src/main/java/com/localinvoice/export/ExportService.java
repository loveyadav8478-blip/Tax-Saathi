package com.localinvoice.export;

import com.localinvoice.clients.Client;
import com.localinvoice.clients.ClientService;
import com.localinvoice.clients.FilingPeriod;
import com.localinvoice.intake.DocumentStatus;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Turns the approved invoices of one month into an Excel file. */
@Service
public class ExportService {

    public record ExportedFile(String filename, byte[] content) {
    }

    private record OmittedFile(String filename, DocumentStatus status, String unsupportedReason, int errorCount) {
    }

    private final JdbcClient jdbc;
    private final ClientService clients;

    public ExportService(JdbcClient jdbc, ClientService clients) {
        this.jdbc = jdbc;
        this.clients = clients;
    }

    /**
     * Every export holds the whole month, so a lost file can be made again. An exported invoice can no
     * longer change, so every copy of the register agrees.
     */
    @Transactional(rollbackFor = IOException.class)
    public ExportedFile export(long clientId, long periodId) throws IOException {
        Client client = clients.requireClient(clientId);
        FilingPeriod period = clients.requirePeriod(clientId, periodId);
        // The same lock as the review screen takes, so an invoice cannot be reopened half way.
        jdbc.sql("""
                SELECT id FROM document WHERE client_id = ? AND filing_period_id = ? ORDER BY id FOR UPDATE
                """).params(clientId, periodId).query(Long.class).list();
        List<PurchaseRegister.Invoice> invoices = findInvoices(clientId, periodId);
        if (invoices.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "There is nothing to export yet. Approve at least one invoice first.");
        }
        PurchaseRegister register = new PurchaseRegister(client.name(), client.gstin(), period.period(), invoices,
                findItems(clientId, periodId), findOmitted(clientId, periodId));
        byte[] content = RegisterWorkbook.write(register);
        markExported(clientId, periodId);
        return new ExportedFile(filename(client, period), content);
    }

    private List<PurchaseRegister.Invoice> findInvoices(long clientId, long periodId) {
        return jdbc.sql("""
                SELECT invoice_date, invoice_number, supplier_name, supplier_gstin, place_of_supply, taxable_value,
                       igst, cgst, sgst, cess, round_off, total, filename,
                       document.status = 'EXPORTED' AS exported_before
                FROM invoice
                JOIN document ON document.client_id = invoice.client_id AND document.id = invoice.document_id
                WHERE document.client_id = ? AND filing_period_id = ? AND document.status IN ('APPROVED', 'EXPORTED')
                ORDER BY invoice_date, supplier_name, invoice_number, invoice.id
                """).params(clientId, periodId).query(PurchaseRegister.Invoice.class).list();
    }

    private List<PurchaseRegister.Item> findItems(long clientId, long periodId) {
        return jdbc.sql("""
                SELECT invoice_date, invoice_number, supplier_name, supplier_gstin, description, hsn_sac, quantity,
                       rate, line.taxable_value, line.gst_rate, line.igst, line.cgst, line.sgst
                FROM invoice_line line
                JOIN invoice ON invoice.client_id = line.client_id AND invoice.id = line.invoice_id
                JOIN document ON document.client_id = invoice.client_id AND document.id = invoice.document_id
                WHERE document.client_id = ? AND filing_period_id = ? AND document.status IN ('APPROVED', 'EXPORTED')
                ORDER BY invoice_date, supplier_name, invoice_number, invoice.id, line_number
                """).params(clientId, periodId).query(PurchaseRegister.Item.class).list();
    }

    private List<PurchaseRegister.Omitted> findOmitted(long clientId, long periodId) {
        return jdbc.sql("""
                SELECT filename, document.status, unsupported_reason,
                       (SELECT count(*) FROM validation_issue
                        JOIN invoice ON invoice.client_id = validation_issue.client_id
                                    AND invoice.id = validation_issue.invoice_id
                        WHERE invoice.client_id = document.client_id AND invoice.document_id = document.id
                          AND severity = 'ERROR' AND NOT resolved) AS error_count
                FROM document
                WHERE client_id = ? AND filing_period_id = ? AND status NOT IN ('APPROVED', 'EXPORTED')
                ORDER BY id
                """).params(clientId, periodId).query(OmittedFile.class).list().stream()
                .map(file -> new PurchaseRegister.Omitted(file.filename(), reason(file)))
                .toList();
    }

    private static String reason(OmittedFile file) {
        return switch (file.status()) {
            case UPLOADED, QUEUED, EXTRACTING -> "The app has not read it yet.";
            case CLEAN -> "It waits for approval.";
            case NEEDS_REVIEW -> "It has " + file.errorCount() + (file.errorCount() == 1 ? " problem." : " problems.");
            case UNSUPPORTED -> "The app cannot read it: " + file.unsupportedReason();
            case LEFT_OUT -> "It was left out by the reviewer.";
            case APPROVED, EXPORTED -> throw new IllegalStateException("An approved invoice is in the register");
        };
    }

    private void markExported(long clientId, long periodId) {
        jdbc.sql("""
                UPDATE invoice SET status = 'EXPORTED', version = version + 1, updated_at = now()
                FROM document
                WHERE document.client_id = invoice.client_id AND document.id = invoice.document_id
                  AND document.client_id = ? AND filing_period_id = ? AND invoice.status = 'APPROVED'
                """).params(clientId, periodId).update();
        jdbc.sql("""
                UPDATE document SET status = 'EXPORTED'
                WHERE client_id = ? AND filing_period_id = ? AND status = 'APPROVED'
                """).params(clientId, periodId).update();
    }

    /** Keeps letters of every script, and drops what Windows does not allow in a file name. */
    private static String filename(Client client, FilingPeriod period) {
        String name = client.name().replaceAll("[^\\p{L}\\p{M}\\p{N} _-]", " ").replaceAll("\\s+", " ").strip();
        String shortName = name.length() > 80 ? name.substring(0, 80).strip() : name;
        return ("Purchase register " + period.period() + " " + shortName).strip() + ".xlsx";
    }
}
