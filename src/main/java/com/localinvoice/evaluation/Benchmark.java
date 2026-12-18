package com.localinvoice.evaluation;

import com.localinvoice.AppProperties;
import com.localinvoice.evaluation.Score.Result;
import com.localinvoice.extraction.Extractor;
import com.localinvoice.validation.GstRules;
import com.localinvoice.validation.Issue;
import com.localinvoice.validation.Issue.Rule;
import java.io.IOException;
import java.io.PrintStream;
import java.net.ConnectException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.client.RestClientException;

/**
 * Command-line comparison of local models on the labelled invoices. It uses the app's own reading
 * and checking, but no database. Everything stays on this machine.
 *
 * <p>The folder holds pdfs/NAME.pdf and labels/NAME.json.
 */
public final class Benchmark {

    /** Stands in as the client on invoices that print no buyer GSTIN. It belongs to nobody. */
    private static final String NO_CLIENT = "32AAAAA0000A1ZB";
    private static final String USAGE =
            "Usage: benchmark FOLDER [--models phi4-mini,granite4.2:3b] [--prompts v1,v2]";

    /** Only what is needed to talk to Ollama. It has no stereotype, so the app itself never loads it. */
    @EnableAutoConfiguration(excludeName = {
            "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
            "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"})
    @EnableConfigurationProperties(AppProperties.class)
    static class OllamaOnly {
    }

    private record Invoice(String name, byte[] pdf, InvoiceLabel label) {
    }

    private final Path folder;
    private final ChatModel chatModel;
    private final Map<String, String> digests;
    private final AppProperties properties;
    private final PrintStream out;

    Benchmark(Path folder, ChatModel chatModel, Map<String, String> digests, AppProperties properties,
            PrintStream out) {
        this.folder = folder;
        this.chatModel = chatModel;
        this.digests = digests;
        this.properties = properties;
        this.out = out;
    }

