package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.dto.report.request.SlowMovingRequest;
import com.xdp.inv.dto.report.request.SlowMovingRowRequest;
import com.xdp.inv.dto.report.response.SlowMovingResponse;
import com.xdp.inv.dto.response.LocationResolved;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.utils.helper.ConfigUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.user.share.UserService;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Deprecated(forRemoval = true)
@Service
@RequiredArgsConstructor
@Slf4j
public class SlowMovingReportService {

    private final MdInventoryCatalog mdCatalog;

    private final InvHeaderRepo invHeaderRepo;

    private final UnitSharedService unitSharedService;
    private final LotMasterRepo lotMasterRepo;
    private final UserService userService;
    private final ConfigService configService;

    public List<SlowMovingResponse> generateReport(Long companyId, InventoryReportFilter search, String uid) {
        RequestContext context = RequestContext.of(companyId, uid);
        MdInventoryCatalog.CatalogReferences references = mdCatalog.references(
                context, invHeaderRepo.findLegacyReportDimensions(companyId), true);
        Set<Long> averageItemIds = mdCatalog.averageCostItemIds(references.getItems().values());
        Set<Long> otherItemIds = mdCatalog.otherCostItemIds(references.getItems().values());
        // 1. Lấy tất cả giao dịch từ các nguồn
        List<SlowMovingRequest> allTransactions = new ArrayList<>();

        List<SlowMovingRequest> inbound = convertToDTO(invHeaderRepo.Inbound(companyId), references);
        List<SlowMovingRequest> outboundAvg =
                convertToDTO(invHeaderRepo.loadOutboundAverage(companyId, averageItemIds), references);
        List<SlowMovingRequest> outboundOther =
                convertToDTO(invHeaderRepo.loadOutboundOther(companyId, otherItemIds), references);
        List<SlowMovingRequest> adjustment = convertToDTO(invHeaderRepo.Adjustment(companyId), references);
        List<SlowMovingRequest> stockTakeAdj =
                convertToDTO(invHeaderRepo.StockTakeAdjustment(companyId), references);
        List<SlowMovingRequest> transfer = convertToDTO(invHeaderRepo.Transfer(companyId), references);
        List<SlowMovingRequest> lotSplit = convertToDTO(invHeaderRepo.LotSplit(companyId), references);
        List<SlowMovingRequest> transferMerge =
                convertToDTO(invHeaderRepo.TransferMerge(companyId), references);

        log.info("Inbound: {}", inbound.size());
        log.info("OutboundAvg: {}", outboundAvg.size());
        log.info("OutboundOther: {}", outboundOther.size());
        log.info("Adjustment: {}", adjustment.size());
        log.info("StockTakeAdjustment: {}", stockTakeAdj.size());
        log.info("Transfer: {}", transfer.size());
        log.info("LotSplit: {}", lotSplit.size());
        log.info("TransferMerge: {}", transferMerge.size());

        allTransactions.addAll(inbound);
        allTransactions.addAll(outboundAvg);
        allTransactions.addAll(outboundOther);
        allTransactions.addAll(adjustment);
        allTransactions.addAll(stockTakeAdj);
        allTransactions.addAll(transfer);
        allTransactions.addAll(lotSplit);
        allTransactions.addAll(transferMerge);

        // 2. Map thông tin vị trí kho
        Map<String, LocationResolved> locationMap = mdCatalog.locationNames(references);

        // 3. Map các danh mục
        Map<String, ItemDTO> itemMap = references.getItems().values().stream()
                .filter(item -> item.getCode() != null)
                .collect(Collectors.toMap(ItemDTO::getCode, item -> item, (first, ignored) -> first));
        Map<String, String> unitNameMap = getUnitNameMap(companyId);
        Map<String, String> siteNameMap = references.getSites().values().stream()
                .filter(site -> site.getCode() != null && site.getName() != null)
                .collect(Collectors.toMap(SiteDTO::getCode, SiteDTO::getName, (first, ignored) -> first));
        Map<String, String> lotCodeMap = getLotCodeMap(companyId);
        Map<String, BigDecimal> lotAvailableMap = getLotAvailableMap(companyId);
        Map<String, BigDecimal> lotTotalAmountMap = getLotTotalAmountMap(companyId); // Thêm map total_amount

        // 4. Map thông tin người tạo
        Map<String, String> userFullNameMap = getUserFullNameMap(companyId, allTransactions, uid);

        // 5. Tạo danh sách chi tiết (ReportRow)
        List<SlowMovingRowRequest> detailRows = new ArrayList<>();
        for (SlowMovingRequest txn : allTransactions) {
            SlowMovingRowRequest row = buildReportRow(txn, locationMap, itemMap, unitNameMap,
                    siteNameMap, lotCodeMap, lotAvailableMap, lotTotalAmountMap, userFullNameMap);
            if (row != null) {
                detailRows.add(row);
            }
        }

        // 6. Lọc theo ngày nếu có
        if (search.getFromDate() != null && search.getToDate() != null) {
            detailRows = detailRows.stream()
                    .filter(r -> r.getTransDate() != null
                            && !r.getTransDate().isBefore(search.getFromDate())
                            && !r.getTransDate().isAfter(search.getToDate()))
                    .collect(Collectors.toList());
        }

        // 7. Chuyển đổi từng dòng chi tiết thành response
        List<SlowMovingResponse> result = detailRows.stream()
                .map(this::convertToResponse).sorted(Comparator.comparing(SlowMovingResponse::getStorageDays,
                        Comparator.nullsLast(Comparator.reverseOrder()))).collect(Collectors.toList());
        // normalized response
        int scale = configService.getScale(companyId);
        int exScale = configService.getExScale(companyId);
        for (SlowMovingResponse r : result) {
            r.setQuantity(ConfigUtils.scale(r.getQuantity(), exScale));
            r.setUnitCost(ConfigUtils.scale(r.getUnitCost(), scale));
            r.setAmount(ConfigUtils.scale(r.getAmount(), scale));
            r.setAvailable(ConfigUtils.scale(r.getAvailable(), exScale));
        }

        return result;
    }

