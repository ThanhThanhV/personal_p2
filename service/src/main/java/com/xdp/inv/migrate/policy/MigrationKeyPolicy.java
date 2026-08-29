package com.xdp.inv.migrate.policy;

import java.util.Set;

/** Nguồn quy chuẩn duy nhất cho khóa được phép chạy các API migration. */
public final class MigrationKeyPolicy {

    private static final Set<String> ALLOWED_KEYS = Set.of(
            "hieuboy",
            "vip.hieuboy",
            "zimji"
    );

    private MigrationKeyPolicy() {
    }

    public static Set<String> allowedKeys() {
        return ALLOWED_KEYS;
    }

    public static boolean isAllowed(String key) {
        return key != null && ALLOWED_KEYS.contains(key.trim());
    }
}
