package com.localinvoice.extraction;

import com.localinvoice.AppProperties;
import com.localinvoice.validation.Issue;
import com.localinvoice.validation.Issue.Rule;
import com.localinvoice.validation.Issue.Severity;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Asks the model about one invoice: first the invoice as a whole, then the items page by page.
 * An answer with problems gets one second chance, with the problems quoted.
 */
@Component
class InvoiceReader {

    /** Invoice text has many digits and short words, so a token covers few characters. */
    private static final double CHARACTERS_PER_TOKEN = 2.2;
    private static final int HEADER_ANSWER_TOKENS = 600;
    private static final int LINES_ANSWER_TOKENS = 2500;
    private static final int MAX_QUOTED_PROBLEMS = 5;
    private static final Pattern COLUMN_GAP = Pattern.compile(" {3,}");

    /**
     * @param rawOutput everything the model said, including a rejected first attempt
     */
    record Reading(ExtractedInvoice invoice, JsonNode rawOutput) {
    }

    private record Attempt<T>(T answer, String text, List<String> problems) {
    }

    private final ModelClient model;
    private final String headerPrompt;
    private final String linesPrompt;
    private final int contextTokens;
    private final JsonMapper json = new JsonMapper();

    InvoiceReader(ModelClient model, AppProperties properties) throws IOException {
        this.model = model;
        this.contextTokens = properties.extraction().contextTokens();
        String version = properties.extraction().promptVersion();
        this.headerPrompt = loadPrompt(version + "-header.txt");
        this.linesPrompt = loadPrompt(version + "-lines.txt");
    }

    Reading read(PdfText pdf) {
        ArrayNode log = json.createArrayNode();
        List<Issue> issues = new ArrayList<>();
        List<String> pages = withoutCopies(pdf.pages());

        String headerText = pages.size() == 1 ? pages.getFirst() : pages.getFirst() + "\n" + pages.getLast();
        Optional<RawInvoice.Header> header = ask("header", headerPrompt, withColumnMarks(headerText), HEADER_ANSWER_TOKENS,
                RawInvoice.Header.class, answer -> headerProblems(answer, pdf), log, issues);

        List<RawInvoice.Line> lines = new ArrayList<>();
        for (int i = 0; i < pages.size(); i++) {
            ask("page " + (i + 1), linesPrompt, withoutColumnGaps(pages.get(i)), LINES_ANSWER_TOKENS, RawInvoice.Page.class,
                    answer -> List.of(), log, issues).ifPresent(page -> lines.addAll(page.lines()));
        }

        ExtractedInvoice invoice = InvoiceAssembler.assemble(pdf, header.orElse(emptyHeader()), lines);
        issues.addAll(invoice.issues());
        return new Reading(new ExtractedInvoice(invoice.values(), List.copyOf(issues)), log);
    }

    private <T extends Record> Optional<T> ask(String question, String prompt, String text, int answerTokens,
            Class<T> answerType, Function<T, List<String>> check, ArrayNode log, List<Issue> issues) {
        String fullPrompt = prompt.replace("{text}", text);
        // Ollama silently drops the start of a prompt that is too long, so refuse it here.
        if (fullPrompt.length() / CHARACTERS_PER_TOKEN + answerTokens > contextTokens) {
            issues.add(new Issue(Rule.MODEL_ANSWER, Severity.ERROR, question, "a shorter page",
                    text.length() + " characters"));
            return Optional.empty();
        }
        List<Message> messages = new ArrayList<>();
        messages.add(new UserMessage(fullPrompt));
        Attempt<T> first = attempt(question, messages, answerType, check, log);
        if (first.problems().isEmpty()) {
            return Optional.of(first.answer());
        }

        messages.add(new AssistantMessage(first.text()));
        messages.add(new UserMessage("Your answer has these problems:\n- "
                + String.join("\n- ", first.problems().stream().limit(MAX_QUOTED_PROBLEMS).toList())
                + "\nRead the invoice text again and give the complete corrected answer."));
        Attempt<T> second = attempt(question, messages, answerType, check, log);

        boolean useSecond = second.answer() != null
                && (first.answer() == null || second.problems().size() <= first.problems().size());
        Attempt<T> best = useSecond ? second : first;
        if (best.answer() == null) {
            issues.add(new Issue(Rule.MODEL_ANSWER, Severity.ERROR, question, "a complete answer",
                    String.join("; ", best.problems())));
        }
        return Optional.ofNullable(best.answer());
    }

