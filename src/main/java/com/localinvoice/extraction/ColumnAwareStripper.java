package com.localinvoice.extraction;

import java.io.IOException;
import java.util.List;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * Keeps wide gaps visible. PDFBox writes one space between two words however far apart they are, so
 * a seller and a customer printed side by side look like one name.
 */
class ColumnAwareStripper extends PDFTextStripper {

    /** Written in addition to the normal space, so a gap is always three spaces or more. */
    private static final String GAP = "  ";

    /** A normal space is about a quarter of the font size. Justified text stretches it a little. */
    private static final float GAP_IN_FONT_SIZES = 1.2f;

    private TextPosition previous;

    ColumnAwareStripper() {
        // Sorting by position keeps each table row on one line.
        setSortByPosition(true);
        // PDFBox follows the computer. The model must see the same text on Windows and on Linux.
        setLineSeparator("\n");
        setPageEnd("\n");
    }

    @Override
    protected void writeString(String text, List<TextPosition> positions) throws IOException {
        StringBuilder spaced = new StringBuilder();
        boolean startsAfterGap = false;
        boolean hasGapInside = false;
        for (TextPosition position : positions) {
            boolean blank = position.getUnicode().isBlank();
            if (!blank && isFarFromPrevious(position)) {
                startsAfterGap |= spaced.toString().isBlank();
                hasGapInside |= !spaced.toString().isBlank();
                spaced.append(GAP);
            }
            spaced.append(position.getUnicode());
            if (!blank) {
                previous = position;
            }
        }
        // Some PDFs store a seller and a customer as one piece of text with a jump in the middle.
        // Otherwise PDFBox's own text is better, because it also repairs accents and ligatures.
        String result = hasGapInside ? spaced.toString() : startsAfterGap ? GAP + text : text;
        super.writeString(result, positions);
    }

    private boolean isFarFromPrevious(TextPosition position) {
        if (previous == null) {
            return false;
        }
        float previousEnd = previous.getXDirAdj() + previous.getWidthDirAdj();
        return position.getXDirAdj() - previousEnd > GAP_IN_FONT_SIZES * previous.getFontSizeInPt();
    }

    @Override
    protected void writeLineSeparator() throws IOException {
        previous = null;
        super.writeLineSeparator();
    }
}
