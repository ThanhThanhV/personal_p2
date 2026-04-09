package com.xdp.scm_inv.sdk.utils;

public class TextSanitizer {

    private TextSanitizer() {
    }

    public static String clean(String input) {
        return clean(input, false, null, false);
    }

    public static String clean(String input, boolean debug, String fieldName) {
        return clean(input, debug, fieldName, false);
    }

    public static String clean(String input, boolean debug, String fieldName, boolean failFast) {
        if (input == null) return null;

        boolean hasNullByte = input.indexOf('\0') >= 0;
        boolean hasControlChar = hasControlChar(input);

        if (debug && (hasNullByte || hasControlChar)) {
            log(fieldName, input, hasNullByte, hasControlChar);
        }

        if (failFast && (hasNullByte || hasControlChar)) {
            throw new IllegalArgumentException(
                    "[TEXT-SANITIZER] Invalid characters in field: " + fieldName
            );
        }

        String cleaned = input
                .replace("\u0000", "") // remove null byte
                .replaceAll("[\\p{Cntrl}&&[^\r\n\t]]", "") // remove control char (true \n \t)
                .trim();

        // normalize khoang trang (optional)
        cleaned = cleaned.replaceAll("\\s+", " ");

        return cleaned;
    }

    private static boolean hasControlChar(String s) {
        return s.chars().anyMatch(c ->
                Character.isISOControl(c) && c != '\n' && c != '\t' && c != '\r'
        );
    }

    private static void log(String fieldName, String value, boolean hasNull, boolean hasControl) {
        System.err.println("[TEXT-SANITIZER] INVALID TEXT DETECTED");
        System.err.println("Field: " + fieldName);
        System.err.println("Has NULL byte: " + hasNull);
        System.err.println("Has Control char: " + hasControl);
        System.err.println("Preview: " + preview(value));
        System.err.println("Hex: " + toHex(value));
        System.err.println("--------------------------------------");
    }

    private static String preview(String s) {
        if (s == null) return null;
        return s.length() > 50 ? s.substring(0, 50) + "..." : s;
    }

    private static String toHex(String s) {
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(s.length(), 20);

        for (int i = 0; i < limit; i++) {
            sb.append(String.format("%04x ", (int) s.charAt(i)));
        }

        return sb.toString();
    }

}