    private <T extends Record> Attempt<T> attempt(String question, List<Message> messages, Class<T> answerType,
            Function<T, List<String>> check, ArrayNode log) {
        ModelClient.Answer answer = model.ask(messages, answerType);
        ObjectNode entry = log.addObject().put("question", question);
        if (answer.cutOff()) {
            entry.put("answer", answer.text());
            return new Attempt<>(null, answer.text(), List.of("The answer was too long and was cut off."));
        }
        try {
            JsonNode node = AnswerFormat.parse(answer.text());
            entry.set("answer", node);
            T parsed = AnswerFormat.toRecord(node, answerType);
            return new Attempt<>(parsed, answer.text(), check.apply(parsed));
        } catch (JacksonException e) {
            entry.put("answer", answer.text());
            return new Attempt<>(null, answer.text(), List.of("It is not valid JSON: " + e.getOriginalMessage()));
        }
    }

    /** Only the fields that every tax invoice must have. Amounts are judged later, by arithmetic. */
    private static List<String> headerProblems(RawInvoice.Header header, PdfText pdf) {
        List<String> problems = new ArrayList<>();
        checkPrinted("supplierName", header.supplierName(), pdf, problems);
        checkPrinted("supplierGstin", header.supplierGstin(), pdf, problems);
        checkPrinted("invoiceNumber", header.invoiceNumber(), pdf, problems);
        checkPrinted("invoiceDate", header.invoiceDate(), pdf, problems);
        boolean totalPrinted = PrintedValue.amount(header.total() == null ? "" : header.total())
                .filter(pdf::containsAmount).isPresent();
        if (!totalPrinted) {
            problems.add("total is \"" + header.total() + "\", which is not an amount printed on the invoice.");
        }
        return problems;
    }

    private static void checkPrinted(String field, String value, PdfText pdf, List<String> problems) {
        if (value == null || value.isBlank()) {
            problems.add(field + " is empty, but every tax invoice has one.");
        } else if (!pdf.containsPhrase(value)) {
            problems.add(field + " is \"" + value + "\", which is not printed on the invoice.");
        }
    }

    /**
     * Many invoices are printed three times in one PDF, for the buyer, the transporter and the
     * supplier. Reading every copy would count each item three times.
     */
    static List<String> withoutCopies(List<String> pages) {
        Set<String> seen = new HashSet<>();
        List<String> distinct = new ArrayList<>();
        for (String page : pages) {
            String content = page.replaceAll("(?im)^.*\\b(ORIGINAL|DUPLICATE|TRIPLICATE|QUADRUPLICATE|EXTRA COPY)\\b.*$", "")
                    .replaceAll("(?i)page\\s*:?\\s*[0-9]+\\s*(of|/)\\s*[0-9]+", "")
                    .replaceAll("\\s+", "");
            if (seen.add(content)) {
                distinct.add(page);
            }
        }
        return distinct;
    }

    /** Keeps a seller and a customer printed side by side apart. */
    private static String withColumnMarks(String text) {
        return COLUMN_GAP.matcher(text).replaceAll(" | ");
    }

    /** In tables the marks do harm: Phi-4 Mini then takes a quantity for a rate. */
    private static String withoutColumnGaps(String text) {
        return COLUMN_GAP.matcher(text).replaceAll(" ");
    }

    private static RawInvoice.Header emptyHeader() {
        return new RawInvoice.Header("", "", "", "", "", "", "", "", "", "", "", "", "");
    }

    private static String loadPrompt(String file) throws IOException {
        return new ClassPathResource("prompts/" + file).getContentAsString(StandardCharsets.UTF_8)
                .replace("\r\n", "\n");
    }
}
