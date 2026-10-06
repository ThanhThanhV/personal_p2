package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.response.InvHeaderResponse;
import com.xdp.inv.dto.report.request.InventoryInboundOutboundRequest;
import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.utils.helper.ConfigUtils;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InventoryInboundOutboundService {

    private final InvHeaderRepo invHeaderRepo;
    private final ItemRepo itemRepo;
    private final WarehouseRepo warehouseRepo;
    private final SiteRepo siteRepo;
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
        List<InventoryInboundOutboundRequest> list = new ArrayList<>();

        list.addAll(map(invHeaderRepo.loadInbound(cid)));
        list.addAll(map(invHeaderRepo.loadOutboundAlert(cid)));
        list.addAll(map(invHeaderRepo.loadOtherOutbound(cid)));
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

        Map<Long, Item> itemMap = itemRepo.findAllByCompanyIdAndIdIn(cid, itemIds)
                .stream().collect(Collectors.toMap(Item::getId, e -> e));

        Map<Long, LotMaster> lotMap = lotMasterRepo.findAllByCompanyIdAndIdIn(cid, lotIds)
                .stream().collect(Collectors.toMap(LotMaster::getId, e -> e));

        Map<Long, Site> siteMap = siteRepo.findAllByCompanyIdAndIdIn(cid, siteIds)
                .stream().collect(Collectors.toMap(Site::getId, e -> e));

        Map<Long, Warehouse> whMap = warehouseRepo.findAllByCompanyIdAndIdIn(cid, whIds)
                .stream().collect(Collectors.toMap(Warehouse::getId, e -> e));

        Set<String> unitCodes = itemMap.values().stream().map(Item::getUnit).collect(Collectors.toSet());
        Map<String, UnitInfo> unitMap = unitSharedService
                .getAllUnitInfoByCompany(cid, "all", 1)
                .stream()
                .collect(Collectors.toMap(
                        UnitInfo::getCode,
                        Function.identity(),
                        (existing, replacement) -> existing
                ));

        for (InventoryInboundOutboundRequest t : list) {

            Item item = itemMap.get(t.getItemId());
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

            Site s = siteMap.get(t.getSiteId());
            if (s != null) {
                t.setSiteCode(s.getCode());
                t.setSiteName(s.getName());
            }

            Warehouse w = whMap.get(t.getWarehouseId());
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

    private Long toLong(Object o) {
        if (o == null) return null;
        if (o instanceof Long l) return l;
        if (o instanceof Integer i) return i.longValue();
        if (o instanceof BigInteger b) return b.longValue();
        return Long.valueOf(o.toString());
    }

    private String toStr(Object o) {
        return o == null ? null : o.toString();
    }

    private Boolean toBool(Object o) {
        if (o == null) return false;
        if (o instanceof Boolean b) return b;
        if (o instanceof Number n) return n.intValue() != 0;
        String s = o.toString().toLowerCase();
        return s.equals("true") || s.equals("1") || s.equals("yes");
    }

    private BigDecimal toBigs(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal b) return b;
        if (o instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        return new BigDecimal(o.toString());
    }

    /*private LocalDateTime toDateTime(Object o) {
        if (o == null) return null;

        if (o instanceof Timestamp t)
            return t.toLocalDateTime();

        if (o instanceof LocalDateTime ldt)
            return ldt;

        if (o instanceof Instant d)
            return d.toInstant()
                    .atZone(ZoneId.systemDefault())
                    .toLocalDateTime();

        throw new RuntimeException("Unknown date type: " + o.getClass());
    }*/

}
