package com.localinvoice.evaluation;

import com.localinvoice.evaluation.Comparison.Check;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** The results of one model with one prompt version over the whole set. */
record Score(String model, String promptVersion, List<Result> results) {

    /** The fields that the proposal sets a target for. */
    private static final Set<String> KEY_FIELDS = Set.of("supplierGstin", "invoiceNumber", "invoiceDate",
            "taxableValue", "cgst", "sgst", "igst", "cess", "total");

    /**
     * One file of the set.
     *
     * @param supported  what the label says
     * @param refusal    why the app refused the file, or null when it read it
     * @param clean      whether every rule passed, so a person would see no warning sign
     * @param failure    why the model gave no answer at all, or null
     */
    record Result(String name, boolean supported, String expectedRefusal, String refusal, boolean clean,
            List<Check> checks, Duration duration, String failure) {

        boolean wasRead() {
            return supported && refusal == null && failure == null;
        }

        boolean isFullyCorrect() {
            return wasRead() && checks.stream().allMatch(Check::correct);
        }

        /** The wording of an item matters to a reader, but no GST return uses it. */
        boolean hasRightGstValues() {
            return wasRead() && checks.stream()
                    .allMatch(check -> check.correct() || check.field().equals(Comparison.ITEM_DESCRIPTION));
        }

        /** The worst outcome: a wrong GST value, and nobody is told. */
        boolean isSilentError() {
            return clean && !hasRightGstValues();
        }
    }

    /** A part of a whole, such as 9 of 10 fields. */
    record Share(long part, long whole) {

        double ratio() {
            return whole == 0 ? 0 : (double) part / whole;
        }
    }

    Share headerFields() {
        return share(false, true);
    }

    Share allHeaderFields() {
        return share(false, false);
    }

    Share itemFields() {
        return share(true, false);
    }

    private Share share(boolean items, boolean keyFieldsOnly) {
        long correct = 0;
        long all = 0;
        for (Check check : checks()) {
            if ((check.lineNumber() != null) == items && (!keyFieldsOnly || KEY_FIELDS.contains(check.field()))) {
                all++;
                correct += check.correct() ? 1 : 0;
            }
        }
        return new Share(correct, all);
    }

    private List<Check> checks() {
        List<Check> checks = new ArrayList<>();
        results.forEach(result -> checks.addAll(result.checks()));
        return checks;
    }

    Share silentErrors() {
        return new Share(results.stream().filter(Result::isSilentError).count(),
                results.stream().filter(Result::clean).count());
    }

    /** Invoices that a person only has to look at and approve. */
    Share cleanAndCorrect() {
        return new Share(results.stream().filter(result -> result.clean() && result.hasRightGstValues()).count(),
                supportedCount());
    }

    long cleanWithWrongDescription() {
        return results.stream()
                .filter(result -> result.clean() && result.hasRightGstValues() && !result.isFullyCorrect()).count();
    }

    long supportedCount() {
        return results.stream().filter(Result::supported).count();
    }

    Share rightRefusals() {
        List<Result> unsupported = results.stream().filter(result -> !result.supported()).toList();
        return new Share(unsupported.stream().filter(result -> result.refusal() != null).count(), unsupported.size());
    }

    long wrongRefusals() {
        return results.stream().filter(result -> result.supported() && result.refusal() != null).count();
    }

    long failures() {
        return results.stream().filter(result -> result.failure() != null).count();
    }

    Duration medianDuration() {
        List<Duration> durations = durations();
        return durations.isEmpty() ? Duration.ZERO : durations.get(durations.size() / 2);
    }

    Duration longestDuration() {
        List<Duration> durations = durations();
        return durations.isEmpty() ? Duration.ZERO : durations.getLast();
    }

    private List<Duration> durations() {
        return results.stream().filter(Result::wasRead).map(Result::duration).sorted().toList();
    }

    /** Correct and total count of every field, by name. */
    Map<String, Share> byField() {
        Map<String, Share> shares = new TreeMap<>();
        for (Check check : checks()) {
            shares.merge(check.field(), new Share(check.correct() ? 1 : 0, 1),
                    (first, second) -> new Share(first.part() + second.part(), first.whole() + second.whole()));
        }
        return shares;
    }

    /**
     * The highest true rate that still fits what was seen, with 95% confidence (Clopper-Pearson, one
     * side). No error in 10 invoices does not mean a rate of zero: it can still be 26%.
     */
    static double highestLikelyRate(Share seen) {
        if (seen.whole() == 0 || seen.part() >= seen.whole()) {
            return 1;
        }
        double low = 0;
        double high = 1;
        for (int step = 0; step < 60; step++) {
            double middle = (low + high) / 2;
            if (chanceOfAtMost(seen.part(), seen.whole(), middle) > 0.05) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return high;
    }

    private static double chanceOfAtMost(long errors, long invoices, double rate) {
        double term = Math.pow(1 - rate, invoices);
        double sum = term;
        for (long i = 1; i <= errors; i++) {
            term *= (double) (invoices - i + 1) / i * rate / (1 - rate);
            sum += term;
        }
        return sum;
    }
}
