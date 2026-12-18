package com.localinvoice.validation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Runs every rule, including the one that needs the client's other invoices. */
@Service
public class InvoiceValidator {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);

    private record Books(String gstin, String period) {
    }

    private record OtherInvoice(String filename, String period) {
    }

    private final JdbcClient jdbc;

    public InvoiceValidator(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Issue> validate(long clientId, long documentId, InvoiceValues invoice,
            Predicate<BigDecimal> amountIsPrinted, Set<String> alreadyReported) {
        Books books = jdbc.sql("""
                SELECT client.gstin, filing_period.period
                FROM document
                JOIN client ON client.id = document.client_id
                JOIN filing_period ON filing_period.client_id = document.client_id
                                  AND filing_period.id = document.filing_period_id
                WHERE document.client_id = ? AND document.id = ?
                """).params(clientId, documentId).query(Books.class).single();
        GstRules.Context context = new GstRules.Context(books.gstin(), YearMonth.parse(books.period()),
                LocalDate.now(), amountIsPrinted);
        List<Issue> issues = new ArrayList<>(GstRules.check(invoice, context, alreadyReported));
        findDuplicate(clientId, documentId, invoice).ifPresent(other -> issues.add(Issue.error(
                Issue.Rule.DUPLICATE, "invoiceNumber", "an invoice that is not in the books yet",
                invoice.invoiceNumber() + " is also in " + other.filename() + " ("
                        + YearMonth.parse(other.period()).format(MONTH) + ")")));
        return issues;
    }

    /**
     * Looks through every month of the client. The key matches the index uq_invoice_approved. The
     * earlier upload is the original unless the later one is approved, so two copies never block each other.
     * A file that is left out does not count.
     */
    private Optional<OtherInvoice> findDuplicate(long clientId, long documentId, InvoiceValues invoice) {
        if (invoice.supplierGstin() == null || invoice.invoiceNumber() == null || invoice.invoiceDate() == null) {
            return Optional.empty();
        }
        return jdbc.sql("""
                SELECT document.filename, filing_period.period
                FROM invoice
                JOIN document ON document.client_id = invoice.client_id AND document.id = invoice.document_id
                JOIN filing_period ON filing_period.client_id = document.client_id
                                  AND filing_period.id = document.filing_period_id
                WHERE invoice.client_id = :client AND invoice.document_id <> :document
                  AND invoice.status <> 'LEFT_OUT'
                  AND (invoice.document_id < :document OR invoice.status IN ('APPROVED', 'EXPORTED'))
                  AND invoice.supplier_gstin = :supplier AND invoice.financial_year = :year
                  AND replace(upper(invoice.invoice_number), ' ', '') = replace(upper(:number), ' ', '')
                ORDER BY invoice.id LIMIT 1
                """)
                .param("client", clientId)
                .param("document", documentId)
                .param("supplier", invoice.supplierGstin())
                .param("year", invoice.financialYear())
                .param("number", invoice.invoiceNumber())
                .query(OtherInvoice.class).optional();
    }
}
