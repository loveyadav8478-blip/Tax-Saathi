package com.localinvoice;

import static org.assertj.core.api.Assertions.assertThat;

import com.localinvoice.extraction.PdfText;
import com.localinvoice.validation.States;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Rules about the files of the project that no compiler checks. */
class RepositoryTest {

    private static final List<String> FOLDERS = List.of("src", "samples", "docs", "frontend/src", "scripts");
    private static final Pattern GSTIN =
            Pattern.compile("(?<![0-9A-Z])[0-9]{2}([A-Z]{5})([0-9]{4})[A-Z][0-9A-Z]Z[0-9A-Z](?![0-9A-Z])");
    private static final Pattern ORDER_NUMBER = Pattern.compile("(?<![0-9-])[0-9]{3}-[0-9]{7}-[0-9]{7}(?![0-9-])");
    private static final Pattern MARKETPLACE_INVOICE = Pattern.compile("\\bMKT-[0-9]{6,}");
    private static final Pattern INDIAN_MOBILE = Pattern.compile("(?<![0-9.])(?:\\+91[ -]?)?[6-9][0-9]{9}(?![0-9.])");
    /** Ten digits in a row inside a hash are no phone number. */
    private static final Pattern FILE_HASH = Pattern.compile("\\b[0-9a-f]{64}\\b");
    /** The example in public GSTIN documentation. GstinTest needs a checksum that this project did not compute. */
    private static final String PUBLISHED_EXAMPLE = "27AAPFU09";
    private static final List<String> INVENTED_ORDER_NUMBERS = List.of("123-4567890-1234567", "900-1122334-5566778");

    /** Real invoices hold personal data. An invented GSTIN has one repeated letter and zeros: 32AAAAA0000A1ZB. */
    @Test
    void holdsNoDataFromRealInvoices() throws IOException {
        List<String> findings = new ArrayList<>();
        for (String folder : FOLDERS) {
            if (Files.notExists(Path.of(folder))) {
                continue;
            }
            try (Stream<Path> files = Files.walk(Path.of(folder))) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    for (String value : realData(textOf(file))) {
                        findings.add(file + ": " + value);
                    }
                }
            }
        }
        assertThat(findings).as("Replace these with invented values, such as 32AAAAA0000A1ZB").isEmpty();
    }

    @Test
    void recognisesRealDataWhenItSeesIt() {
        assertThat(realData("GSTIN 27QWERT1234A1Z5, order 987-1234567-7654321, MKT-123456789, call 9876543210")).hasSize(4);
        assertThat(realData("32AAAAA0000A1ZB " + INVENTED_ORDER_NUMBERS + " 1234567890")).isEmpty();
    }

    /** The screen cannot read the Java list, so this keeps the two the same. */
    @Test
    void screenKnowsTheSameStatesAsTheServer() throws IOException {
        Matcher entry = Pattern.compile("\\[\"([0-9]{2})\", \"([^\"]+)\"]")
                .matcher(Files.readString(Path.of("frontend", "src", "states.ts")));
        List<String> onScreen = new ArrayList<>();
        while (entry.find()) {
            onScreen.add(entry.group(1) + "-" + entry.group(2));
        }
        assertThat(onScreen).containsExactlyInAnyOrderElementsOf(States.all());
    }

    private static List<String> realData(String text) {
        List<String> found = new ArrayList<>();
        Matcher gstin = GSTIN.matcher(text);
        while (gstin.find()) {
            boolean invented = gstin.group(1).chars().distinct().count() == 1 && gstin.group(2).equals("0000");
            if (!invented && !gstin.group().startsWith(PUBLISHED_EXAMPLE)) {
                found.add(gstin.group());
            }
        }
        for (Pattern pattern : List.of(ORDER_NUMBER, MARKETPLACE_INVOICE, INDIAN_MOBILE)) {
            pattern.matcher(text).results().map(result -> result.group())
                    .filter(value -> !INVENTED_ORDER_NUMBERS.contains(value)).forEach(found::add);
        }
        return found;
    }

    private static String textOf(Path file) throws IOException {
        byte[] content = Files.readAllBytes(file);
        boolean isThisTest = file.endsWith("RepositoryTest.java");
        if (isThisTest) {
            return "";
        }
        // Stored uploads have no extension, so the content tells what a file is.
        String text = new String(content, StandardCharsets.UTF_8);
        return text.startsWith("%PDF-") ? PdfText.read(content).text() : FILE_HASH.matcher(text).replaceAll("");
    }
}