    // ========== CÁC HÀM HỖ TRỢ ==========

    private List<SlowMovingRequest> convertToDTO(List<Object[]> rawList,
                                                 MdInventoryCatalog.CatalogReferences references) {
        List<SlowMovingRequest> result = new ArrayList<>();
        for (Object[] row : rawList) {
            try {
                SlowMovingRequest dto = new SlowMovingRequest();
                ItemDTO value0 = row[0] == null ? null
                        : references.getItems().get(((Number) row[0]).longValue());
                dto.setItemCode(value0 == null ? null : value0.getCode());
                dto.setTransactionCode(toString(row[1]));
                dto.setDocumentNumber(toString(row[2]));
                dto.setTransDate(toLocalDateTime(row[3]));
                dto.setLotCode(toString(row[4]));
                SiteDTO value5 = row[5] == null ? null
                        : references.getSites().get(((Number) row[5]).longValue());
                dto.setSiteCode(value5 == null ? null : value5.getCode());
                WarehouseDTO value6 = row[6] == null ? null
                        : references.getWarehouses().get(((Number) row[6]).longValue());
                dto.setWarehouseCode(value6 == null ? null : value6.getCode());
                WarehouseLocationDTO value7 = row[7] == null ? null
                        : references.getLocations().get(((Number) row[7]).longValue());
                dto.setLocationCode(value7 == null ? null : value7.getCode());
                dto.setDescription(toString(row[8]));
                dto.setCreateBy(toString(row[9]));
                dto.setQuantity(toBigDecimal(row[10]));
                dto.setUnitCost(toBigDecimal(row[11]));
                dto.setAmount(toBigDecimal(row[12]));
                dto.setTransactionType(toString(row[13]));
                dto.setCanceled(toBoolean(row[14]));
                dto.setRefCode(toString(row[15]));
                dto.setRefType(toString(row[16]));
                result.add(dto);
            } catch (Exception e) {
                log.error("Lỗi convert dòng dữ liệu: {}", Arrays.toString(row), e);
            }
        }
        return result;
    }

    private Map<String, String> getUnitNameMap(Long companyId) {
        return unitSharedService
                .getAllUnitInfoByCompany(companyId, "all", 1)
                .stream()
                .collect(Collectors.toMap(
                        UnitInfo::getCode,
                        UnitInfo::getName,
                        (existing, replacement) -> existing // giữ cái cũ
                ));
    }