    public static void main(String[] args) throws IOException {
        Map<String, List<String>> options = readOptions(args);
        if (options == null) {
            System.err.println(USAGE);
            System.exit(2);
            return;
        }
        Path folder = Path.of(args[0]);
        if (!Files.isDirectory(folder.resolve("pdfs"))) {
            System.err.println("No pdfs folder in " + folder.toAbsolutePath());
            System.exit(2);
        }
        boolean done;
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(OllamaOnly.class)
                .web(WebApplicationType.NONE).logStartupInfo(false)
                .properties("spring.main.banner-mode=off", "logging.level.root=ERROR").run()) {
            AppProperties properties = context.getBean(AppProperties.class);
            Map<String, String> digests = installedModels(context.getBean(OllamaApi.class));
            Benchmark benchmark = new Benchmark(folder, context.getBean(ChatModel.class), digests, properties,
                    System.out);
            done = benchmark.run(options.getOrDefault("--models", properties.candidateModels()),
                    options.getOrDefault("--prompts", List.of(properties.extraction().promptVersion())));
        } catch (RestClientException e) {
            System.err.println("Ollama could not be reached. Start it, then run this again.");
            done = false;
        }
        System.exit(done ? 0 : 1);
    }

    /** Returns null when the arguments make no sense. */
    private static Map<String, List<String>> readOptions(String[] args) {
        if (args.length == 0 || args.length % 2 == 0 || args[0].startsWith("--")) {
            return null;
        }
        Map<String, List<String>> options = new HashMap<>();
        for (int i = 1; i < args.length; i += 2) {
            if (!args[i].equals("--models") && !args[i].equals("--prompts")) {
                return null;
            }
            options.put(args[i], List.of(args[i + 1].split(",")));
        }
        return options;
    }

    /** Name and digest. Ollama reports "phi4-mini" as "phi4-mini:latest", so both names work. */
    private static Map<String, String> installedModels(OllamaApi ollama) {
        Map<String, String> digests = new HashMap<>();
        for (OllamaApi.Model model : ollama.listModels().models()) {
            digests.put(model.name(), model.digest());
            digests.put(model.name().replaceFirst(":latest$", ""), model.digest());
        }
        return digests;
    }

    boolean run(List<String> models, List<String> promptVersions) throws IOException {
        out.println("Checking the labels first.");
        if (!new LabelChecker(folder, LocalDate.now(), out).checkAll()) {
            out.println("Fix the labels with an ERROR, then run this again. A wrong label makes a right model look wrong.");
            return false;
        }
        List<Invoice> invoices = loadInvoices();
        if (invoices.isEmpty()) {
            out.println("There is no labelled invoice to test with.");
            return false;
        }
        List<Score> scores = new ArrayList<>();
        for (String model : models) {
            if (!digests.containsKey(model)) {
                out.println("\nSkipped " + model + ", because it is not installed. Get it with: ollama pull " + model);
                continue;
            }
            for (String promptVersion : promptVersions) {
                Score score = measure(model, promptVersion, invoices);
                if (score == null) {
                    return false;
                }
                scores.add(score);
            }
        }
        if (scores.isEmpty()) {
            return false;
        }
        writeReports(scores, invoices);
        return true;
    }

    private List<Invoice> loadInvoices() throws IOException {
        List<Invoice> invoices = new ArrayList<>();
        for (String name : LabelChecker.namesIn(folder.resolve("pdfs"), ".pdf")) {
            Path labelFile = folder.resolve("labels").resolve(name + ".json");
            if (Files.exists(labelFile)) {
                invoices.add(new Invoice(name, Files.readAllBytes(folder.resolve("pdfs").resolve(name + ".pdf")),
                        LabelChecker.readLabel(labelFile)));
            }
        }
        return invoices;
    }

    /** Returns null when Ollama stopped. The answers so far are saved. */
    private Score measure(String model, String promptVersion, List<Invoice> invoices) throws IOException {
        out.println("\n" + model + " with prompt " + promptVersion);
        Path answers = folder.resolve("benchmark").resolve("answers").resolve(model.replaceAll("[^A-Za-z0-9._-]", "_"));
        SavedAnswers saved = new SavedAnswers(chatModel, answers, digests.get(model));
        Extractor extractor = Extractor.with(saved, properties.with(model, promptVersion));
        List<Result> results = new ArrayList<>();
        for (Invoice invoice : invoices) {
            Result result;
            try {
                result = read(invoice, extractor, saved);
            } catch (RuntimeException e) {
                if (isUnreachable(e)) {
                    out.println("Ollama stopped answering. Start it and run this again. It goes on from here.");
                    return null;
                }
                saved.takeDuration();
                result = new Result(invoice.name(), isSupported(invoice), expectedRefusal(invoice), null, false,
                        isSupported(invoice) ? Comparison.nothingRead(invoice.label()) : List.of(), Duration.ZERO,
                        String.valueOf(e.getMessage()));
            }
            results.add(result);
            out.printf("  %3d of %d  %-40s %s%n", results.size(), invoices.size(), invoice.name(), describe(result));
        }
        return new Score(model, promptVersion, results);
    }

    private static Result read(Invoice invoice, Extractor extractor, SavedAnswers saved) {
        InvoiceLabel label = invoice.label();
        boolean hasBuyer = label.buyerGstin() != null;
        String client = hasBuyer ? label.buyerGstin() : NO_CLIENT;
        Extractor.Outcome outcome = extractor.extract(invoice.pdf(), client);
        Duration duration = saved.takeDuration();
        if (outcome.unsupportedReason() != null) {
            return new Result(invoice.name(), isSupported(invoice), expectedRefusal(invoice),
                    outcome.unsupportedReason().name(), false,
                    isSupported(invoice) ? Comparison.nothingRead(label) : List.of(), duration, null);
        }
        // In the app, the person opens the month. Here the label's date stands for that choice.
        LocalDate date = label.invoiceDate() == null ? LocalDate.now() : label.invoiceDate();
        GstRules.Context context = new GstRules.Context(client, YearMonth.from(date), LocalDate.now(),
                outcome.pdf()::containsAmount);
        List<Issue> issues = new ArrayList<>(outcome.doubts());
        issues.addAll(GstRules.check(outcome.values(), context, outcome.doubtedFields()));
        boolean clean = issues.stream().noneMatch(issue -> issue.isError() && (hasBuyer || !isMissingBuyer(issue)));
        return new Result(invoice.name(), isSupported(invoice), expectedRefusal(invoice), null, clean,
                isSupported(invoice) ? Comparison.compare(label, outcome.values()) : List.of(), duration, null);
    }

    /** Personal purchases never pass this rule, and would hide how well the others work. */
    private static boolean isMissingBuyer(Issue issue) {
        return issue.rule() == Rule.BUYER_IS_NOT_CLIENT && issue.field().equals("buyerGstin");
    }

    private static boolean isSupported(Invoice invoice) {
        return Boolean.TRUE.equals(invoice.label().supported());
    }

    private static String expectedRefusal(Invoice invoice) {
        return invoice.label().unsupportedReason() == null ? null : invoice.label().unsupportedReason().name();
    }

    private static boolean isUnreachable(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException) {
                return true;
            }
        }
        return false;
    }

    private static String describe(Result result) {
        if (result.failure() != null) {
            return "no answer: " + result.failure();
        }
        if (result.refusal() != null) {
            return (result.supported() ? "REFUSED BY MISTAKE: " : "refused: ") + result.refusal();
        }
        if (!result.supported()) {
            return "READ, BUT IT SHOULD BE REFUSED" + (result.isSilentError() ? "  SILENT ERROR" : "");
        }
        long wrong = result.checks().stream().filter(check -> !check.correct()).count();
        String values = wrong == 0 ? "all right" : wrong + " of " + result.checks().size() + " values wrong";
        return String.format("%4d s  %-12s %s%s", result.duration().toSeconds(), result.clean() ? "clean" : "needs review",
                values, result.isSilentError() ? "  SILENT ERROR" : "");
    }

    private void writeReports(List<Score> scores, List<Invoice> invoices) throws IOException {
        long withoutBuyer = invoices.stream()
                .filter(invoice -> isSupported(invoice) && invoice.label().buyerGstin() == null).count();
        Path resultFolder = Files.createDirectories(folder.resolve("benchmark"));
        Path report = resultFolder.resolve("report.md");
        Path mistakes = resultFolder.resolve("mistakes-PRIVATE.md");
        String text = BenchmarkReport.publicReport(scores, LocalDate.now(), withoutBuyer);
        Files.writeString(report, text);
        Files.writeString(mistakes, BenchmarkReport.mistakes(scores));
        out.println();
        out.println(text);
        out.println("Saved " + report);
        out.println("Saved " + mistakes);
    }
}
