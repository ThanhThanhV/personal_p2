package com.xdp.inv.report.shift_handover.service;

import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.report.shift_handover.dto.*;
import com.xdp.inv.report.shift_handover.repository.ShiftHandoverReportRepository;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.user.share.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.stream.Collectors;

// Bàn giao ca là phát sinh trong khoảng giờ, không tự suy ra tồn đầu/cuối hoặc người nhận ca.
// SQL phân bổ tiền vào từng bản ghi nguồn, Java chỉ bổ sung tên và làm tròn sau cùng.
// Ví dụ hai movement 2 cái/28 đồng và 3 cái/42 đồng → trả hai dòng giá 14; totals=5 cái/70 đồng.
@Service("shiftHandoverReportV2Service")
@RequiredArgsConstructor
@Slf4j
public class ShiftHandoverReportService {
    private final ShiftHandoverReportRepository repository;
    private final ReportScalePolicy scalePolicy;
    private final UnitSharedService unitService;
    private final UserService userService;

    public ShiftHandoverReportResponse search(RequestContext context, ShiftHandoverReportRequest request,
            int page, int size, ShiftHandoverReportSort sort, String direction) {
        validate(context, request, page, size);
        return load(context, request, page, size, sort, direction);
    }

    // Export dùng cùng query, filter, sort, định giá và enrichment; không bypass validation kỳ/company.
    public List<ShiftHandoverReportRow> export(RequestContext context, ShiftHandoverReportRequest request,
            ShiftHandoverReportSort sort, String direction) {
        validate(context, request, 0, 1);
        return load(context, request, 0, Integer.MAX_VALUE, sort, direction).content();
    }

    private ShiftHandoverReportResponse load(RequestContext context, ShiftHandoverReportRequest request,
            int page, int size, ShiftHandoverReportSort sort, String direction) {
        String order = direction == null ? "DESC" : direction.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("ASC", "DESC").contains(order)) {
            throw new BusinessException(ValidationCode.shift_handover_report_sort_direction_invalid);
        }
        var data = repository.search(context.getCompanyId(), request, page, size,
                sort == null ? ShiftHandoverReportSort.QUANTITY : sort, order);
        var scale = scalePolicy.resolve(context);
        // Chỉ lấy user của trang; trang rỗng không gọi user/MD. Tên không thay ID hay rowKey của dòng.
        Map<String, String> users = users(context, data.rows());
        Map<String, String> units = units(context, data.rows());
        Set<Long> warehouseIds = data.rows().stream().map(ShiftHandoverReportRow::getWarehouseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ShiftHandoverReportRepository.LocationNode> locations = repository
                .locations(context.getCompanyId(), warehouseIds).stream()
                .collect(Collectors.toMap(ShiftHandoverReportRepository.LocationNode::id, n -> n));
        List<ShiftHandoverReportRow> content = data.rows().stream().map(source -> {
            var row = source.toBuilder().build();
            row.setCreatorName(users.getOrDefault(row.getCreateBy(), row.getCreateBy()));
            row.setUnitName(units.getOrDefault(row.getUnit(), row.getUnit()));
            resolveLocation(row, locations);
            row.setTotalQuantity(scale.quantity(row.getTotalQuantity()));
            row.setTotalAmount(scale.amount(row.getTotalAmount()));
            row.setTotalUnitCost(scale.amount(row.getTotalUnitCost()));
            row.setInventoryAmount(scale.amount(row.getInventoryAmount()));
            row.setCostVarianceAmount(scale.amount(row.getCostVarianceAmount()));
            return row;
        }).toList();
        var t = data.totals();
        var totals = new ShiftHandoverReportTotal(scale.quantity(t.quantity()),
                scale.quantity(t.increaseQuantity()), scale.quantity(t.decreaseQuantity()),
                scale.amount(t.amount()), scale.amount(t.inventoryAmount()), scale.amount(t.costVarianceAmount()),
                t.unit(), t.mixedUnits());
        long pages = data.totalElements() / size + (data.totalElements() % size == 0 ? 0 : 1);
        return new ShiftHandoverReportResponse(request.getFromDate(), request.getToDate(), content,
                totals, data.totalElements(), page, size, pages);
    }

