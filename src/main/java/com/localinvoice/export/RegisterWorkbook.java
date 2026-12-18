package com.localinvoice.export;

import com.localinvoice.validation.States;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Writes the purchase register as an Excel file. Text from an invoice is always written as text, so
 * a supplier named "=1+1" cannot become a formula.
 */
final class RegisterWorkbook {

    /**
     * Groups digits the Indian way, as in 1,23,456.50. A format with conditions can lose the minus
     * sign, so an amount that may be negative gets the plain format.
     */
    private static final String MONEY = "[>=10000000]##\\,##\\,##\\,##0.00;[>=100000]##\\,##\\,##0.00;#,##0.00";
    private static final String SIGNED_MONEY = "#,##0.00";
    private static final int HEADER_ROW = 3;

    private record Column(String title, int width, Kind kind) {
    }

    private enum Kind {
        TEXT,
        DATE,
        MONEY,
        NUMBER
    }

    private static final List<Column> INVOICE_COLUMNS = List.of(
            new Column("Invoice date", 13, Kind.DATE),
            new Column("Invoice number", 20, Kind.TEXT),
            new Column("Supplier", 32, Kind.TEXT),
            new Column("Supplier GSTIN", 19, Kind.TEXT),
            new Column("Place of supply", 17, Kind.TEXT),
            new Column("Taxable value", 16, Kind.MONEY),
            new Column("IGST", 14, Kind.MONEY),
            new Column("CGST", 14, Kind.MONEY),
            new Column("SGST", 14, Kind.MONEY),
            new Column("Cess", 12, Kind.MONEY),
            new Column("Round off", 11, Kind.MONEY),
            new Column("Invoice total", 16, Kind.MONEY),
            new Column("In an earlier export", 19, Kind.TEXT),
            new Column("File", 34, Kind.TEXT));

    private static final List<Column> ITEM_COLUMNS = List.of(
            new Column("Invoice date", 13, Kind.DATE),
            new Column("Invoice number", 20, Kind.TEXT),
            new Column("Supplier", 32, Kind.TEXT),
            new Column("Supplier GSTIN", 19, Kind.TEXT),
            new Column("Description", 44, Kind.TEXT),
            new Column("HSN/SAC", 11, Kind.TEXT),
            new Column("Quantity", 11, Kind.NUMBER),
            new Column("Rate", 14, Kind.MONEY),
            new Column("Taxable value", 16, Kind.MONEY),
            new Column("GST %", 9, Kind.NUMBER),
            new Column("IGST", 14, Kind.MONEY),
            new Column("CGST", 14, Kind.MONEY),
            new Column("SGST", 14, Kind.MONEY));

    private static final List<Column> OMITTED_COLUMNS = List.of(
            new Column("File", 44, Kind.TEXT),
            new Column("Why it is not in the register", 70, Kind.TEXT));

    private final XSSFWorkbook workbook = new XSSFWorkbook();
    private final CellStyle title = workbook.createCellStyle();
    private final CellStyle header = workbook.createCellStyle();
    private final CellStyle numberHeader = workbook.createCellStyle();
    private final CellStyle date = workbook.createCellStyle();
    private final CellStyle money = workbook.createCellStyle();
    private final CellStyle signedMoney = workbook.createCellStyle();
    private final CellStyle signedTotal = workbook.createCellStyle();
    private final CellStyle total = workbook.createCellStyle();

    private RegisterWorkbook() {
        Font large = workbook.createFont();
        large.setBold(true);
        large.setFontHeightInPoints((short) 14);
        title.setFont(large);
        Font bold = workbook.createFont();
        bold.setBold(true);
        for (CellStyle style : List.of(header, numberHeader)) {
            style.setFont(bold);
            style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            style.setBorderBottom(BorderStyle.THIN);
        }
        numberHeader.setAlignment(HorizontalAlignment.RIGHT);
        date.setDataFormat(workbook.createDataFormat().getFormat("dd/mm/yyyy"));
        date.setAlignment(HorizontalAlignment.LEFT);
        money.setDataFormat(workbook.createDataFormat().getFormat(MONEY));
        total.cloneStyleFrom(money);
        total.setFont(bold);
        total.setBorderTop(BorderStyle.THIN);
        total.setBorderBottom(BorderStyle.DOUBLE);
        short signedFormat = workbook.createDataFormat().getFormat(SIGNED_MONEY);
        signedMoney.setDataFormat(signedFormat);
        signedTotal.cloneStyleFrom(total);
        signedTotal.setDataFormat(signedFormat);
    }

    static byte[] write(PurchaseRegister register) throws IOException {
        RegisterWorkbook writer = new RegisterWorkbook();
        try (writer.workbook; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            writer.writeInvoices(register);
            writer.writeItems(register);
            writer.writeOmitted(register);
            writer.workbook.getCreationHelper().createFormulaEvaluator().evaluateAll();
            writer.workbook.write(output);
            return output.toByteArray();
        }
    }

