package com.localinvoice.intake;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Recognises a PDF by its content, because a file name can say anything. */
public final class PdfSignature {

    /** PDF readers accept the marker anywhere in the first 1024 bytes. */
    private static final int SEARCH_LENGTH = 1024;

    private PdfSignature() {
    }

    public static boolean isPresentIn(Path file) throws IOException {
        try (InputStream input = Files.newInputStream(file)) {
            return isPresentIn(input.readNBytes(SEARCH_LENGTH));
        }
    }

    public static boolean isPresentIn(byte[] content) {
        int length = Math.min(content.length, SEARCH_LENGTH);
        return new String(content, 0, length, StandardCharsets.ISO_8859_1).contains("%PDF-");
    }
}
