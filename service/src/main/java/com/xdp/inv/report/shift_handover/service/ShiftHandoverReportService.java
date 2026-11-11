package com.xdp.inv.report.shift_handover.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportRequest;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportResponse;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportRow;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportSort;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportTotal;
import com.xdp.inv.report.shift_handover.record.ShiftHandoverReportLocationNode;
import com.xdp.inv.report.shift_handover.record.ShiftHandoverReportDataset;
import com.xdp.inv.report.shift_handover.repository.ShiftHandoverReportRepository;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.WarehouseType;
import com.xdp.user.share.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

// Bàn giao ca là phát sinh trong khoảng giờ, không tự suy ra tồn đầu/cuối hoặc người nhận ca.
// SQL phân bổ tiền vào từng bản ghi nguồn, Java chỉ bổ sung tên và làm tròn sau cùng.
// Ví dụ hai movement 2 cái/28 đồng và 3 cái/42 đồng → trả hai dòng giá 14; totals=5 cái/70 đồng.
@Service("shiftHandoverReportV2Service")
@RequiredArgsConstructor
@Slf4j
public class ShiftHandoverReportService {

    private static final String CELL_LOCATION_ALIAS = "cell";
    private static final String BIN_LOCATION_ALIAS = "bin";

    private final ShiftHandoverReportRepository repository;
    private final ReportScalePolicy scalePolicy;
    private final UnitSharedService unitService;
    private final UserService userService;

    private final MdInventoryCatalog mdCatalog;

    private final ObjectMapper objectMapper;

    public ShiftHandoverReportResponse search(
            RequestContext context,
            ShiftHandoverReportRequest request,
            int page,
            int size,
            ShiftHandoverReportSort sort,
            String direction
    ) {
        validate(context, request, page, size);
        return load(context, request, page, size, sort, direction);
    }

    // Export dùng cùng query, bộ lọc và cách tính với search; vẫn kiểm tra công ty và khoảng giờ.
    public List<ShiftHandoverReportRow> export(
            RequestContext context,
            ShiftHandoverReportRequest request,
            ShiftHandoverReportSort sort,
            String direction
    ) {
        validate(context, request, 0, 1);
        return load(context, request, 0, Integer.MAX_VALUE, sort, direction).content();
    }

    private ShiftHandoverReportResponse load(
            RequestContext context,
            ShiftHandoverReportRequest request,
            int page,
            int size,
            ShiftHandoverReportSort sort,
            String direction
    ) {
        String order = direction == null ? "DESC" : direction.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("ASC", "DESC").contains(order)) {
            throw new BusinessException(ValidationCode.shift_handover_report_sort_direction_invalid);
        }

        ShiftHandoverReportSort reportSort = sort == null ? ShiftHandoverReportSort.QUANTITY : sort;
        MdInventoryCatalog.CatalogReferences references = mdCatalog.references(context,
                repository.findDimensions(context.getCompanyId(), request), true);
        String catalog;
        try {
            catalog = objectMapper.writeValueAsString(Map.of(
                    "items", mdCatalog.itemConfigurations(references.getItems().values()),
                    "sites", references.getSites().values(), "warehouses", references.getWarehouses().values(),
                    "locations", references.getLocations().values()));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize MD shift handover configuration", exception);
        }
        ShiftHandoverReportDataset data = repository.search(context.getCompanyId(), request, page, size, reportSort, order, catalog);
        ReportScalePolicy.Scale scale = scalePolicy.resolve(context);
        List<ShiftHandoverReportRow> content = enrichRows(context, data.rows(), scale, references);
        ShiftHandoverReportTotal totals = roundTotals(data.totals(), scale);
        long totalPages = data.totalElements() / size + (data.totalElements() % size == 0 ? 0 : 1);

