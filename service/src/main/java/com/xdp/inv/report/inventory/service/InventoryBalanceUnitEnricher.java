package com.xdp.inv.report.inventory.service;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRow;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import com.xdp.lib.dto.RequestContext;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class InventoryBalanceUnitEnricher {

    private final UnitSharedService unitSharedService;

    public List<InventoryBalanceReportRow> enrich(
            RequestContext context, List<InventoryBalanceReportRow> rows) {
        Map<String, String> names = unitNames(context.getCompanyId());
        return rows.stream()
                .map(row -> copy(row, names.getOrDefault(row.unit(), row.unit())))
                .toList();
    }

    private Map<String, String> unitNames(Long cid) {
        try {
            return unitSharedService.getAllUnitInfoByCompany(cid, "all", 1).stream()
                    .filter(unit -> unit.getCode() != null)
                    .collect(
                            Collectors.toMap(
                                    UnitInfo::getCode,
                                    unit ->
                                            unit.getName() == null
                                                    ? unit.getCode()
                                                    : unit.getName(),
                                    (first, ignored) -> first));
        } catch (Exception exception) {
            return Map.of();
        }
    }

    private InventoryBalanceReportRow copy(InventoryBalanceReportRow row, String unitName) {
        return new InventoryBalanceReportRow(
                row.siteId(),
                row.siteCode(),
                row.siteName(),
                row.warehouseId(),
                row.warehouseCode(),
                row.warehouseName(),
                row.warehouseType(),
                row.locationType(),
                row.locationId(),
                row.locationCode(),
                row.locationName(),
                row.itemId(),
                row.itemCode(),
                row.itemName(),
                row.goodsTypeId(),
                row.goodsTypeCode(),
                row.goodsTypeName(),
                row.goodsGroupId(),
                row.goodsGroupCode(),
                row.goodsGroupName(),
                row.pricingMethod(),
                row.unit(),
                unitName,
                row.openingQty(),
                row.openingAmount(),
                row.openingAverageCost(),
                row.importQty(),
                row.importAmount(),
                row.exportQty(),
                row.exportAmount(),
                row.closingQty(),
                row.closingAmount(),
                row.closingAverageCost()
        );
    }
}
