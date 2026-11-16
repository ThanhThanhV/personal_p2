package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.dto.report.request.InventoryInboundOutboundRequest;
import com.xdp.inv.dto.report.response.InvHeaderResponse;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.utils.helper.ConfigUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.shared.UnitSharedService;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Deprecated(forRemoval = true)
@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InventoryInboundOutboundService {

    private final MdInventoryCatalog mdCatalog;

    private final InvHeaderRepo invHeaderRepo;

    private final LotMasterRepo lotMasterRepo;
    private final UnitSharedService unitSharedService;
    private final ConfigService configService;

    public List<InventoryInboundOutboundRequest> getReport(Long companyId, InventoryReportFilter search) {
        List<InventoryInboundOutboundRequest> all = loadAllTransactions(companyId);

        if (all.isEmpty())
            return List.of();

        enrichMasterData(companyId, all);

        return groupAndSort(all, companyId);
    }

    // =====================================================
    // LOAD DATA (UNION ALL)
    // =====================================================
    private List<InventoryInboundOutboundRequest> loadAllTransactions(Long cid) {
        MdInventoryCatalog.CatalogReferences references = mdCatalog.references(RequestContext.of(cid, "system"),
                invHeaderRepo.findLegacyReportDimensions(cid));
        Set<Long> averageItemIds = mdCatalog.averageCostItemIds(references.getItems().values());
        Set<Long> otherItemIds = mdCatalog.otherCostItemIds(references.getItems().values());
        List<InventoryInboundOutboundRequest> list = new ArrayList<>();

        list.addAll(map(invHeaderRepo.loadInbound(cid)));
        list.addAll(map(invHeaderRepo.loadOutboundAlert(cid, averageItemIds)));
        list.addAll(map(invHeaderRepo.loadOtherOutbound(cid, otherItemIds)));
        list.addAll(map(invHeaderRepo.loadAdjustment(cid)));
        list.addAll(map(invHeaderRepo.loadTransfer(cid)));
        list.addAll(map(invHeaderRepo.loadLotSplit(cid)));
        list.addAll(map(invHeaderRepo.loadTransferMerge(cid)));
        list.addAll(map(invHeaderRepo.loadStockTakeAdjustments(cid)));

        return list;
    }

    private List<InventoryInboundOutboundRequest> map(List<InvHeaderResponse> rows) {
        return rows.stream().map(this::mapRow).toList();
    }

    private InventoryInboundOutboundRequest mapRow(InvHeaderResponse response) {
        return new InventoryInboundOutboundRequest(response);
    }

    // =====================================================
    // LOAD MASTER DATA 1 LẦN
    // =====================================================
    private void enrichMasterData(Long cid, List<InventoryInboundOutboundRequest> list) {

        Set<Long> itemIds = list.stream().map(InventoryInboundOutboundRequest::getItemId).collect(Collectors.toSet());
        Set<Long> lotIds = list.stream().map(InventoryInboundOutboundRequest::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> siteIds = list.stream().map(InventoryInboundOutboundRequest::getSiteId).collect(Collectors.toSet());
        Set<Long> whIds = list.stream().map(InventoryInboundOutboundRequest::getWarehouseId).collect(Collectors.toSet());

        Map<Long, ItemDTO> itemMap = mdCatalog.itemsByIds(RequestContext.of(cid, "system"), itemIds).values()
                .stream().collect(Collectors.toMap(ItemDTO::getId, e -> e));

        Map<Long, LotMaster> lotMap = lotMasterRepo.findAllByCompanyIdAndIdIn(cid, lotIds)
                .stream().collect(Collectors.toMap(LotMaster::getId, e -> e));

        Map<Long, SiteDTO> siteMap = mdCatalog.sitesByIds(RequestContext.of(cid, "system"), siteIds).values()
                .stream().collect(Collectors.toMap(SiteDTO::getId, e -> e));

        Map<Long, WarehouseDTO> whMap = mdCatalog.warehousesByIds(RequestContext.of(cid, "system"), whIds).values()
                .stream().collect(Collectors.toMap(WarehouseDTO::getId, e -> e));

        Set<String> unitCodes = itemMap.values().stream().map(ItemDTO::getUnit).collect(Collectors.toSet());
        Map<String, UnitInfo> unitMap = unitSharedService
                .getAllUnitInfoByCompany(cid, "all", 1)
                .stream()
                .collect(Collectors.toMap(
                        UnitInfo::getCode,
                        Function.identity(),
                        (existing, replacement) -> existing
                ));

        for (InventoryInboundOutboundRequest t : list) {

            ItemDTO item = itemMap.get(t.getItemId());
            if (item != null) {
                t.setItemCode(item.getCode());
                t.setItemName(item.getName());

                UnitInfo u = unitMap.get(item.getUnit());
                if (u != null)
                    t.setUnitName(u.getName());
            }

            LotMaster lot = lotMap.get(t.getLotId());
            if (lot != null)
                t.setLotCode(lot.getCode());

            SiteDTO s = siteMap.get(t.getSiteId());
            if (s != null) {
                t.setSiteCode(s.getCode());
                t.setSiteName(s.getName());
            }

            WarehouseDTO w = whMap.get(t.getWarehouseId());
            if (w != null) {
                t.setWarehouseCode(w.getCode());
                t.setWarehouseName(w.getName());
            }
        }
    }

    // =====================================================
    // GROUP + SUM + SORT
    // =====================================================
    private List<InventoryInboundOutboundRequest> groupAndSort(List<InventoryInboundOutboundRequest> list, Long cid) {

        record Key(
                String warehouse,
                String itemCode,
                String itemName,
                String transactionType,
                LocalDateTime date,
                String documentNo,
                String lotCode,
                String unit,
                String type
        ) {
        }

        Map<Key, InventoryInboundOutboundRequest> map = new LinkedHashMap<>();
        int scale = configService.getScale(cid);
        int exScale = configService.getExScale(cid);

        for (InventoryInboundOutboundRequest t : list) {

            t.setQuantity(ConfigUtils.scale(t.getQuantity(), exScale));
            t.setUnitCost(ConfigUtils.scale(t.getUnitCost(), scale));
            t.setAmount(ConfigUtils.scale(t.getAmount(), scale));

            Key key = new Key(
                    t.getWarehouseName(),
                    t.getItemCode(),
                    t.getItemName(),
                    t.getCodeTransaction(),
                    t.getTransDate(),
                    t.getDocumentNumber(),
                    t.getLotCode(),
                    t.getUnitName(),
                    t.getTransactionType()
            );

            map.compute(key, (k, v) -> {
                if (v == null)
                    return t;

                BigDecimal vQty = ConfigUtils.scale(v.getQuantity(), scale);
                BigDecimal tQty = ConfigUtils.scale(t.getQuantity(), scale);

                BigDecimal vCost = ConfigUtils.scale(v.getUnitCost(), scale);
                BigDecimal tCost = ConfigUtils.scale(t.getUnitCost(), scale);

                BigDecimal vAmount = ConfigUtils.scale(v.getAmount(), scale);
                BigDecimal tAmount = ConfigUtils.scale(t.getAmount(), scale);

                v.setQuantity(vQty.add(tQty));
                v.setUnitCost(vCost.add(tCost));
                v.setAmount(vAmount.add(tAmount));

                return v;
            });
        }

        return map.values().stream()
                .filter(Objects::nonNull) // Cách nhanh nhất: Bỏ qua các phần tử null hoàn toàn
                .sorted(Comparator.comparing(InventoryInboundOutboundRequest::getQuantity, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

}
