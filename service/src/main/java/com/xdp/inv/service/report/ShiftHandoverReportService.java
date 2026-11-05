package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.request.ShiftHandoverReportRowRequest;
import com.xdp.inv.dto.report.request.ShiftHandoverReportRequest;
import com.xdp.inv.dto.response.LocationResolved;
import com.xdp.inv.dto.report.response.ShiftHandoverReportResponse;
import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.Site;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.StorageContracts;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.inv.utils.helper.ConfigUtils;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.user.share.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.function.Function;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Service
@RequiredArgsConstructor
@Slf4j
public class ShiftHandoverReportService {

    private final InvHeaderRepo invHeaderRepo;
    private final WarehouseLocationSharedService warehouseLocationSharedService;
    private final MdInventoryCatalog mdCatalog;
    private final ItemRepo itemRepo;
    private final SiteRepo siteRepo;
    private final UnitSharedService unitSharedService;
    private final LotMasterRepo lotMasterRepo;
    private final UserService userService;
    private final ConfigService configService;
    private final WarehouseRepo warehouseRepo;

    public List<ShiftHandoverReportResponse> generateReport(Long companyId, InventoryReportFilter search, String uid) {
        // 1. Lấy tất cả giao dịch từ các nguồn
        List<ShiftHandoverReportRequest> allTransactions = new ArrayList<>();

        List<ShiftHandoverReportRequest> inbound = convertToDTO(invHeaderRepo.Inbound(companyId));
        List<ShiftHandoverReportRequest> outboundAvg = convertToDTO(invHeaderRepo.loadOutboundAverage(companyId));
        List<ShiftHandoverReportRequest> outboundOther = convertToDTO(invHeaderRepo.loadOutboundOther(companyId));
        List<ShiftHandoverReportRequest> adjustment = convertToDTO(invHeaderRepo.Adjustment(companyId));
        List<ShiftHandoverReportRequest> stockTakeAdj = convertToDTO(invHeaderRepo.StockTakeAdjustment(companyId));
        List<ShiftHandoverReportRequest> transfer = convertToDTO(invHeaderRepo.Transfer(companyId));
        List<ShiftHandoverReportRequest> lotSplit = convertToDTO(invHeaderRepo.LotSplit(companyId));
        List<ShiftHandoverReportRequest> transferMerge = convertToDTO(invHeaderRepo.TransferMerge(companyId));

        // Log số lượng từng loại để dễ dàng đối chiếu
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

        // 2. Xây dựng map thông tin vị trí kho (tương tự wh_resolved)
        Map<String, LocationResolved> locationMap = buildLocationMap(RequestContext.of(companyId, uid));
        // Giao dịch cấp kho không có locationCode vẫn phải xuất hiện; tra tên kho một lần theo tenant.
        Map<String, String> warehouseNames = warehouseRepo.findByCompanyId(companyId).stream()
                .collect(Collectors.toMap(w -> w.getCode(), w -> w.getName(), (first, ignored) -> first));

        // 3. Lấy các danh mục cần thiết
        Map<String, Item> itemMap = getItemMap(companyId);
        Map<String, String> unitNameMap = getUnitNameMap(companyId);
        Map<String, String> siteNameMap = getSiteNameMap(companyId);

        // 4. Lấy thông tin người tạo chỉ từ những user thực sự xuất hiện
        Map<String, String> userFullNameMap = getUserFullNameMap(companyId, allTransactions, uid);

        // 5. Tạo danh sách chi tiết (ReportRow)
        List<ShiftHandoverReportRowRequest> detailRows = new ArrayList<>();
        for (ShiftHandoverReportRequest txn : allTransactions) {
            ShiftHandoverReportRowRequest row = buildReportRow(txn, locationMap, itemMap, unitNameMap,
                    siteNameMap, userFullNameMap, warehouseNames);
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

        // 7. Tổng hợp (group by) theo các trường không tổng hợp
        Map<String, ShiftHandoverReportResponse> summaryMap = new HashMap<>();
        int scale = configService.getScale(companyId);
        int exScale = configService.getExScale(companyId);
        for (ShiftHandoverReportRowRequest row : detailRows) {
            String key = buildGroupKey(row);
            ShiftHandoverReportResponse summary = summaryMap.computeIfAbsent(key, k -> createSummaryFromRow(row));
            summary.setTotalQuantity(ConfigUtils.scale(safeAdd(summary.getTotalQuantity(), row.getQuantity()), exScale));
            summary.setTotalUnitCost(ConfigUtils.scale(safeAdd(summary.getTotalUnitCost(), row.getUnitCost()), scale));
            summary.setTotalAmount(ConfigUtils.scale(safeAdd(summary.getTotalAmount(), row.getAmount()), scale));
        }

        // 8. Sắp xếp theo tổng số lượng giảm dần
        List<ShiftHandoverReportResponse> result = new ArrayList<>(summaryMap.values());
        result.sort((a, b) -> b.getTotalQuantity().compareTo(a.getTotalQuantity()));
        return result;
    }

    // ========== CÁC HÀM HỖ TRỢ ==========

    private List<ShiftHandoverReportRequest> convertToDTO(List<Object[]> rawList) {
        List<ShiftHandoverReportRequest> result = new ArrayList<>();
        for (Object[] row : rawList) {
            try {
                ShiftHandoverReportRequest dto = new ShiftHandoverReportRequest();
                dto.setItemCode(toString(row[0]));
                dto.setTransactionCode(toString(row[1]));
                dto.setDocumentNumber(toString(row[2]));
                dto.setTransDate(toLocalDateTime(row[3]));
                dto.setLotCode(toString(row[4]));
                dto.setSiteCode(toString(row[5]));
                dto.setWarehouseCode(toString(row[6]));
                dto.setLocationCode(toString(row[7]));
                dto.setDescription(toString(row[8]));
                dto.setCreateBy(toString(row[9]));
                dto.setQuantity(toBigDecimal(row[10]));
                dto.setUnitCost(toBigDecimal(row[11]));
                dto.setAmount(toBigDecimal(row[12]));
                dto.setTransactionType(toString(row[13]));
                dto.setCanceled(toBoolean(row[14]));
                result.add(dto);
            } catch (Exception e) {
                log.error("Lỗi convert dòng dữ liệu: {}", Arrays.toString(row), e);
            }
        }
        return result;
    }

    private Map<String, Item> getItemMap(Long companyId) {
        List<Item> items = itemRepo.findByCompanyId(companyId);
        return items.stream().collect(Collectors.toMap(Item::getCode, item -> item, (a, b) -> a));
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

    private Map<String, String> getSiteNameMap(Long companyId) {
        List<Site> sites = siteRepo.findByCompanyId(companyId);
        return sites.stream().collect(Collectors.toMap(Site::getCode, Site::getName, (a, b) -> a));
    }

    /**
     * Lấy map userId -> họ tên đầy đủ, chỉ từ những user xuất hiện trong danh sách giao dịch.
     */
    private Map<String, String> getUserFullNameMap(Long companyId, List<ShiftHandoverReportRequest> transactions, String currentUid) {
        Set<String> userIds = transactions.stream()
                .map(ShiftHandoverReportRequest::getCreateBy)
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

                    try {
                        fullNameMap.put(String.valueOf(uid), fullName);
                    } catch (NumberFormatException e) {
                        log.warn("User ID không hợp lệ (không phải số): {}", uid);
                    }
                }
            }
        } catch (Exception e) {
            log.error("Lỗi khi lấy thông tin user từ UserService: {}", e.getMessage(), e);
        }
        return fullNameMap;
    }

    private ShiftHandoverReportRowRequest buildReportRow(ShiftHandoverReportRequest txn,
                                                         Map<String, LocationResolved> locationMap,
                                                         Map<String, Item> itemMap,
                                                         Map<String, String> unitNameMap,
                                                         Map<String, String> siteNameMap,
                                                         Map<String, String> userFullNameMap,
                                                         Map<String, String> warehouseNames) {

        // 1. Kiểm tra thông tin bắt buộc (tương đương INNER JOIN trong SQL)
        String siteName = siteNameMap.get(txn.getSiteCode());
        if (siteName == null) {
            log.debug("Bỏ qua giao dịch do không tìm thấy site: {}", txn.getSiteCode());
            return null;
        }

        Item itemInfo = itemMap.get(txn.getItemCode());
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

        String lotCode = txn.getLotCode();
        if (lotCode == null) {
            lotCode = "";
        }

        LocationResolved loc = txn.getLocationCode() == null ? null : locationMap.get(txn.getLocationCode());
        // Thiếu vị trí không có nghĩa giao dịch không tồn tại; không bỏ phát sinh cấp kho.
        if (loc == null) {
            loc = new LocationResolved(txn.getLocationCode(),
                    warehouseNames.getOrDefault(txn.getWarehouseCode(), txn.getWarehouseCode()), null, null, null);
        }

        // 2. Tạo đối tượng ReportRow
        ShiftHandoverReportRowRequest row = new ShiftHandoverReportRowRequest();
        row.setSiteName(siteName);
        row.setWarehouse(loc.getWarehouse());
        row.setZone(loc.getZone());
        row.setRack(loc.getRack());
        row.setCell(loc.getCell());

        // Xử lý người tạo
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
        row.setAmount(txn.getAmount());
        row.setCanceled(txn.getCanceled());
        row.setRefCode(txn.getRefCode());
        row.setRefType(txn.getRefType());
        return row;
    }

    private String buildGroupKey(ShiftHandoverReportRowRequest row) {
        return Stream.of(
                row.getSiteName(),
                row.getWarehouse(),
                row.getZone(),
                row.getRack(),
                row.getCell(),
                row.getCreateBy(),
                row.getItemCode(),
                row.getItemName(),
                row.getDocumentNumber(),
                row.getTransactionType(),
                row.getTransactionCode(),
                row.getTransDate() != null ? row.getTransDate().toString() : null,
                row.getLotCode(),
                row.getUnitName(),
                row.getDescription()
        ).map(s -> s == null ? "" : s).collect(Collectors.joining("|"));
    }

    private ShiftHandoverReportResponse createSummaryFromRow(ShiftHandoverReportRowRequest row) {
        ShiftHandoverReportResponse summary = new ShiftHandoverReportResponse();
        summary.setSiteName(row.getSiteName());
        summary.setWarehouse(row.getWarehouse());
        summary.setZone(row.getZone());
        summary.setRack(row.getRack());
        summary.setCell(row.getCell());
        summary.setCreateBy(row.getCreateBy());
        summary.setItemCode(row.getItemCode());
        summary.setItemName(row.getItemName());
        summary.setDocumentNumber(row.getDocumentNumber());
        summary.setTransactionType(row.getTransactionType());
        summary.setTransactionCode(row.getTransactionCode());
        summary.setTransDate(row.getTransDate());
        summary.setLotCode(row.getLotCode());
        summary.setUnitName(row.getUnitName());
        summary.setDescription(row.getDescription());
        summary.setTotalQuantity(BigDecimal.ZERO);
        summary.setTotalUnitCost(BigDecimal.ZERO);
        summary.setTotalAmount(BigDecimal.ZERO);
        summary.setCanceled(row.getCanceled());
        summary.setRefCode(row.getRefCode());
        summary.setRefType(row.getRefType());
        return summary;
    }

    private BigDecimal safeAdd(BigDecimal a, BigDecimal b) {
        if (a == null) a = BigDecimal.ZERO;
        if (b == null) b = BigDecimal.ZERO;
        return a.add(b);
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
        if (obj instanceof Number) {
            return BigDecimal.valueOf(((Number) obj).doubleValue());
        }
        return null;
    }

    private Map<String, LocationResolved> buildLocationMap(RequestContext context) {
        List<WarehouseLocationDTO> all = warehouseLocationSharedService.list(context.getCompanyId(), context.getRequester(), StorageContracts.Search.all());
        Map<Long, WarehouseLocationDTO> locationMap = all.stream()
                .collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity()));

        Map<Long, String> warehouseNameMap = mdCatalog.warehousesByIds(context, all.stream().map(WarehouseLocationDTO::getWarehouseId).filter(Objects::nonNull).collect(Collectors.toSet())).values().stream()
                .collect(Collectors.toMap(WarehouseDTO::getId, WarehouseDTO::getName, (a, b) -> a));

        Map<String, LocationResolved> result = new HashMap<>();
        for (WarehouseLocationDTO wl : all) {
            LocationResolved resolved = new LocationResolved();
            resolved.setLocationCode(wl.getCode());
            resolved.setWarehouse(warehouseNameMap.get(wl.getWarehouseId()));

            WarehouseLocationDTO current = wl;
            while (current != null) {
                if (current.getType() != null) {
                    switch (current.getType().toLowerCase()) {
                        case "zone":
                            resolved.setZone(current.getName());
                            break;
                        case "rack":
                            resolved.setRack(current.getName());
                            break;
                        case "cell":
                        case "bin":
                            resolved.setCell(current.getName());
                            break;
                    }
                }
                current = locationMap.get(current.getParentId());
            }
            result.put(wl.getCode(), resolved);
        }
        return result;
    }
}
