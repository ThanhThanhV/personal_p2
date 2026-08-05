package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.response.InvHeaderResponse;
import com.xdp.inv.dto.report.request.TransactionRequest;
import com.xdp.inv.dto.report.response.ItemHistoryReportServiceResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.ConfigService;

import com.xdp.inv.utils.helper.ConfigUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ItemHistoryReportService {

    private final InvHeaderRepo invHeaderRepo;
    private final ItemRepo itemRepo;
    private final WarehouseRepo warehouseRepo;
    private final SiteRepo siteRepo;
    private final LotMasterRepo lotMasterRepo;
    private final ConfigService configService;


    public List<ItemHistoryReportServiceResponse> getInventoryReport(Long companyId) {
        try {
            // 1. Lấy tất cả giao dịch thô từ 8 nguồn
            List<TransactionRequest> allTransactions = new ArrayList<>();
            allTransactions.addAll(convertToDTO(invHeaderRepo.loadInbound(companyId)));
            allTransactions.addAll(convertToDTO(invHeaderRepo.loadOutboundAlertS(companyId)));
            allTransactions.addAll(convertToDTO(invHeaderRepo.loadOtherOutboundS(companyId)));
            allTransactions.addAll(convertToDTO(invHeaderRepo.loadAdjustmentS(companyId)));
            allTransactions.addAll(convertToDTO(invHeaderRepo.loadStockTakeAdjustmentS(companyId)));
            allTransactions.addAll(convertToDTO(invHeaderRepo.loadTransferS(companyId)));
            allTransactions.addAll(convertToDTO(invHeaderRepo.loadLotSplitS(companyId)));
            allTransactions.addAll(convertToDTO(invHeaderRepo.loadTransferMergeS(companyId)));

            log.info("Total raw transactions after conversion: {}", allTransactions.size());

            // (Tuỳ chọn) Lọc theo một item để debug, có thể bỏ comment nếu cần
//             List<TransactionRequest> filteredByItem = allTransactions.parallelStream()
//                     .filter(t -> t.getItemCode().equals(614472738736640L))
//                     .collect(Collectors.toList());
            // List<TransactionRequest> workList = filteredByItem;
            List<TransactionRequest> workList = allTransactions; // nếu không lọc

            // 2. Loại bỏ các dòng trùng lặp hoàn toàn
            Map<String, TransactionRequest> uniqueMap = new LinkedHashMap<>();
            for (TransactionRequest trans : workList) {
                String uniqueKey = buildUniqueKey(trans);
                uniqueMap.putIfAbsent(uniqueKey, trans);
            }
            List<TransactionRequest> uniqueTransactions = new ArrayList<>(uniqueMap.values());
            log.info("After removing duplicates: {} (original: {})", uniqueTransactions.size(), workList.size());

            // 3. Load danh mục ánh xạ (id -> name)
            Map<Long, String> itemNameMap = loadItemMap(companyId);
            Map<Long, String> siteNameMap = loadSiteMap(companyId);
            Map<Long, String> warehouseNameMap = loadWarehouseMap(companyId);
            Map<Long, String> lotCodeMap = loadLotCodeMap(companyId);
            // Load baseUnit chỉ theo các itemId thực có trong transactions
            Set<Long> itemIds = uniqueTransactions.stream()
                    .map(TransactionRequest::getItemId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            Map<Long, String> itemBaseUnitMap = loadItemBaseUnitMap(companyId, itemIds);

            // 4. Nhóm dữ liệu với key đầy đủ (bao gồm documentNumber và canceled)
            Map<GroupKey, Accumulator> groupMap = new HashMap<>();

            for (TransactionRequest trans : uniqueTransactions) {
                String itemName = itemNameMap.get(trans.getItemId());
                String siteName = siteNameMap.get(trans.getSiteId());
                String warehouseName = warehouseNameMap.get(trans.getWarehouseId());
                String lotCode = lotCodeMap.get(trans.getLotId());

                GroupKey key = new GroupKey(
                        trans.getItemId(),
                        itemName,
                        siteName,
                        warehouseName,
                        trans.getTransactionType(),
                        lotCode,
                        trans.getTransactionCode(),
                        trans.getDocumentNumber(),
                        trans.getTransDate(),
                        trans.getCanceled(),
                        trans.getRefCode(),
                        trans.getRefType(),
                        trans.getUnit()  // đơn vị quy đổi từ inv_transaction.unit
                );

                Accumulator acc = groupMap.computeIfAbsent(key, k -> new Accumulator());
                acc.addQuantity(trans.getQuantity());
                acc.addUnitCost(trans.getUnitCost());
                acc.addAmount(trans.getAmount());
            }

            log.info("Number of groups after grouping: {}", groupMap.size());

            // 5. Chuyển thành list kết quả
            int scale = configService.getScale(companyId);
            int exScale = configService.getExScale(companyId);
            List<ItemHistoryReportServiceResponse> result = new ArrayList<>();
            for (Map.Entry<GroupKey, Accumulator> entry : groupMap.entrySet()) {
                GroupKey key = entry.getKey();
                Accumulator acc = entry.getValue();

                ItemHistoryReportServiceResponse dto = new ItemHistoryReportServiceResponse();
                dto.setItemName(key.itemName);
                dto.setSiteName(key.siteName);
                dto.setWarehouseName(key.warehouseName);
                dto.setTransactionType(key.transactionType);
                dto.setBatchNumber(key.lotCode);
                dto.setTransactionCode(key.transactionCode);
                dto.setTransactionDate(key.transDateTime);
                dto.setQuantity(ConfigUtils.scale(acc.getQuantitySum(), exScale));
                dto.setUnitCost(ConfigUtils.scale(acc.getUnitCostSum(), scale));
                dto.setAmount(ConfigUtils.scale(acc.getAmountSum(), scale));
                dto.setCanceled(key.canceled);
                dto.setRefCode(key.refCode);
                dto.setRefType(key.refType);
                dto.setBaseUnit(itemBaseUnitMap.get(key.itemId));
                dto.setExchangeUnit(key.unit);

                result.add(dto);
            }

            // 6. Sắp xếp theo số lượng giảm dần
            result.sort((a, b) -> b.getQuantity().compareTo(a.getQuantity()));

            log.info("Final result size: {}", result.size());
            return result;
        } catch (Exception e) {
            log.error("Error generating inventory report for companyId: {}", companyId, e);
            throw new RuntimeException("Failed to generate inventory report: " + e.getMessage(), e);
        }
    }

    private Map<Long, String> loadItemBaseUnitMap(Long companyId, Set<Long> itemIds) {
        try {
            if (itemIds == null || itemIds.isEmpty()) return Collections.emptyMap();
            List<Item> items = itemRepo.findAllByIdInAndCompanyId(itemIds, companyId);
            if (items == null) return Collections.emptyMap();
            Map<Long, String> map = new HashMap<>();
            for (Item item : items) {
                if (item != null && item.getId() != null) {
                    map.put(item.getId(), item.getUnit());
                }
            }
            return map;
        } catch (Exception e) {
            log.error("Failed to load item base unit map for companyId: {}", companyId, e);
            return Collections.emptyMap();
        }
    }

    // Tạo key duy nhất để loại bỏ duplicate
    private String buildUniqueKey(TransactionRequest trans) {
        return trans.getItemId() + "|" +
                trans.getTransactionCode() + "|" +
                trans.getDocumentNumber() + "|" +
                trans.getTransDate() + "|" +
                trans.getLotId() + "|" +
                trans.getSiteId() + "|" +
                trans.getWarehouseId() + "|" +
                trans.getQuantity() + "|" +
                trans.getUnitCost() + "|" +
                trans.getAmount() + "|" +
                trans.getTransactionType() + "|" +
                trans.getCanceled() + "|" +
                trans.getRefCode() + "|" +
                trans.getRefType();
    }

    // Hàm chuyển đổi từ Object[] của native query sang TransactionRequest
    private List<TransactionRequest> convertToDTO(List<InvHeaderResponse> responses) {
        if (ObjectUtils.isEmpty(responses)) return Collections.emptyList();
        List<TransactionRequest> list = new ArrayList<>();
        int errorCount = 0;
        for (InvHeaderResponse response : responses) {
            if (response == null) continue;
            try {
                list.add(TransactionRequest.convertDTO(response));
            } catch (Exception e) {
                errorCount++;
                log.warn("Error converting row to TransactionRequest: {}", response, e);
            }
        }
        log.info("convertToDTO: received {} rows, converted {} rows, errors {}", responses.size(), list.size(), errorCount);
        return list;
    }

    // Các hàm load map với xử lý an toàn
    private Map<Long, String> loadItemMap(Long companyId) {
        try {
            List<Item> items = itemRepo.findByCompanyId(companyId);
            if (items == null) {
                return Collections.emptyMap();
            }
            Map<Long, String> map = new HashMap<>();
            for (Item item : items) {
                if (item != null && item.getId() != null) {
                    map.put(item.getId(), item.getName());
                }
            }
            return map;
        } catch (Exception e) {
            log.error("Failed to load item map for companyId: {}", companyId, e);
            return Collections.emptyMap();
        }
    }

    private Map<Long, String> loadSiteMap(Long companyId) {
        try {
            return siteRepo.findByCompanyId(companyId).stream()
                    .filter(Objects::nonNull)
                    .collect(Collectors.toMap(
                            Site::getId,
                            Site::getName,
                            (v1, v2) -> v1
                    ));
        } catch (Exception e) {
            log.error("Failed to load site map for companyId: {}", companyId, e);
            return Collections.emptyMap();
        }
    }

    private Map<Long, String> loadWarehouseMap(Long companyId) {
        try {
            return warehouseRepo.findByCompanyId(companyId).stream()
                    .filter(Objects::nonNull)
                    .collect(Collectors.toMap(
                            Warehouse::getId,
                            Warehouse::getName,
                            (v1, v2) -> v1
                    ));
        } catch (Exception e) {
            log.error("Failed to load warehouse map for companyId: {}", companyId, e);
            return Collections.emptyMap();
        }
    }

    private Map<Long, String> loadLotCodeMap(Long companyId) {
        try {
            return lotMasterRepo.findByCompanyId(companyId).stream()
                    .filter(Objects::nonNull)
                    .collect(Collectors.toMap(
                            LotMaster::getId,
                            LotMaster::getCode,
                            (v1, v2) -> v1
                    ));
        } catch (Exception e) {
            log.error("Failed to load lot code map for companyId: {}", companyId, e);
            return Collections.emptyMap();
        }
    }

    // Accumulator inner class
    private static class Accumulator {
        private BigDecimal quantitySum = BigDecimal.ZERO;
        private BigDecimal unitCostSum = BigDecimal.ZERO;
        private BigDecimal amountSum = BigDecimal.ZERO;

        public void addQuantity(BigDecimal q) {
            if (q != null) quantitySum = quantitySum.add(q);
        }

        public void addUnitCost(BigDecimal u) {
            if (u != null) unitCostSum = unitCostSum.add(u);
        }

        public void addAmount(BigDecimal a) {
            if (a != null) amountSum = amountSum.add(a);
        }

        public BigDecimal getQuantitySum() {
            return quantitySum;
        }

        public BigDecimal getUnitCostSum() {
            return unitCostSum;
        }

        public BigDecimal getAmountSum() {
            return amountSum;
        }
    }

    // GroupKey với LocalDateTime để giữ nguyên giờ, đã bổ sung documentNumber và canceled vào equals/hashCode
    private static class GroupKey {
        private final Long itemId;
        private final String itemName;
        private final String siteName;
        private final String warehouseName;
        private final String transactionType;
        private final String lotCode;
        private final String transactionCode;
        private final String documentNumber;
        private final LocalDateTime transDateTime;
        private final Boolean canceled;
        private final String refCode;
        private final String refType;
        private final String unit;

        GroupKey(Long itemId, String itemName, String siteName, String warehouseName,
                 String transactionType, String lotCode, String transactionCode,
                 String documentNumber, LocalDateTime transDateTime, Boolean canceled,
                 String refCode, String refType, String unit
        ) {
            this.itemId = itemId;
            this.itemName = itemName;
            this.siteName = siteName;
            this.warehouseName = warehouseName;
            this.transactionType = transactionType;
            this.lotCode = lotCode;
            this.transactionCode = transactionCode;
            this.documentNumber = documentNumber;
            this.transDateTime = transDateTime;
            this.canceled = canceled;
            this.refCode = refCode;
            this.refType = refType;
            this.unit = unit;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            GroupKey groupKey = (GroupKey) o;
            return Objects.equals(itemId, groupKey.itemId) &&
                    Objects.equals(itemName, groupKey.itemName) &&
                    Objects.equals(siteName, groupKey.siteName) &&
                    Objects.equals(warehouseName, groupKey.warehouseName) &&
                    Objects.equals(transactionType, groupKey.transactionType) &&
                    Objects.equals(lotCode, groupKey.lotCode) &&
                    Objects.equals(transactionCode, groupKey.transactionCode) &&
                    Objects.equals(documentNumber, groupKey.documentNumber) &&
                    Objects.equals(transDateTime, groupKey.transDateTime) &&
                    Objects.equals(canceled, groupKey.canceled) &&
                    Objects.equals(refCode, groupKey.refCode) &&
                    Objects.equals(refType, groupKey.refType) &&
                    Objects.equals(unit, groupKey.unit);
        }

        @Override
        public int hashCode() {
            return Objects.hash(itemId, itemName, siteName, warehouseName, transactionType,
                    lotCode, transactionCode, documentNumber, transDateTime, canceled, refCode, refType, unit);
        }
    }

    // Các hàm chuyển đổi an toàn
    private Long toLong(Object obj) {
        if (obj == null) return null;
        if (obj instanceof Number) return ((Number) obj).longValue();
        try {
            return Long.parseLong(obj.toString());
        } catch (NumberFormatException e) {
            log.warn("Cannot parse to Long: {}", obj);
            return null;
        }
    }

    private String toString(Object obj) {
        return obj == null ? null : obj.toString();
    }

    /*private LocalDateTime toLocalDateTime(Object obj) {
        if (obj == null) return null;
        if (obj instanceof java.sql.Timestamp) {
            return ((java.sql.Timestamp) obj).toLocalDateTime();
        }
        if (obj instanceof java.sql.Instant) {
            return ((java.sql.Instant) obj).toLocalDate().atStartOfDay();
        }
        if (obj instanceof LocalDateTime) return (LocalDateTime) obj;
        log.warn("Cannot convert to LocalDateTime: {}", obj);
        return null;
    }*/

    private BigDecimal toBigDecimal(Object obj) {
        if (obj == null) return null;
        if (obj instanceof BigDecimal) return (BigDecimal) obj;
        if (obj instanceof Number) return BigDecimal.valueOf(((Number) obj).doubleValue());
        try {
            return new BigDecimal(obj.toString());
        } catch (NumberFormatException e) {
            log.warn("Cannot parse to BigDecimal: {}", obj);
            return null;
        }
    }
}