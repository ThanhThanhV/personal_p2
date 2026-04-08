package com.xdp.scm_inv.sdk.utils;

import com.fasterxml.jackson.databind.ObjectMapper;

public class DbSanitizer {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private DbSanitizer() {
    }

    // Clean string cơ bản
    public static String clean(String s) {
        return s == null ? null : s.replace("\u0000", StringUtils.EMPTY).trim();
    }

    // Clean JSON từ object
    public static String toSafeJson(Object obj) {
        if (obj == null) return null;
        try {
            String json = MAPPER.writeValueAsString(obj);
            return clean(json);
        } catch (Exception e) {
            return null;
        }
    }

    // Detect (debug/log)
    public static boolean hasNullByte(String s) {
        return s != null && s.indexOf('\0') >= 0;
    }

}