    private void validate(RequestContext context, ShiftHandoverReportRequest request, int page, int size) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0) {
            throw new BusinessException(ValidationCode.shift_handover_report_company_required);
        }
        if (request == null || request.getFromDate() == null || request.getToDate() == null) {
            throw new BusinessException(ValidationCode.shift_handover_report_period_required);
        }
        if (!request.getFromDate().isBefore(request.getToDate())) {
            throw new BusinessException(ValidationCode.shift_handover_report_period_invalid);
        }
        if (page < 0 || size < 1 || size > 500) {
            throw new BusinessException(ValidationCode.shift_handover_report_paging_invalid);
        }
    }

    // Tên người tạo là dữ liệu bổ sung: user ngừng hoạt động/remote lỗi không được làm mất giao dịch.
    // Vẫn trả createBy ID gốc để tra cứu; không sửa company/requester do client gửi trong body.
    private Map<String, String> users(RequestContext context, List<ShiftHandoverReportRow> rows) {
        Set<String> ids = rows.stream().map(ShiftHandoverReportRow::getCreateBy)
                .filter(Objects::nonNull).filter(id -> !id.equals("system")).collect(Collectors.toSet());
        Map<String, String> names = new HashMap<>();
        if (ids.isEmpty()) return names;
        try {
            var result = userService.getUserInfo(context.getCompanyId(), context.getRequester(), null, ids);
            if (result != null) result.forEach((id, info) -> {
                if (info == null) return;
                Object name = info.get("fullName");
                if (name == null || name.toString().isBlank()) name = info.get("username");
                if (name != null && !name.toString().isBlank()) names.put(id, name.toString());
            });
        } catch (Exception exception) {
            // UserService khai báo checked Exception; log nguyên nhân và giữ ID, không bỏ movement.
            log.warn("Shift report user names unavailable for company {}; retaining user IDs",
                    context.getCompanyId(), exception);
        }
        return names;
    }

    private Map<String, String> units(RequestContext context, List<ShiftHandoverReportRow> rows) {
        Map<String, String> names = new HashMap<>();
        if (rows.isEmpty()) return names;
        try {
            var result = unitService.getAllUnitInfoByCompany(context.getCompanyId(), "all", 1);
            if (result != null) result.forEach(unit -> {
                if (unit.getCode() != null && unit.getName() != null)
                    names.putIfAbsent(unit.getCode().toUpperCase(Locale.ROOT), unit.getName());
            });
        } catch (RuntimeException exception) {
            log.warn("Shift report unit names unavailable for company {}; retaining unit codes",
                    context.getCompanyId(), exception);
        }
        return names;
    }

    // BIN B → RACK R → ZONE Z: đi ngược parent theo ID, chỉ trong đúng kho.
    // Chu trình hoặc thiếu cha dừng tại chỗ, giữ dòng bàn giao và đánh dấu thiếu cây danh mục.
    private void resolveLocation(ShiftHandoverReportRow row,
            Map<Long, ShiftHandoverReportRepository.LocationNode> locations) {
        Long id = row.getLocationId();
        Set<Long> visited = new HashSet<>();
        while (id != null) {
            var node = locations.get(id);
            if (!visited.add(id) || node == null || !Objects.equals(node.warehouseId(), row.getWarehouseId())) {
                row.setMissingMasterData(true);
                break;
            }
            switch (node.type() == null ? "" : node.type().toLowerCase(Locale.ROOT)) {
                case "zone" -> { if (row.getZone() == null) row.setZone(node.name()); }
                case "rack" -> { if (row.getRack() == null) row.setRack(node.name()); }
                case "cell", "bin" -> { if (row.getCell() == null) row.setCell(node.name()); }
                default -> { }
            }
            id = node.parentId();
        }
    }
}
