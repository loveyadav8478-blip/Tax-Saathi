package com.localinvoice.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CaptionsTest {

    @ParameterizedTest
    @CsvSource({"HSN:84713010, 84713010", "(1) Service Accounting Code: 998319, 998319", "HSN/SAC Code : 9405, 9405",
            "HSN 9405 12, ", "HSN Qty: 12, ", "SAC: 123456789, "})
    void findsCodesOnlyAfterACaptionWithAColon(String text, String code) {
        assertThat(Captions.itemCodes(PdfText.ofPages(text))).isEqualTo(code == null
                ? java.util.Set.of() : java.util.Set.of(code));
    }

    @Test
    void doesNotTakeThePlaceOfDelivery() {
        assertThat(Captions.placeOfSupply(PdfText.ofPages("Place of supply: KERALA\nPlace of delivery: TAMIL NADU")))
                .contains("32");
        assertThat(Captions.placeOfSupply(PdfText.ofPages("Place of Supply : 33 Tamil Nadu   Page 1"))).contains("33");
        assertThat(Captions.placeOfSupply(PdfText.ofPages("Place of supply: KERALA\nPlace of supply: GOA"))).isEmpty();
    }
}
