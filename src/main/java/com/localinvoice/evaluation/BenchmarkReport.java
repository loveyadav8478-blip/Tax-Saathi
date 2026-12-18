package com.localinvoice.evaluation;

import com.localinvoice.evaluation.Comparison.Check;
import com.localinvoice.evaluation.Score.Result;
import com.localinvoice.evaluation.Score.Share;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Writes two files. The report has only counts and may be published. The list of mistakes quotes the
 * invoices, so it must stay private.
 */
final class BenchmarkReport {

    /** How many invoices without typing one silent error cancels out. */
    private static final int COST_OF_A_SILENT_ERROR = 10;

    /**
     * A model that never marks an invoice clean makes no silent errors, but it is no use either. So
     * the order weighs both: what a model saves, and what it gets wrong without a warning.
     */
    private static final Comparator<Score> BEST_FIRST = Comparator
            .comparingLong(BenchmarkReport::worth).reversed()
            .thenComparing(score -> score.headerFields().ratio(), Comparator.reverseOrder())
            .thenComparing(score -> score.itemFields().ratio(), Comparator.reverseOrder())
            .thenComparing(Score::medianDuration);

    private static final int ENOUGH_INVOICES_TO_CHOOSE = 30;
    private static final double SILENT_ERROR_TARGET = 0.02;

    private final List<Score> scores;
    private final StringBuilder text = new StringBuilder();

    private BenchmarkReport(List<Score> scores) {
        this.scores = scores.stream().sorted(BEST_FIRST).toList();
    }

    static String publicReport(List<Score> scores, LocalDate date, long withoutBuyerGstin) {
        return new BenchmarkReport(scores).writePublic(date, withoutBuyerGstin);
    }

    static String mistakes(List<Score> scores) {
        return new BenchmarkReport(scores).writeMistakes();
    }

    private String writePublic(LocalDate date, long withoutBuyerGstin) {
        Score best = scores.getFirst();
        long supported = best.supportedCount();
        line("# Benchmark, " + date);
        line("");
        line(plural(supported, "invoice") + " and " + plural(best.results().size() - supported, "file")
                + " that the app must refuse. This report has only counts and no invoice data.");
        line("");
        writeConclusion(best, supported);
        writeMainTable();
        writeFieldTable();
        line("## How to read this");
        line("");
        line("- **Silent errors:** invoices marked clean that still have a wrong GST value. This matters most, "
                + "because nobody is warned. A wrong item description is counted apart, because no GST return uses it.");
        line("- **No typing needed:** invoices marked clean with every GST value right.");
        line("- **Order of the models:** by invoices that need no typing, where one silent error cancels out "
                + COST_OF_A_SILENT_ERROR + " of them. Then by accuracy, then by speed.");
        line("- **Key fields:** supplier GSTIN, invoice number, date, taxable value, each tax and the total.");
        line("- A name or description counts as right when at least four in five words match. Everything else must "
                + "match exactly.");
        line("- A quantity of 1 and no quantity count as the same.");
        line("- A missed or invented item counts as nine wrong fields.");
        line("- Times are the model's own, without loading it. They depend on the computer.");
        if (withoutBuyerGstin > 0) {
            line("- Invoices without a buyer GSTIN: " + withoutBuyerGstin + ". The app always sends those to review. "
                    + "Here that one problem is set aside, so that the other checks are tested on them too.");
        }
        return text.toString();
    }

    private void writeConclusion(Score best, long supported) {
        if (scores.size() > 1) {
            boolean tooFew = supported < ENOUGH_INVOICES_TO_CHOOSE;
            line("**" + (tooFew ? "Ahead so far: " : "Best: ") + nameOf(best) + ".**"
                    + (tooFew ? " With fewer than " + ENOUGH_INVOICES_TO_CHOOSE
                            + " invoices, chance can change the order." : ""));
            line("");
        }
        Share silent = best.silentErrors();
        if (silent.whole() == 0) {
            line("No invoice was marked clean, so the silent error rate is unknown.");
        } else {
            double highest = Score.highestLikelyRate(silent);
            line(nameOf(best) + " made " + plural(silent.part(), "silent error") + " in "
                    + plural(silent.whole(), "clean invoice") + ". With this many invoices, the true rate can be as high as " + percent(highest)
                    + " (95% confidence). The target is below " + percent(SILENT_ERROR_TARGET) + ", "
                    + (highest < SILENT_ERROR_TARGET ? "so it is met."
                            : silent.ratio() >= SILENT_ERROR_TARGET ? "so it is missed."
                                    : "so this does not prove it yet. That takes about 150 clean invoices without "
                                            + "an error."));
        }
        line("");
    }

