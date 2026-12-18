package com.localinvoice.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;
import org.junit.jupiter.api.Test;

class ColumnAwareStripperTest {

    /** Amazon writes the seller, a space and the customer as one piece of text with a jump in it. */
    @Test
    void showsAGapInsideOnePieceOfText() throws IOException {
        assertThat(textOf("Sample Shop ", -15_000f, "A. Customer")).isEqualTo("Sample Shop   A. Customer");
    }

    @Test
    void leavesNormalAndStretchedSpacesAlone() throws IOException {
        assertThat(textOf("Sample Shop ", 0f, "Private Limited")).isEqualTo("Sample Shop Private Limited");
        assertThat(textOf("Sample Shop ", -500f, "Private Limited")).isEqualTo("Sample Shop Private Limited");
    }

    @Test
    void writesTheSameLineBreaksOnEveryComputer() {
        ColumnAwareStripper stripper = new ColumnAwareStripper();
        assertThat(stripper.getLineSeparator()).isEqualTo("\n");
        assertThat(stripper.getPageEnd()).isEqualTo("\n");
    }

    /** The jump is in thousandths of the font size. Negative moves right. */
    private static String textOf(Object... pieces) throws IOException {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(FontName.HELVETICA), 10);
                content.newLineAtOffset(50, 700);
                content.showTextWithPositioning(pieces);
                content.endText();
            }
            document.save(output);
            return PdfText.read(output.toByteArray()).text().strip();
        }
    }
}
