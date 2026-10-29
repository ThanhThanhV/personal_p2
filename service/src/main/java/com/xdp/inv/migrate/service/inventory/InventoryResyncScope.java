package com.xdp.inv.migrate.service.inventory;

import java.util.Collection;
import java.util.stream.Collectors;

/** Bind một PostgreSQL array thay vì lặp hàng chục nghìn tham số ở mỗi nhánh UNION/scope. */
public final class InventoryResyncScope {
    private InventoryResyncScope() {
    }

    public static String bindIds(Collection<Long> ids) {
        if (ids == null || ids.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new IllegalArgumentException("Phạm vi phục hồi tồn phải chứa các định danh dương hợp lệ.");
        }
        return "{" + ids.stream().map(String::valueOf).collect(Collectors.joining(",")) + "}";
    }
}