        return new ShiftHandoverReportResponse(
                request.getFromDate(),
                request.getToDate(),
                content,
                totals,
                data.totalElements(),
                page,
                size,
                totalPages
        );
    }

    // Chỉ bổ sung danh mục cho trang hiện tại; không thay ID, rowKey hoặc số liệu nguồn.
    private List<ShiftHandoverReportRow> enrichRows(
            RequestContext context,
            List<ShiftHandoverReportRow> rows,
            ReportScalePolicy.Scale scale,
            MdInventoryCatalog.CatalogReferences references
    ) {
        if (rows.isEmpty()) {
            return List.of();
        }

        Map<String, String> userNames = users(context, rows);
        Map<String, String> unitNames = units(context, rows);
        Map<Long, ShiftHandoverReportLocationNode> locations = references.getLocations().values().stream()
                .map(node -> new ShiftHandoverReportLocationNode(
                        node.getId(),
                        node.getWarehouseId(),
                        node.getParentId(),
                        node.getCode(),
                        node.getName(),
                        node.getType()
                ))
                .collect(Collectors.toMap(ShiftHandoverReportLocationNode::id, node -> node));

        return rows.stream()
                .map(source -> enrichRow(source, userNames, unitNames, locations, scale, references))
                .toList();
    }

    private ShiftHandoverReportRow enrichRow(
            ShiftHandoverReportRow source,
            Map<String, String> userNames,
            Map<String, String> unitNames,
            Map<Long, ShiftHandoverReportLocationNode> locations,
            ReportScalePolicy.Scale scale,
            MdInventoryCatalog.CatalogReferences references
    ) {
        ShiftHandoverReportRow row = source.toBuilder().build();
        ItemDTO item = row.getItemId() == null ? null : references.getItems().get(row.getItemId());
        SiteDTO site = row.getSiteId() == null ? null : references.getSites().get(row.getSiteId());
        WarehouseDTO warehouse = row.getWarehouseId() == null ? null : references.getWarehouses().get(row.getWarehouseId());
        WarehouseLocationDTO location = row.getLocationId() == null ? null : references.getLocations().get(row.getLocationId());
        if (location != null && !Objects.equals(location.getWarehouseId(), row.getWarehouseId())) {
            location = null;
        }
        row.setItemCode(item == null ? null : item.getCode());
        row.setItemName(item == null ? null : item.getName());
        row.setSiteCode(site == null ? null : site.getCode());
        row.setSiteName(site == null ? null : site.getName());
        row.setWarehouseCode(warehouse == null ? null : warehouse.getCode());
        row.setWarehouseName(warehouse == null ? null : warehouse.getName());
        row.setWarehouse(row.getWarehouseName());
        row.setLocationCode(location == null ? null : location.getCode());
        row.setLocationName(location == null ? null : location.getName());
        row.setLocationPath(location == null ? null : location.getPathName());
        // Giữ ID cấp vị trí mà SQL dùng để lọc (MIN ID cùng cấp trong cây), map nhãn từ cùng snapshot MD.
        ShiftHandoverReportLocationNode zone = row.getZoneId() == null ? null : locations.get(row.getZoneId());
        ShiftHandoverReportLocationNode rack = row.getRackId() == null ? null : locations.get(row.getRackId());
        ShiftHandoverReportLocationNode cell = row.getRowId() == null ? null : locations.get(row.getRowId());
        if (zone != null && Objects.equals(zone.warehouseId(), row.getWarehouseId())) {
            row.setZone(zone.name());
            row.setZoneCode(zone.code());
            row.setZoneName(zone.name());
        }
        if (rack != null && Objects.equals(rack.warehouseId(), row.getWarehouseId())) {
            row.setRack(rack.name());
            row.setRackCode(rack.code());
            row.setRackName(rack.name());
        }
        if (cell != null && Objects.equals(cell.warehouseId(), row.getWarehouseId())) {
            row.setCell(cell.name());
            row.setCellId(cell.id());
            row.setCellCode(cell.code());
            row.setCellName(cell.name());
            row.setRowCode(cell.code());
            row.setRowName(cell.name());
        }
        row.setCreatorName(userNames.getOrDefault(row.getCreateBy(), row.getCreateBy()));
        String unitCode = row.getUnit() == null ? null : row.getUnit().toUpperCase(Locale.ROOT);
        row.setUnitName(unitNames.getOrDefault(unitCode, row.getUnit()));
        resolveLocation(row, locations);

        row.setTotalQuantity(scale.quantity(row.getTotalQuantity()));
        row.setTotalAmount(scale.amount(row.getTotalAmount()));
        row.setTotalUnitCost(scale.amount(row.getTotalUnitCost()));
        row.setInventoryAmount(scale.amount(row.getInventoryAmount()));
        row.setCostVarianceAmount(scale.amount(row.getCostVarianceAmount()));
        return row;
    }

    // Tổng lấy từ toàn tập SQL trước phân trang, chỉ làm tròn sau khi cộng xong.
    private ShiftHandoverReportTotal roundTotals(
            ShiftHandoverReportTotal totals,
            ReportScalePolicy.Scale scale
    ) {
        return new ShiftHandoverReportTotal(
                scale.quantity(totals.quantity()),
                scale.quantity(totals.increaseQuantity()),
                scale.quantity(totals.decreaseQuantity()),
                scale.amount(totals.amount()),
                scale.amount(totals.inventoryAmount()),
                scale.amount(totals.costVarianceAmount()),
                totals.unit(),
                totals.mixedUnits()
        );
    }

    private void validate(
            RequestContext context,
            ShiftHandoverReportRequest request,
            int page,
            int size
    ) {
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
        Set<String> ids = rows.stream()
                .map(ShiftHandoverReportRow::getCreateBy)
                .filter(Objects::nonNull)
                .filter(id -> !id.equals("system"))
                .collect(Collectors.toSet());
        Map<String, String> names = new HashMap<>();
        if (ids.isEmpty()) {
            return names;
        }

        try {
            var result = userService.getUserInfo(context.getCompanyId(), context.getRequester(), null, ids);
            if (result != null) {
                result.forEach((id, info) -> {
                    if (info == null) {
                        return;
                    }
                    Object name = info.get("fullName");
                    if (name == null || name.toString().isBlank()) {
                        name = info.get("username");
                    }
                    if (name != null && !name.toString().isBlank()) {
                        names.put(id, name.toString());
                    }
                });
            }
        } catch (Exception exception) {
            // UserService khai báo checked Exception; log nguyên nhân và giữ ID, không bỏ movement.
            log.warn("Shift report user names unavailable for company {}; retaining user IDs",
                    context.getCompanyId(), exception);
        }
        return names;
    }

    private Map<String, String> units(RequestContext context, List<ShiftHandoverReportRow> rows) {
        Map<String, String> names = new HashMap<>();
        if (rows.isEmpty()) {
            return names;
        }

        try {
            var result = unitService.getAllUnitInfoByCompany(context.getCompanyId(), "all", 1);
            if (result != null) {
                result.forEach(unit -> {
                    if (unit != null && unit.getCode() != null && unit.getName() != null) {
                        names.putIfAbsent(unit.getCode().toUpperCase(Locale.ROOT), unit.getName());
                    }
                });
            }
        } catch (RuntimeException exception) {
            log.warn("Shift report unit names unavailable for company {}; retaining unit codes",
                    context.getCompanyId(), exception);
        }
        return names;
    }

    // ROW B → RACK R → ZONE Z: đi ngược parent theo ID trong đúng kho.
    // Chu trình hoặc thiếu cha dừng tại chỗ, giữ dòng và đánh dấu thiếu cây danh mục.
    private void resolveLocation(
            ShiftHandoverReportRow row,
            Map<Long, ShiftHandoverReportLocationNode> locations
    ) {
        Long locationId = row.getLocationId();
        Set<Long> visited = new HashSet<>();

        while (locationId != null) {
            var node = locations.get(locationId);
            if (!visited.add(locationId)
                    || node == null
                    || !Objects.equals(node.warehouseId(), row.getWarehouseId())) {
                row.setMissingMasterData(true);
                break;
            }

            WarehouseType type = resolveLocationType(node.type());
            if (type != null) {
                switch (type) {
                    case ZONE -> {
                        if (row.getZone() == null) {
                            row.setZone(node.name());
                            row.setZoneId(node.id());
                            row.setZoneCode(node.code());
                            row.setZoneName(node.name());
                        }
                    }
                    case RACK -> {
                        if (row.getRack() == null) {
                            row.setRack(node.name());
                            row.setRackId(node.id());
                            row.setRackCode(node.code());
                            row.setRackName(node.name());
                        }
                    }
                    case ROW -> {
                        if (row.getCell() == null) {
                            row.setCell(node.name());
                            row.setCellId(node.id());
                            row.setCellCode(node.code());
                            row.setCellName(node.name());
                            row.setRowId(node.id());
                            row.setRowCode(node.code());
                            row.setRowName(node.name());
                        }
                    }
                    case WAREHOUSE -> {
                        // Cấp kho không điền vào các cột Zone/Rack/Cell.
                    }
                }
            }
            locationId = node.parentId();
        }
    }

    // ROW là cấp ô trong enum dùng chung. CELL/BIN là tên đã có trong dữ liệu vị trí,
    // được quy về ROW tại biên đọc; loại chưa nhận diện vẫn cho phép tìm tiếp các cấp cha.
    private WarehouseType resolveLocationType(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (CELL_LOCATION_ALIAS.equals(normalized) || BIN_LOCATION_ALIAS.equals(normalized)) {
            return WarehouseType.ROW;
        }
        return Arrays.stream(WarehouseType.values())
                .filter(type -> type.getValue().equals(normalized))
                .findFirst()
                .orElse(null);
    }
}
