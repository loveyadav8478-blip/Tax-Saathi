package com.localinvoice.validation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GstinTest {

    /** The example GSTIN widely used in GST documentation. */
    private static final String VALID = "27AAPFU0939F1ZV";

    @Test
    void acceptsCorrectChecksum() {
        assertThat(Gstin.isValid(VALID)).isTrue();
    }

    @Test
    void rejectsMisreadCharacters() {
        assertThat(Gstin.isValid("27AAPFU0989F1ZV")).isFalse();
        assertThat(Gstin.isValid("27AAPFU0939F1Z5")).isFalse();
    }

    @Test
    void rejectsWrongShape() {
        assertThat(Gstin.isValid(null)).isFalse();
        assertThat(Gstin.isValid("")).isFalse();
        assertThat(Gstin.isValid("27AAPFU0939F1Z")).isFalse();
        assertThat(Gstin.isValid("27aapfu0939f1zv")).isFalse();
    }
}
