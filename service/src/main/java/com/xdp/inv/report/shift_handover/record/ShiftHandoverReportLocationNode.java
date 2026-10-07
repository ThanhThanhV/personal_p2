package com.xdp.inv.report.shift_handover.record;

// Node danh mục vị trí dùng để đi ngược parent và bổ sung Zone/Rack/Cell.
// warehouseId giúp ngăn nối cây sang kho khác; parentId=null là điểm dừng.
public record ShiftHandoverReportLocationNode(
        Long id,
        Long warehouseId,
        Long parentId,
        String code,
        String name,
        String type
) {}
