package com.localinvoice.validation;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The two-digit state codes used in GSTINs and for the place of supply. */
public final class States {

    private static final Map<String, String> CODE_BY_NAME = new HashMap<>();
    private static final Map<String, String> NAME_BY_CODE = new HashMap<>();

    static {
        add("01", "Jammu and Kashmir", "Jammu & Kashmir");
        add("02", "Himachal Pradesh");
        add("03", "Punjab");
        add("04", "Chandigarh");
        add("05", "Uttarakhand");
        add("06", "Haryana");
        add("07", "Delhi", "New Delhi");
        add("08", "Rajasthan");
        add("09", "Uttar Pradesh");
        add("10", "Bihar");
        add("11", "Sikkim");
        add("12", "Arunachal Pradesh");
        add("13", "Nagaland");
        add("14", "Manipur");
        add("15", "Mizoram");
        add("16", "Tripura");
        add("17", "Meghalaya");
        add("18", "Assam");
        add("19", "West Bengal");
        add("20", "Jharkhand");
        add("21", "Odisha", "Orissa");
        add("22", "Chhattisgarh");
        add("23", "Madhya Pradesh");
        add("24", "Gujarat");
        add("26", "Dadra and Nagar Haveli and Daman and Diu", "Daman and Diu", "Dadra and Nagar Haveli");
        add("27", "Maharashtra");
        add("29", "Karnataka");
        add("30", "Goa");
        add("31", "Lakshadweep");
        add("32", "Kerala");
        add("33", "Tamil Nadu", "Tamilnadu");
        add("34", "Puducherry", "Pondicherry");
        add("35", "Andaman and Nicobar Islands");
        add("36", "Telangana");
        add("37", "Andhra Pradesh");
        add("38", "Ladakh");
        add("97", "Other Territory");
    }

    private static final Pattern TWO_DIGITS = Pattern.compile("(?<![0-9])([0-9]{1,2})(?![0-9])");

    private States() {
    }

    private static void add(String code, String... names) {
        NAME_BY_CODE.put(code, names[0]);
        for (String name : names) {
            CODE_BY_NAME.put(lettersOnly(name), code);
        }
    }

    /** Accepts a printed place such as "32", "Kerala", "32-Kerala" or "TAMIL NADU (33)". */
    public static Optional<String> codeOf(String printedPlace) {
        String byName = CODE_BY_NAME.get(lettersOnly(printedPlace));
        if (byName != null) {
            return Optional.of(byName);
        }
        Matcher digits = TWO_DIGITS.matcher(printedPlace);
        if (digits.find()) {
            String code = digits.group(1).length() == 1 ? "0" + digits.group(1) : digits.group(1);
            if (CODE_BY_NAME.containsValue(code)) {
                return Optional.of(code);
            }
        }
        return Optional.empty();
    }

    /** "32" becomes "32-Kerala", the way GST returns write a place of supply. */
    public static String codeAndName(String code) {
        return code + "-" + NAME_BY_CODE.getOrDefault(code, "Unknown");
    }

    /** Every state as "32-Kerala". */
    public static List<String> all() {
        return NAME_BY_CODE.keySet().stream().sorted().map(States::codeAndName).toList();
    }

    private static String lettersOnly(String text) {
        return text.toUpperCase(Locale.ENGLISH).replaceAll("[^A-Z&]", "");
    }
}
