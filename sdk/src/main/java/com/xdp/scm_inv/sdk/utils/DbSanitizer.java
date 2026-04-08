package com.xdp.scm_inv.sdk.utils;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.lang3.StringUtils;

import java.lang.reflect.Field;

public class DbSanitizer {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private DbSanitizer() {
    }

    public static String clean(String s) {
        return clean(s, false, null, false);
    }

    public static String clean(String s, boolean debug, String fieldName) {
        return clean(s, debug, fieldName, false);
    }

    public static String clean(String s, boolean debug, String fieldName, boolean failFast) {
        if (s == null) return null;

        boolean hasNull = hasNullByte(s);

        if (hasNull) {
            if (debug) {
                log(fieldName, s);
            }

            if (failFast) {
                throw new IllegalArgumentException(
                        "[DB-SANITIZER] NULL byte detected at field: " + fieldName
                );
            }
        }

        return s.replace("\u0000", StringUtils.EMPTY).trim();
    }

    public static void cleanObject(Object obj) {
        cleanObject(obj, false, false);
    }

    public static void cleanObject(Object obj, boolean debug) {
        cleanObject(obj, debug, false);
    }

    public static void cleanObject(Object obj, boolean debug, boolean failFast) {
        if (obj == null) return;

        Class<?> clazz = obj.getClass();

        while (clazz != null) {
            Field[] fields = clazz.getDeclaredFields();

            for (Field field : fields) {
                field.setAccessible(true);

                try {
                    Object value = field.get(obj);

                    if (value instanceof String str) {
                        String cleaned = clean(str, debug, field.getName(), failFast);
                        field.set(obj, cleaned);
                    }

                } catch (Exception ignored) {
                }
            }

            clazz = clazz.getSuperclass();
        }
    }

    public static void cleanFields(Object obj, boolean debug, String... fields) {
        cleanFields(obj, debug, false, fields);
    }

    public static void cleanFields(Object obj, boolean debug, boolean failFast, String... fields) {
        if (obj == null || fields == null) return;

        for (String fieldName : fields) {
            try {
                Field field = getField(obj.getClass(), fieldName);

                if (field == null) {
                    if (debug) {
                        System.err.println("[DB-SANITIZER] Field not found: " + fieldName);
                    }
                    continue;
                }

                field.setAccessible(true);
                Object value = field.get(obj);

                if (value instanceof String str) {
                    String cleaned = clean(str, debug, fieldName, failFast);
                    field.set(obj, cleaned);
                }

            } catch (Exception e) {
                if (debug) {
                    System.err.println("[DB-SANITIZER] Error at field: " + fieldName);
                    e.printStackTrace();
                }
            }
        }
    }

    public static String toSafeJson(Object obj) {
        return toSafeJson(obj, false, null, false);
    }

    public static String toSafeJson(Object obj, boolean debug, String fieldName) {
        return toSafeJson(obj, debug, fieldName, false);
    }

    public static String toSafeJson(Object obj, boolean debug, String fieldName, boolean failFast) {
        if (obj == null) return null;

        try {
            String json = MAPPER.writeValueAsString(obj);
            return clean(json, debug, fieldName, failFast);
        } catch (Exception e) {
            if (debug) {
                System.err.println("[DB-SANITIZER] JSON ERROR at field: " + fieldName);
                e.printStackTrace();
            }
            return null;
        }
    }

    /* =========================================================
     * 5. DETECT
     * ========================================================= */

    public static boolean hasNullByte(String s) {
        return s != null && s.indexOf('\0') >= 0;
    }

    /* =========================================================
     * 6. INTERNAL UTIL
     * ========================================================= */

    private static Field getField(Class<?> clazz, String name) {
        while (clazz != null) {
            try {
                return clazz.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                clazz = clazz.getSuperclass();
            }
        }
        return null;
    }

    private static void log(String fieldName, String value) {
        System.err.println("[DB-SANITIZER] NULL BYTE DETECTED");
        System.err.println("Field: " + fieldName);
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