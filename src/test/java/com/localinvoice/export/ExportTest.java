package com.localinvoice.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.localinvoice.PostgresTestConfiguration;
import com.localinvoice.clients.ClientService;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class ExportTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private ClientService clients;

    private long client;
    private long period;

    @BeforeEach
    void openMonth() {
        jdbc.sql("TRUNCATE client CASCADE").update();
        client = clients.createClient("A/B: Traders", "32AAAAA0000A1ZB").id();
        period = clients.openPeriod(client, YearMonth.of(2026, 12)).id();
    }

    @Test
    void writesNumbersDatesAndTotals() throws Exception {
        add("b.pdf", "APPROVED", "B-2", "2026-12-05", "100000.10", "-0.40");
        add("a.pdf", "APPROVED", "007", "2026-12-01", "0.20", null);
        MockHttpServletResponse response = export(client, period, 200);
        assertThat(response.getHeader(HttpHeaders.CONTENT_DISPOSITION))
                .contains("Purchase%20register%202026-12%20A%20B%20Traders.xlsx");

        Sheet sheet = open(response).getSheet("Purchase register");
        assertThat(texts(sheet, 0)).containsExactly("Purchase register, December 2026");
        assertThat(texts(sheet, 1)).containsExactly("A/B: Traders, GSTIN 32AAAAA0000A1ZB");
        DataFormatter shown = new DataFormatter();
        Row first = sheet.getRow(4);
        assertThat(first.getCell(0).getLocalDateTimeCellValue().toLocalDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(first.getCell(1).getStringCellValue()).isEqualTo("007");
        assertThat(first.getCell(4).getStringCellValue()).isEqualTo("32-Kerala");
        assertThat(first.getCell(5).getNumericCellValue()).isEqualTo(0.20);
        assertThat(first.getCell(10)).isNull();
        assertThat(shown.formatCellValue(first.getCell(0))).isEqualTo("01/12/2026");

        assertThat(shown.formatCellValue(sheet.getRow(5).getCell(10))).isEqualTo("-0.40");
        assertThat(sheet.getRow(6).getCell(10).getCellStyle().getDataFormatString()).isEqualTo("#,##0.00");

        Cell total = sheet.getRow(6).getCell(5);
        assertThat(total.getCellFormula()).isEqualTo("SUBTOTAL(109,F5:F6)");
        assertThat(total.getNumericCellValue()).isEqualTo(100000.30);
        assertThat(open(response).getSheet("Items").getRow(4).getCell(5).getStringCellValue()).isEqualTo("0910");
    }

    @Test
    void writesTextFromAnInvoiceAsText() throws Exception {
        add("a.pdf", "APPROVED", "=1+1", "2026-12-01", "1.00", null);
        Cell number = open(export(client, period, 200)).getSheet("Purchase register").getRow(4).getCell(1);
        assertThat(number.getCellType()).isEqualTo(CellType.STRING);
        assertThat(number.getStringCellValue()).isEqualTo("=1+1");
    }

    @Test
    void repeatsTheWholeMonthAndMarksWhatIsNew() throws Exception {
        add("a.pdf", "APPROVED", "A-1", "2026-12-01", "1.00", null);
        assertThat(earlierExport(export(client, period, 200))).containsExactly("No");
        assertThat(statuses()).containsExactly("EXPORTED EXPORTED");

        add("b.pdf", "APPROVED", "B-1", "2026-12-02", "1.00", null);
        assertThat(earlierExport(export(client, period, 200))).containsExactly("Yes", "No");
        assertThat(earlierExport(export(client, period, 200))).containsExactly("Yes", "Yes");
    }

    @Test
    void listsEveryFileThatIsNotIncluded() throws Exception {
        add("a.pdf", "APPROVED", "A-1", "2026-12-01", "1.00", null);
        long problem = add("b.pdf", "NEEDS_REVIEW", "B-1", "2026-12-02", "1.00", null);
        jdbc.sql("INSERT INTO validation_issue (client_id, invoice_id, rule_code, severity) VALUES (?, ?, 'X', 'ERROR')")
                .params(client, problem).update();
        add("c.pdf", "CLEAN", "C-1", "2026-12-02", "1.00", null);
        add("d.pdf", "LEFT_OUT", "D-1", "2026-12-02", "1.00", null);
        Sheet sheet = open(export(client, period, 200)).getSheet("Not included");
        assertThat(texts(sheet, 4)).containsExactly("b.pdf", "It has 1 problem.");
        assertThat(texts(sheet, 5)).containsExactly("c.pdf", "It waits for approval.");
        assertThat(texts(sheet, 6)).containsExactly("d.pdf", "It was left out by the reviewer.");
        assertThat(statuses()).containsExactly("EXPORTED EXPORTED", "NEEDS_REVIEW NEEDS_REVIEW", "CLEAN CLEAN",
                "LEFT_OUT LEFT_OUT");
    }

    @Test
    void refusesAnEmptyExportAndAnotherClientsMonth() throws Exception {
        add("a.pdf", "CLEAN", "A-1", "2026-12-01", "1.00", null);
        export(client, period, 409);
        long other = clients.createClient("Other", "29CCCCC0000C1ZG").id();
        export(other, period, 404);
        mockMvc.perform(get("/api/clients/" + client + "/periods/" + period + "/export.xlsx"))
                .andExpect(status().isMethodNotAllowed());
    }

    private long add(String filename, String status, String number, String date, String taxable, String roundOff) {
        long document = jdbc.sql("""
                INSERT INTO document (client_id, filing_period_id, filename, storage_path, sha256, status)
                VALUES (?, ?, ?, 'x', repeat(md5(?), 2), ?) RETURNING id
                """).params(client, period, filename, filename, status).query(Long.class).single();
        long invoice = jdbc.sql("""
                INSERT INTO invoice (client_id, document_id, supplier_gstin, supplier_name, invoice_number,
                                     invoice_date, place_of_supply, taxable_value, round_off, financial_year, status)
                VALUES (?, ?, '32BBBBB0000B1Z2', 'Sample', ?, ?::date, '32', ?, ?, '2026-27', ?) RETURNING id
                """).params(client, document, number, date, new BigDecimal(taxable),
                        roundOff == null ? null : new BigDecimal(roundOff), status).query(Long.class).single();
        jdbc.sql("INSERT INTO invoice_line (client_id, invoice_id, line_number, hsn_sac) VALUES (?, ?, 1, '0910')")
                .params(client, invoice).update();
        return invoice;
    }

    private MockHttpServletResponse export(long clientId, long periodId, int expectedStatus) throws Exception {
        return mockMvc.perform(post("/api/clients/" + clientId + "/periods/" + periodId + "/export.xlsx"))
                .andExpect(status().is(expectedStatus)).andReturn().getResponse();
    }

    private List<String> statuses() {
        return jdbc.sql("""
                SELECT document.status || ' ' || invoice.status
                FROM document JOIN invoice ON invoice.document_id = document.id ORDER BY document.id
                """).query(String.class).list();
    }

    private static Workbook open(MockHttpServletResponse response) throws IOException {
        return new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()));
    }

    private static List<String> earlierExport(MockHttpServletResponse response) throws IOException {
        Sheet sheet = open(response).getSheet("Purchase register");
        List<String> answers = new ArrayList<>();
        for (int row = 4; row < sheet.getLastRowNum(); row++) {
            answers.add(sheet.getRow(row).getCell(12).getStringCellValue());
        }
        return answers;
    }

    private static List<String> texts(Sheet sheet, int rowNumber) {
        List<String> texts = new ArrayList<>();
        sheet.getRow(rowNumber).forEach(cell -> texts.add(cell.getStringCellValue()));
        return texts;
    }
}