    private void writeInvoices(PurchaseRegister register) {
        Sheet sheet = createSheet("Purchase register", "Purchase register", register, INVOICE_COLUMNS);
        int rowNumber = HEADER_ROW + 1;
        for (PurchaseRegister.Invoice invoice : register.invoices()) {
            writeRow(sheet, rowNumber, INVOICE_COLUMNS, new Object[] {
                    invoice.invoiceDate(), invoice.invoiceNumber(), invoice.supplierName(), invoice.supplierGstin(),
                    invoice.placeOfSupply() == null ? null : States.codeAndName(invoice.placeOfSupply()),
                    invoice.taxableValue(), invoice.igst(), invoice.cgst(), invoice.sgst(), invoice.cess(),
                    invoice.roundOff(), invoice.total(), invoice.exportedBefore() ? "Yes" : "No", invoice.filename()});
            rowNumber++;
        }
        finish(sheet, rowNumber, INVOICE_COLUMNS, List.of("Taxable value", "IGST", "CGST", "SGST", "Cess",
                "Round off", "Invoice total"));
    }

    private void writeItems(PurchaseRegister register) {
        Sheet sheet = createSheet("Items", "Items on the invoices", register, ITEM_COLUMNS);
        int rowNumber = HEADER_ROW + 1;
        for (PurchaseRegister.Item item : register.items()) {
            writeRow(sheet, rowNumber, ITEM_COLUMNS, new Object[] {
                    item.invoiceDate(), item.invoiceNumber(), item.supplierName(), item.supplierGstin(),
                    item.description(), item.hsnSac(), item.quantity(), item.rate(), item.taxableValue(),
                    item.gstRate(), item.igst(), item.cgst(), item.sgst()});
            rowNumber++;
        }
        finish(sheet, rowNumber, ITEM_COLUMNS, List.of("Taxable value", "IGST", "CGST", "SGST"));
    }

    private void writeOmitted(PurchaseRegister register) {
        Sheet sheet = createSheet("Not included", "Files that are not in the register", register, OMITTED_COLUMNS);
        int rowNumber = HEADER_ROW + 1;
        for (PurchaseRegister.Omitted file : register.omitted()) {
            writeRow(sheet, rowNumber, OMITTED_COLUMNS, new Object[] {file.filename(), file.reason()});
            rowNumber++;
        }
        if (register.omitted().isEmpty()) {
            sheet.createRow(rowNumber).createCell(0).setCellValue("None. Every file of this month is included.");
        }
    }

    private Sheet createSheet(String name, String heading, PurchaseRegister register, List<Column> columns) {
        Sheet sheet = workbook.createSheet(name);
        Cell titleCell = sheet.createRow(0).createCell(0);
        String month = YearMonth.parse(register.period())
                .format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH));
        titleCell.setCellValue(heading + ", " + month);
        titleCell.setCellStyle(title);
        sheet.createRow(1).createCell(0).setCellValue(register.clientName() + ", GSTIN " + register.clientGstin());

        Row row = sheet.createRow(HEADER_ROW);
        for (int i = 0; i < columns.size(); i++) {
            Column column = columns.get(i);
            Cell cell = row.createCell(i);
            cell.setCellValue(column.title());
            cell.setCellStyle(isNumeric(column) ? numberHeader : header);
            sheet.setColumnWidth(i, column.width() * 256);
        }
        sheet.createFreezePane(0, HEADER_ROW + 1);
        sheet.getPrintSetup().setLandscape(true);
        sheet.getPrintSetup().setPaperSize(PrintSetup.A4_PAPERSIZE);
        sheet.setFitToPage(true);
        sheet.getPrintSetup().setFitHeight((short) 0);
        sheet.setRepeatingRows(new CellRangeAddress(HEADER_ROW, HEADER_ROW, -1, -1));
        return sheet;
    }

    private static boolean isNumeric(Column column) {
        return column.kind() == Kind.MONEY || column.kind() == Kind.NUMBER;
    }

    /** An unknown value leaves the cell empty, which is not the same as zero. */
    private void writeRow(Sheet sheet, int rowNumber, List<Column> columns, Object[] values) {
        Row row = sheet.createRow(rowNumber);
        for (int i = 0; i < columns.size(); i++) {
            if (values[i] == null) {
                continue;
            }
            Cell cell = row.createCell(i);
            switch (columns.get(i).kind()) {
                case TEXT -> cell.setCellValue((String) values[i]);
                case DATE -> {
                    cell.setCellValue((LocalDate) values[i]);
                    cell.setCellStyle(date);
                }
                case MONEY -> {
                    BigDecimal amount = (BigDecimal) values[i];
                    cell.setCellValue(amount.doubleValue());
                    cell.setCellStyle(amount.signum() < 0 ? signedMoney : money);
                }
                case NUMBER -> cell.setCellValue(((BigDecimal) values[i]).doubleValue());
            }
        }
    }

    /** SUBTOTAL 109 adds only the rows that a filter leaves visible. */
    private void finish(Sheet sheet, int totalRow, List<Column> columns, List<String> summed) {
        if (totalRow == HEADER_ROW + 1) {
            return;
        }
        sheet.setAutoFilter(new CellRangeAddress(HEADER_ROW, totalRow - 1, 0, columns.size() - 1));
        Row row = sheet.createRow(totalRow);
        Cell label = row.createCell(0);
        label.setCellValue("Total");
        label.setCellStyle(total);
        for (int i = 1; i < columns.size(); i++) {
            Cell cell = row.createCell(i);
            cell.setCellStyle(columns.get(i).title().equals("Round off") ? signedTotal : total);
            if (summed.contains(columns.get(i).title())) {
                String letter = CellReference.convertNumToColString(i);
                cell.setCellFormula("SUBTOTAL(109," + letter + (HEADER_ROW + 2) + ":" + letter + totalRow + ")");
            }
        }
    }
}
