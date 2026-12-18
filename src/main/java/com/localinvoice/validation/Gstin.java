package com.localinvoice.validation;

import java.util.regex.Pattern;

/** Format and checksum rules for a GSTIN, the 15-character GST registration number. */
public final class Gstin {

    public static final int LENGTH = 15;

    private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final Pattern FORMAT =
            Pattern.compile("[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][0-9A-Z]{3}");

    private Gstin() {
    }

    public static boolean isValid(String gstin) {
        if (gstin == null || !FORMAT.matcher(gstin).matches()) {
            return false;
        }
        return gstin.charAt(14) == checkCharacter(gstin.substring(0, 14));
    }

    public static String stateCode(String gstin) {
        return gstin.substring(0, 2);
    }

    /** Base-36 checksum: weights alternate 1, 2 and each product's two base-36 digits are added. */
    static char checkCharacter(String first14) {
        int sum = 0;
        for (int i = 0; i < first14.length(); i++) {
            int weight = (i % 2 == 0) ? 1 : 2;
            int product = ALPHABET.indexOf(first14.charAt(i)) * weight;
            sum += product / 36 + product % 36;
        }
        return ALPHABET.charAt((36 - sum % 36) % 36);
    }
}
