package com.localinvoice.validation;

import java.util.List;
import java.util.SortedMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The rows of one invoice: its fields, its items and its issues. The caller keeps the document's status in step. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class InvoiceStore {

    private static final int MAX_ISSUE_TEXT = 500;

    private final JdbcClient jdbc;

    InvoiceStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Removes values from an earlier run. The runs themselves stay. */
    public void clear(long clientId, long documentId) {
        for (String table : new String[] {"invoice_line", "validation_issue"}) {
            jdbc.sql("DELETE FROM " + table + " WHERE client_id = :client AND invoice_id IN "
                            + "(SELECT id FROM invoice WHERE client_id = :client AND document_id = :document)")
                    .param("client", clientId).param("document", documentId).update();
        }
        jdbc.sql("DELETE FROM invoice WHERE client_id = ? AND document_id = ?")
                .params(clientId, documentId).update();
    }

    public void insert(long clientId, long documentId, InvoiceValues invoice, List<Issue> issues,
            String status) {
        long invoiceId = bindFields(jdbc.sql("""
                INSERT INTO invoice
                    (client_id, document_id, supplier_gstin, supplier_name, buyer_gstin, invoice_number, invoice_date,
                     place_of_supply, taxable_value, cgst, sgst, igst, cess, round_off, total,
                     financial_year, status)
                VALUES (:client, :document, :gstin, :name, :buyer, :number, :date, :place, :taxable, :cgst, :sgst,
                        :igst, :cess, :roundOff, :total, :year, :status)
                RETURNING id
                """)
                .param("client", clientId)
                .param("document", documentId), invoice)
                .param("status", status)
                .query(Long.class).single();
        int lineNumber = 1;
        for (InvoiceValues.Line line : invoice.lines()) {
            insertLine(clientId, invoiceId, lineNumber, line);
            lineNumber++;
        }
        insertIssues(clientId, invoiceId, issues);
    }

    /** Saves a reviewer's values, unless another tab has saved since this version was read. */
    public boolean update(long clientId, long invoiceId, int version, InvoiceValues invoice,
            SortedMap<Integer, InvoiceValues.Line> lines, String status) {
        int updated = bindFields(jdbc.sql("""
                UPDATE invoice
                SET supplier_gstin = :gstin, supplier_name = :name, buyer_gstin = :buyer, invoice_number = :number,
                    invoice_date = :date, place_of_supply = :place, taxable_value = :taxable, cgst = :cgst,
                    sgst = :sgst, igst = :igst, cess = :cess, round_off = :roundOff, total = :total,
                    financial_year = :year, status = :status, version = version + 1, updated_at = now()
                WHERE client_id = :client AND id = :invoice AND version = :version
                """)
                .param("client", clientId)
                .param("invoice", invoiceId)
                .param("version", version), invoice)
                .param("status", status)
                .update();
        if (updated == 0) {
            return false;
        }
        jdbc.sql("DELETE FROM invoice_line WHERE client_id = ? AND invoice_id = ?")
                .params(clientId, invoiceId).update();
        lines.forEach((number, line) -> insertLine(clientId, invoiceId, number, line));
        return true;
    }

    private static JdbcClient.StatementSpec bindFields(JdbcClient.StatementSpec statement, InvoiceValues invoice) {
        return statement
                .param("gstin", invoice.supplierGstin())
                .param("name", invoice.supplierName())
                .param("buyer", invoice.buyerGstin())
                .param("number", invoice.invoiceNumber())
                .param("date", invoice.invoiceDate())
                .param("place", invoice.placeOfSupply())
                .param("taxable", invoice.amounts().taxableValue())
                .param("cgst", invoice.amounts().cgst())
                .param("sgst", invoice.amounts().sgst())
                .param("igst", invoice.amounts().igst())
                .param("cess", invoice.amounts().cess())
                .param("roundOff", invoice.amounts().roundOff())
                .param("total", invoice.amounts().total())
                .param("year", invoice.financialYear());
    }

    private void insertLine(long clientId, long invoiceId, int lineNumber, InvoiceValues.Line line) {
        jdbc.sql("""
                INSERT INTO invoice_line
                    (client_id, invoice_id, line_number, description, hsn_sac, quantity, rate,
                     taxable_value, gst_rate, cgst, sgst, igst)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(clientId, invoiceId, lineNumber, line.description(), line.hsnSac(), line.quantity(),
                        line.rate(), line.taxableValue(), line.gstRate(), line.cgst(), line.sgst(), line.igst())
                .update();
    }

    public void insertIssues(long clientId, long invoiceId, List<Issue> issues) {
        for (Issue issue : issues) {
            jdbc.sql("""
                    INSERT INTO validation_issue
                        (client_id, invoice_id, rule_code, severity, field, expected, actual)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """)
                    .params(clientId, invoiceId, issue.rule().name(), issue.severity().name(), issue.field(),
                            shorten(issue.expected()), shorten(issue.actual()))
                    .update();
        }
    }

    private static String shorten(String text) {
        if (text == null || text.length() <= MAX_ISSUE_TEXT) {
            return text;
        }
        return text.substring(0, MAX_ISSUE_TEXT);
    }
}