    private void writeMainTable() {
        row("", BenchmarkReport::nameOf);
        line("|---|" + "---|".repeat(scores.size()));
        row("Silent errors in clean invoices", score -> count(score.silentErrors()));
        row("Clean, but the wording of an item is off", score -> String.valueOf(score.cleanWithWrongDescription()));
        row("No typing needed", score -> count(score.cleanAndCorrect()));
        row("Key fields right (target 95%)", score -> share(score.headerFields()));
        row("All invoice fields right", score -> share(score.allHeaderFields()));
        row("Item fields right (target 85%)", score -> share(score.itemFields()));
        row("Files refused as they should be", score -> count(score.rightRefusals()));
        row("Good invoices refused by mistake", score -> String.valueOf(score.wrongRefusals()));
        row("No answer from the model", score -> String.valueOf(score.failures()));
        row("Time per invoice, median", score -> seconds(score.medianDuration()));
        row("Time per invoice, longest", score -> seconds(score.longestDuration()));
        line("");
    }

    private void writeFieldTable() {
        Set<String> fields = new TreeSet<>();
        scores.forEach(score -> score.byField().forEach((field, share) -> {
            if (share.part() < share.whole()) {
                fields.add(field);
            }
        }));
        line("## Fields with mistakes");
        line("");
        if (fields.isEmpty()) {
            line("None.");
            line("");
            return;
        }
        row("Right", BenchmarkReport::nameOf);
        line("|---|" + "---|".repeat(scores.size()));
        for (String field : fields) {
            row(field, score -> {
                Share share = score.byField().get(field);
                return share == null ? "" : count(share);
            });
        }
        line("");
    }

    private String writeMistakes() {
        line("# Every mistake");
        line("");
        line("PRIVATE: this file quotes your invoices. Do not publish it.");
        for (Score score : scores) {
            line("");
            line("## " + nameOf(score));
            for (Result result : score.results()) {
                writeMistakesOf(result);
            }
        }
        return text.toString();
    }

    private void writeMistakesOf(Result result) {
        Set<String> problems = new LinkedHashSet<>();
        if (result.failure() != null) {
            problems.add("No answer: " + result.failure());
        }
        if (result.supported() && result.refusal() != null) {
            problems.add("Refused by mistake: " + result.refusal());
        }
        if (!result.supported() && result.refusal() == null) {
            problems.add("Should be refused: " + result.expectedRefusal());
        }
        if (!result.supported() && result.refusal() != null && !result.refusal().equals(result.expectedRefusal())) {
            problems.add("Refused for another reason: " + result.refusal() + " instead of " + result.expectedRefusal());
        }
        for (Check check : result.wasRead() ? result.checks() : List.<Check>of()) {
            if (!check.correct()) {
                problems.add((check.lineNumber() == null ? "" : "item " + check.lineNumber() + ", ")
                        + check.field().replace("item ", "") + ": found " + quote(check.found()) + ", the label says "
                        + quote(check.expected()));
            }
        }
        if (problems.isEmpty()) {
            return;
        }
        line("");
        line("### " + result.name() + (result.isSilentError() ? " (SILENT ERROR)" : ""));
        line("");
        problems.forEach(problem -> line("- " + problem));
    }

    private void row(String title, Function<Score, String> cell) {
        StringBuilder row = new StringBuilder("| " + title + " |");
        for (Score score : scores) {
            row.append(' ').append(cell.apply(score)).append(" |");
        }
        line(row.toString());
    }

    private void line(String line) {
        text.append(line).append('\n');
    }

    private static long worth(Score score) {
        return score.cleanAndCorrect().part() - COST_OF_A_SILENT_ERROR * score.silentErrors().part();
    }

    private static String plural(long count, String one) {
        return count + " " + one + (count == 1 ? "" : "s");
    }

    private static String nameOf(Score score) {
        return score.model() + " (" + score.promptVersion() + ")";
    }

    private static String count(Share share) {
        return share.part() + " of " + share.whole();
    }

    private static String share(Share share) {
        return share.whole() == 0 ? "-" : percent(share.ratio()) + " (" + count(share) + ")";
    }

    private static String percent(double ratio) {
        // Rounding down keeps 99.96% from looking like a perfect score.
        double shown = ratio == 1 ? 100 : Math.floor(ratio * 1000) / 10;
        return String.format(Locale.ENGLISH, shown == Math.rint(shown) ? "%.0f%%" : "%.1f%%", shown);
    }

    private static String seconds(Duration duration) {
        return Math.max(1, Math.round(duration.toMillis() / 1000.0)) + " s";
    }

    private static String quote(String value) {
        return value == null ? "nothing" : "\"" + value + "\"";
    }
}