    private Map<String, String> getLotCodeMap(Long companyId) {
        List<LotMaster> lots = lotMasterRepo.findByCompanyId(companyId);
        return lots.stream().filter(lot -> lot.getCode() != null).collect(Collectors.toMap(LotMaster::getCode, LotMaster::getCode, (a, b) -> a));
    }

    private Map<String, BigDecimal> getLotAvailableMap(Long companyId) {
        List<LotMaster> lots = lotMasterRepo.findByCompanyId(companyId);
        return lots.stream()
                .filter(lot -> lot.getCode() != null && lot.getAvailable() != null)
                .collect(Collectors.toMap(
                        LotMaster::getCode,
                        lot -> lot.getAvailable(),
                        (a, b) -> a
                ));
    }

    private Map<String, BigDecimal> getLotTotalAmountMap(Long companyId) {
        List<LotMaster> lots = lotMasterRepo.findByCompanyId(companyId);
        return lots.stream()
                .filter(lot -> lot.getCode() != null && lot.getTotalAmount() != null)
                .collect(Collectors.toMap(
                        LotMaster::getCode,
                        LotMaster::getTotalAmount,
                        (a, b) -> a
                ));
    }

    private Map<String, String> getUserFullNameMap(Long companyId, List<SlowMovingRequest> transactions, String currentUid) {
        Set<String> userIds = transactions.stream()
                .map(SlowMovingRequest::getCreateBy)
                .filter(c -> c != null && !"system".equals(c))
                .collect(Collectors.toSet());

        if (userIds.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<String, String> fullNameMap = new HashMap<>();
        try {
            Map<String, Map<String, Object>> userInfoMap = userService.getUserInfo(companyId, currentUid, null, userIds);
            if (userInfoMap != null) {
                for (Map.Entry<String, Map<String, Object>> entry : userInfoMap.entrySet()) {
                    String uid = entry.getKey();
                    Map<String, Object> info = entry.getValue();

                    String fullName = info.getOrDefault("fullName", "").toString();

                    if (fullName.isEmpty()) {
                        fullName = info.getOrDefault("username", uid).toString();
                    }

                    fullNameMap.put(uid, fullName);
                }
            }
        } catch (Exception e) {
            log.error("Lỗi khi lấy thông tin user từ UserService: {}", e.getMessage(), e);
        }
        return fullNameMap;
    }

    private SlowMovingRowRequest buildReportRow(SlowMovingRequest txn,
                                                Map<String, LocationResolved> locationMap,
                                                Map<String, ItemDTO> itemMap,
                                                Map<String, String> unitNameMap,
                                                Map<String, String> siteNameMap,
                                                Map<String, String> lotCodeMap,
                                                Map<String, BigDecimal> lotAvailableMap,
                                                Map<String, BigDecimal> lotTotalAmountMap,
                                                Map<String, String> userFullNameMap) {

        String siteName = siteNameMap.get(txn.getSiteCode());
        if (siteName == null) {
            log.debug("Bỏ qua giao dịch do không tìm thấy site: {}", txn.getSiteCode());
            return null;
        }

        ItemDTO itemInfo = itemMap.get(txn.getItemCode());
        if (itemInfo == null) {
            log.debug("Bỏ qua giao dịch do không tìm thấy item: {}", txn.getItemCode());
            return null;
        }

        String unitCode = itemInfo.getUnit();
        String unitName = unitNameMap.get(unitCode);
        if (unitCode == null || unitName == null) {
            log.debug("Bỏ qua giao dịch do không tìm thấy đơn vị tính: {}", unitCode);
            return null;
        }

        String lotCode = lotCodeMap.get(txn.getLotCode());
        if (lotCode == null) {
            log.debug("Bỏ qua giao dịch do không tìm thấy lô: {}", txn.getLotCode());
            return null;
        }

        LocationResolved loc = locationMap.get(txn.getLocationCode());
        if (loc == null) {
            log.debug("Không tìm thấy vị trí kho: {}, vẫn đưa vào báo cáo", txn.getLocationCode());
        }

        SlowMovingRowRequest row = new SlowMovingRowRequest();
        row.setSiteName(siteName);
        row.setWarehouse(loc != null ? loc.getWarehouse() : null);
        row.setZone(loc != null ? loc.getZone() : null);
        row.setRack(loc != null ? loc.getRack() : null);
        row.setCell(loc != null ? loc.getCell() : null);

        if ("system".equals(txn.getCreateBy())) {
            row.setCreateBy("system");
        } else {
            String fullName = userFullNameMap.get(txn.getCreateBy());
            row.setCreateBy(fullName != null ? fullName : txn.getCreateBy());
        }

        row.setItemCode(itemInfo.getCode());
        row.setItemName(itemInfo.getName());
        row.setUnitName(unitName);
        row.setDocumentNumber(txn.getDocumentNumber());
        row.setTransactionType(txn.getTransactionType());
        row.setTransactionCode(txn.getTransactionCode());
        row.setTransDate(txn.getTransDate());
        row.setLotCode(lotCode);
        row.setDescription(txn.getDescription() != null ? txn.getDescription() : " ");
        row.setQuantity(txn.getQuantity());
        row.setUnitCost(txn.getUnitCost());

        // Lấy số lượng tồn kho hiện tại của lô
        BigDecimal available = lotAvailableMap.get(txn.getLotCode());
        row.setAvailable(available != null ? available : BigDecimal.ZERO);

        // Lấy tổng giá trị tồn kho (total_amount) từ lot_master
        BigDecimal totalAmount = lotTotalAmountMap.get(txn.getLotCode());
        row.setAmount(totalAmount != null ? totalAmount : BigDecimal.ZERO);

        // Tính thời gian tồn kho (ngày)
        if (txn.getTransDate() != null) {
            long days = ChronoUnit.DAYS.between(txn.getTransDate(), LocalDateTime.now());
            row.setStorageDays(days);
        } else {
            row.setStorageDays(null);
        }
        row.setCanceled(txn.getCanceled());
        row.setRefCode(txn.getRefCode());
        row.setRefType(txn.getRefType());
        return row;
    }

    private SlowMovingResponse convertToResponse(SlowMovingRowRequest row) {
        SlowMovingResponse response = new SlowMovingResponse();
        response.setSiteName(row.getSiteName());
        response.setWarehouse(row.getWarehouse());
        response.setZone(row.getZone());
        response.setRack(row.getRack());
        response.setCell(row.getCell());
        response.setCreateBy(row.getCreateBy());
        response.setItemCode(row.getItemCode());
        response.setItemName(row.getItemName());
        response.setDocumentNumber(row.getDocumentNumber());
        response.setTransactionType(row.getTransactionType());
        response.setTransactionCode(row.getTransactionCode());
        response.setTransDate(row.getTransDate());
        response.setLotCode(row.getLotCode());
        response.setUnitName(row.getUnitName());
        response.setDescription(row.getDescription());
        response.setQuantity(row.getQuantity());
        response.setUnitCost(row.getUnitCost());
        response.setAmount(row.getAmount());          // total_amount từ lot_master
        response.setStorageDays(row.getStorageDays());
        response.setAvailable(row.getAvailable());
        response.setCanceled(row.getCanceled());
        response.setRefCode(row.getRefCode());
        response.setRefType(row.getRefType());
        return response;
    }

    // ========== HÀM CHUYỂN ĐỔI KIỂU ==========

    private Long toLong(Object obj) {
        if (obj == null) return null;
        if (obj instanceof Number) {
            return ((Number) obj).longValue();
        }
        return null;
    }

    private String toString(Object obj) {
        return obj == null ? null : obj.toString();
    }

    private Boolean toBoolean(Object obj) {
        if (obj == null) return false;
        if (obj instanceof Boolean) {
            return (Boolean) obj;
        }
        if (obj instanceof Number) {
            return ((Number) obj).intValue() != 0;
        }
        String s = obj.toString().toLowerCase();
        return s.equals("true") || s.equals("1") || s.equals("yes");
    }

    private LocalDateTime toLocalDateTime(Object obj) {
        if (obj == null) return null;
        if (obj instanceof Timestamp) {
            return ((Timestamp) obj).toLocalDateTime();
        }
        if (obj instanceof LocalDateTime) {
            return (LocalDateTime) obj;
        }
        if (obj instanceof java.time.Instant) {
            return ((java.time.Instant) obj).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime();
        }
        return null;
    }

    private BigDecimal toBigDecimal(Object obj) {
        if (obj == null) return null;
        if (obj instanceof BigDecimal decimal) return decimal;
        if (obj instanceof Number number) return new BigDecimal(number.toString());
        return null;
    }
}
