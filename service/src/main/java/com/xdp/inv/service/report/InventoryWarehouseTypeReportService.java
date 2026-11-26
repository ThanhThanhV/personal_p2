package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.dto.report.request.OpeningBalanceSRequest;
import com.xdp.inv.dto.report.request.PeriodTransactionSRequest;
import com.xdp.inv.dto.report.request.TransactionSRequest;
import com.xdp.inv.dto.report.response.WarehouseTypeReportResponse;
import com.xdp.inv.dto.response.LocationResolved;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.utils.helper.ConfigUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Deprecated(forRemoval = true)
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryWarehouseTypeReportService {

    private final MdInventoryCatalog mdCatalog;
    final InvHeaderRepo invHeaderRepo;

    final UnitSharedService unitSharedService;

    final ConfigService configService;

    public List<WarehouseTypeReportResponse> generateReport(Long companyId, InventoryReportFilter search) {
        // Xử lý thời gian mặc định
        ZoneId zone = ZoneId.systemDefault();
        LocalDate startDate = Optional.ofNullable(search.getStartDate())
                .map(instant -> instant.atZone(zone).toLocalDate())
                .orElse(null);
        LocalDate endDate = Optional.ofNullable(search.getEndDate())
                .map(instant -> instant.atZone(zone).toLocalDate())
                .orElse(null);
        LocalDate now = LocalDate.now();

        if (startDate == null && search.getPeriods() != null && !search.getPeriods().isEmpty()) {
            List<String> sortedPeriods = search.getPeriods().stream().sorted().toList();
            String minPeriod = sortedPeriods.get(0);
            String maxPeriod = sortedPeriods.get(sortedPeriods.size() - 1);
            try {
                startDate = YearMonth.parse(minPeriod, DateTimeFormatter.ofPattern("yyyy-MM")).atDay(1);
                if (endDate == null) {
                    endDate = YearMonth.parse(maxPeriod, DateTimeFormatter.ofPattern("yyyy-MM")).atEndOfMonth();
                }
            } catch (Exception e) {
                log.warn("Lỗi parse period trong báo cáo tồn theo loại kho: {}", e.getMessage());
            }
        }

        if (startDate == null) {
            startDate = now.withDayOfYear(1);
        }
        if (endDate == null) {
            endDate = now.withMonth(12).withDayOfMonth(31);
        }
        if (startDate.isAfter(endDate)) {
            throw new IllegalArgumentException("Ngày bắt đầu không thể sau ngày kết thúc");
        }

        LocalDateTime startDateTime = startDate.atStartOfDay();
        LocalDateTime endDateTime = endDate.atTime(23, 59, 59);
        LocalDateTime veryEarly = LocalDateTime.of(1900, 1, 1, 0, 0);

        // 1. Lấy danh mục từ MD và chuẩn bị lọc theo item code nếu có
        RequestContext context = RequestContext.of(companyId, "system");
        MdInventoryCatalog.CatalogReferences references = mdCatalog.references(
                context, invHeaderRepo.findLegacyReportDimensions(companyId), true);
        Set<String> filterItemCodes = new HashSet<>();
        boolean hasItemFilter = false;
        Map<String, ItemDTO> itemMap = references.getItems().values().stream()
                .collect(Collectors.toMap(ItemDTO::getCode, Function.identity(), (a, b) -> a));

        if (search.getItemCodes() != null && !search.getItemCodes().isEmpty()) {
            hasItemFilter = true;
            filterItemCodes.addAll(search.getItemCodes());
        }
        if (org.apache.commons.lang3.StringUtils.isNotBlank(search.getItemCode())) {
            hasItemFilter = true;
            filterItemCodes.add(search.getItemCode().trim());
        }
        if (search.getItemIdList() != null && !search.getItemIdList().isEmpty()) {
            hasItemFilter = true;
            Set<Long> idSet = new HashSet<>(search.getItemIdList());
            itemMap.values().stream()
                    .filter(i -> i.getId() != null && idSet.contains(i.getId()))
                    .map(ItemDTO::getCode)
                    .forEach(filterItemCodes::add);
        }

        if (hasItemFilter && filterItemCodes.isEmpty()) {
            return Collections.emptyList();
        }

        // 2. Lấy tất cả giao dịch (lọc theo item nếu có filter)
        List<TransactionSRequest> allTransactions = loadAllTransactions(companyId, veryEarly, endDateTime, references);
        if (hasItemFilter) {
            allTransactions = allTransactions.stream()
                    .filter(t -> filterItemCodes.contains(t.getItemCode()))
                    .collect(Collectors.toList());
        }

        // 3. Build location map (cho tất cả warehouse) - giống wh_resolved
        Map<String, LocationResolved> locationMap = mdCatalog.locationNames(references);
        log.info("Kích thước locationMap: {}", locationMap.size());

        Map<String, String> warehouseNameMap = references.getWarehouses().values().stream()
                .filter(w -> w.getCode() != null)
                .collect(Collectors.toMap(WarehouseDTO::getCode, WarehouseDTO::getName, (a, b) -> a));

        // 4. Tính tồn đầu kỳ (trước startDateTime)
        Map<ItemLocationKey, OpeningBalanceSRequest> openingMap = calculateOpeningBalances(allTransactions, startDateTime);
        log.info("Kích thước openingMap: {}", openingMap.size());

        // 5. Tính giao dịch trong kỳ theo tháng
        Map<ItemLocationPeriodKey, PeriodTransactionSRequest> periodMap = calculatePeriodTransactions(allTransactions, startDateTime, endDateTime);
        log.info("Kích thước periodMap: {}", periodMap.size());

        Function<BigDecimal, BigDecimal> safe = val -> val != null ? val : BigDecimal.ZERO;

        // Bổ sung các mặt hàng có tồn đầu kỳ nhưng không phát sinh giao dịch trong kỳ
        if (search.getPeriods() != null && !search.getPeriods().isEmpty()) {
            for (String p : search.getPeriods()) {
                for (Map.Entry<ItemLocationKey, OpeningBalanceSRequest> obEntry : openingMap.entrySet()) {
                    OpeningBalanceSRequest ob = obEntry.getValue();
                    BigDecimal tonDau = safe.apply(ob.getSlNhapDk())
                            .subtract(safe.apply(ob.getSlXuatDk()).abs())
                            .add(safe.apply(ob.getSlDcTangDk())).subtract(safe.apply(ob.getSlDcGiamDk()).abs())
                            .subtract(safe.apply(ob.getSlDcTuDk()).abs()).add(safe.apply(ob.getSlDcDenDk()))
                            .subtract(safe.apply(ob.getSlTachGiamDk()).abs()).add(safe.apply(ob.getSlTachTangDk()))
                            .subtract(safe.apply(ob.getSlGopGiamDk()).abs()).add(safe.apply(ob.getSlGopTangDk()));
                    if (tonDau.compareTo(BigDecimal.ZERO) != 0) {
                        ItemLocationKey obKey = obEntry.getKey();
                        ItemLocationPeriodKey ilpKey = new ItemLocationPeriodKey(
                                obKey.getItemCode(), obKey.getWarehouseCode(), obKey.getLocationCode(), p);
                        periodMap.putIfAbsent(ilpKey, new PeriodTransactionSRequest(
                                ob.getItemCode(), ob.getSiteCode(), ob.getWarehouseCode(), ob.getLocationCode(), p));
                    }
                }
            }
        }

        // 6. Lấy thông tin danh mục đơn vị & site
        Map<String, UnitInfo> unitMap = unitSharedService
                .getAllUnitInfoByCompany(companyId, "all", 1)
                .stream()
                .collect(Collectors.toMap(
                        UnitInfo::getCode,
                        Function.identity(),
                        (existing, replacement) -> existing
                ));
        Map<String, SiteDTO> siteMap = references.getSites().values().stream()
                .collect(Collectors.toMap(SiteDTO::getCode, Function.identity(), (a, b) -> a));

        // 7. Tạo báo cáo
        List<WarehouseTypeReportResponse> result = new ArrayList<>();

        // Set để thống kê location thiếu
        Set<String> missingLocationIds = new HashSet<>();

        int exScale = configService.getExScale(companyId);

        for (Map.Entry<ItemLocationPeriodKey, PeriodTransactionSRequest> entry : periodMap.entrySet()) {
            ItemLocationPeriodKey key = entry.getKey();
            PeriodTransactionSRequest pt = entry.getValue();

            ItemLocationKey ilKey = new ItemLocationKey(key.getItemCode(), key.getWarehouseCode(), key.getLocationCode());
            OpeningBalanceSRequest ob = openingMap.getOrDefault(ilKey,
                    OpeningBalanceSRequest.empty(pt.getItemCode(), pt.getSiteCode(), pt.getWarehouseCode(), pt.getLocationCode()));

            ItemDTO item = itemMap.get(key.getItemCode());
            if (item == null) {
                log.debug("Bỏ qua do không tìm thấy item: {}", key.getItemCode());
                continue;
            }

            // Lấy location resolved - không bỏ qua nếu không tìm thấy vị trí kho
            LocationResolved loc = key.getLocationCode() != null ? locationMap.get(key.getLocationCode()) : null;
            if (loc == null && key.getLocationCode() != null) {
                missingLocationIds.add(key.getLocationCode());
            }

            UnitInfo unit = unitMap.get(item.getUnit());
            SiteDTO site = siteMap.get(pt.getSiteCode());

            // Lọc theo kỳ
            if (search.getPeriods() != null && !search.getPeriods().isEmpty()) {
                if (!search.getPeriods().contains(key.getPeriod())) {
                    continue;
                }
            }

            // Tính tồn đầu kỳ (số lượng)
            BigDecimal tonDau = safe.apply(ob.getSlNhapDk())
                    .subtract(safe.apply(ob.getSlXuatDk()).abs())
                    .add(safe.apply(ob.getSlDcTangDk())).subtract(safe.apply(ob.getSlDcGiamDk()).abs())
                    .subtract(safe.apply(ob.getSlDcTuDk()).abs()).add(safe.apply(ob.getSlDcDenDk()))
                    .subtract(safe.apply(ob.getSlTachGiamDk()).abs()).add(safe.apply(ob.getSlTachTangDk()))
                    .subtract(safe.apply(ob.getSlGopGiamDk()).abs()).add(safe.apply(ob.getSlGopTangDk()));

            // Tính nhập trong kỳ
            BigDecimal nhapTk = safe.apply(pt.getSlNhapTk())
                    .add(safe.apply(pt.getSlDcTangTk()))
                    .add(safe.apply(pt.getSlDcDenTk()))
                    .add(safe.apply(pt.getSlTachTangTk()))
                    .add(safe.apply(pt.getSlGopTangTk()));

            // Tính xuất trong kỳ
            BigDecimal xuatTk = safe.apply(pt.getSlXuatTk()).abs()
                    .add(safe.apply(pt.getSlDcGiamTk()).abs())
                    .add(safe.apply(pt.getSlDcTuTk()).abs())
                    .add(safe.apply(pt.getSlTachGiamTk()).abs())
                    .add(safe.apply(pt.getSlGopGiamTk()).abs());

            // Tính tồn cuối
            BigDecimal tonCuoi = tonDau.add(nhapTk).subtract(xuatTk);

            // Map tên kho
            String whCode = key.getWarehouseCode() != null ? key.getWarehouseCode() : (pt.getWarehouseCode() != null ? pt.getWarehouseCode() : ob.getWarehouseCode());
            String whName = null;
            if (loc != null && org.apache.commons.lang3.StringUtils.isNotBlank(loc.getWarehouse())) {
                whName = loc.getWarehouse();
            } else if (whCode != null) {
                whName = warehouseNameMap.get(whCode);
            }
            if (whName == null && whCode != null) {
                whName = whCode;
            }

            WarehouseTypeReportResponse dto = new WarehouseTypeReportResponse();
            dto.setSiteName(site != null ? site.getName() : "");
            dto.setWarehouse(whName);
            dto.setZone(loc != null ? loc.getZone() : null);
            dto.setRack(loc != null ? loc.getRack() : null);
            dto.setCell(loc != null ? loc.getCell() : null);
            dto.setItemCode(item.getCode());
            dto.setItemName(item.getName());
            dto.setUnitName(unit != null ? unit.getName() : "");
            dto.setPeriod(key.getPeriod());
            dto.setOpeningQuantity(ConfigUtils.scale(tonDau, exScale));
            dto.setPeriodInQuantity(ConfigUtils.scale(nhapTk, exScale));
            dto.setPeriodOutQuantity(ConfigUtils.scale(xuatTk.abs(), exScale));
            dto.setClosingQuantity(ConfigUtils.scale(tonCuoi, exScale));

            result.add(dto);
        }

        if (!missingLocationIds.isEmpty()) {
            log.warn("Có {} locationId không tìm thấy trong bảng warehouse (vẫn được đưa vào báo cáo): {}", missingLocationIds.size(), missingLocationIds);
        }

        // Sắp xếp
        result.sort(Comparator.comparing(WarehouseTypeReportResponse::getSiteName)
                .thenComparing(WarehouseTypeReportResponse::getWarehouse, Comparator.nullsLast(String::compareTo))
                .thenComparing(WarehouseTypeReportResponse::getZone, Comparator.nullsLast(String::compareTo))
                .thenComparing(WarehouseTypeReportResponse::getRack, Comparator.nullsLast(String::compareTo))
                .thenComparing(WarehouseTypeReportResponse::getCell, Comparator.nullsLast(String::compareTo)));

        log.info("Tổng số dòng báo cáo: {}", result.size());
        return result;
    }

    private List<TransactionSRequest> loadAllTransactions(Long companyId, LocalDateTime from, LocalDateTime to,
                                                          MdInventoryCatalog.CatalogReferences references) {
        Set<Long> averageItemIds = mdCatalog.averageCostItemIds(references.getItems().values());
        List<TransactionSRequest> list = new ArrayList<>();
        for (Object[] row : invHeaderRepo.getGRTransactions(companyId))
            list.add(mapTransaction(row, references));
        for (Object[] row : invHeaderRepo.getGIAverageTransactions(companyId, averageItemIds))
            list.add(mapTransaction(row, references));
//        for (Object[] row : invHeaderRepo.getGIOtherTransactions(companyId))
//            list.add(mapTransaction(row, references));
        for (Object[] row : invHeaderRepo.getAdjTransactions(companyId))
            list.add(mapTransaction(row, references));
        for (Object[] row : invHeaderRepo.getAdjAuditTransactions(companyId))
            list.add(mapTransaction(row, references));
        for (Object[] row : invHeaderRepo.getTransferTransactions(companyId))
            list.add(mapTransaction(row, references));
        for (Object[] row : invHeaderRepo.getSplitTransactions(companyId))
            list.add(mapTransaction(row, references));
        for (Object[] row : invHeaderRepo.getMergeTransactions(companyId))
            list.add(mapTransaction(row, references));
        return list;
    }

    private TransactionSRequest mapTransaction(Object[] row, MdInventoryCatalog.CatalogReferences references) {
        TransactionSRequest transaction = TransactionSRequest.convertDTO(row);
        ItemDTO item = row[0] == null ? null : references.getItems().get(((Number) row[0]).longValue());
        SiteDTO site = row[5] == null ? null : references.getSites().get(((Number) row[5]).longValue());
        WarehouseDTO warehouse = row[6] == null ? null : references.getWarehouses().get(((Number) row[6]).longValue());
        WarehouseLocationDTO location =
                row[7] == null ? null : references.getLocations().get(((Number) row[7]).longValue());
        transaction.setItemCode(item == null ? null : item.getCode());
        transaction.setSiteCode(site == null ? null : site.getCode());
        transaction.setWarehouseCode(warehouse == null ? null : warehouse.getCode());
        transaction.setLocationCode(location == null ? null : location.getCode());
        return transaction;
    }

    private Map<ItemLocationKey, OpeningBalanceSRequest> calculateOpeningBalances(List<TransactionSRequest> all, LocalDateTime startDate) {
        Map<ItemLocationKey, OpeningBalanceSRequest> map = new HashMap<>();
        for (TransactionSRequest t : all) {
            if (t.getTransDate() == null || !t.getTransDate().isBefore(startDate)) continue;
            ItemLocationKey key = new ItemLocationKey(t.getItemCode(), t.getWarehouseCode(), t.getLocationCode());
            OpeningBalanceSRequest ob = map.computeIfAbsent(key,
                    k -> OpeningBalanceSRequest.empty(t.getItemCode(), t.getSiteCode(), t.getWarehouseCode(), t.getLocationCode()));

            BigDecimal qty = t.getQuantity() != null ? t.getQuantity() : BigDecimal.ZERO;
            BigDecimal amt = t.getAmount() != null ? t.getAmount() : BigDecimal.ZERO;

            switch (t.getTransactionType()) {
                case "Nhập hàng":
                    if (ob.getSlNhapDk() == null) ob.setSlNhapDk(BigDecimal.ZERO);
                    if (ob.getGtNhapDk() == null) ob.setGtNhapDk(BigDecimal.ZERO);
                    ob.setSlNhapDk(ob.getSlNhapDk().add(qty));
                    ob.setGtNhapDk(ob.getGtNhapDk().add(amt));
                    break;
                case "Xuất hàng":
                    if (ob.getSlXuatDk() == null) ob.setSlXuatDk(BigDecimal.ZERO);
                    if (ob.getGtXuatDk() == null) ob.setGtXuatDk(BigDecimal.ZERO);
                    ob.setSlXuatDk(ob.getSlXuatDk().add(qty));
                    ob.setGtXuatDk(ob.getGtXuatDk().add(amt));
                    break;
                case "Điều chỉnh tăng":
                    if (ob.getSlDcTangDk() == null) ob.setSlDcTangDk(BigDecimal.ZERO);
                    if (ob.getGtDcTangDk() == null) ob.setGtDcTangDk(BigDecimal.ZERO);
                    ob.setSlDcTangDk(ob.getSlDcTangDk().add(qty));
                    ob.setGtDcTangDk(ob.getGtDcTangDk().add(amt));
                    break;
                case "Điều chỉnh giảm":
                    if (ob.getSlDcGiamDk() == null) ob.setSlDcGiamDk(BigDecimal.ZERO);
                    if (ob.getGtDcGiamDk() == null) ob.setGtDcGiamDk(BigDecimal.ZERO);
                    ob.setSlDcGiamDk(ob.getSlDcGiamDk().add(qty));
                    ob.setGtDcGiamDk(ob.getGtDcGiamDk().add(amt));
                    break;
                case "Điều chuyển từ":
                    if (ob.getSlDcTuDk() == null) ob.setSlDcTuDk(BigDecimal.ZERO);
                    if (ob.getGtDcTuDk() == null) ob.setGtDcTuDk(BigDecimal.ZERO);
                    ob.setSlDcTuDk(ob.getSlDcTuDk().add(qty));
                    ob.setGtDcTuDk(ob.getGtDcTuDk().add(amt));
                    break;
                case "Điều chuyển đến":
                    if (ob.getSlDcDenDk() == null) ob.setSlDcDenDk(BigDecimal.ZERO);
                    if (ob.getGtDcDenDk() == null) ob.setGtDcDenDk(BigDecimal.ZERO);
                    ob.setSlDcDenDk(ob.getSlDcDenDk().add(qty));
                    ob.setGtDcDenDk(ob.getGtDcDenDk().add(amt));
                    break;
                case "Tách lô giảm":
                    if (ob.getSlTachGiamDk() == null) ob.setSlTachGiamDk(BigDecimal.ZERO);
                    if (ob.getGtTachGiamDk() == null) ob.setGtTachGiamDk(BigDecimal.ZERO);
                    ob.setSlTachGiamDk(ob.getSlTachGiamDk().add(qty));
                    ob.setGtTachGiamDk(ob.getGtTachGiamDk().add(amt));
                    break;
                case "Lô tách mới":
                    if (ob.getSlTachTangDk() == null) ob.setSlTachTangDk(BigDecimal.ZERO);
                    if (ob.getGtTachTangDk() == null) ob.setGtTachTangDk(BigDecimal.ZERO);
                    ob.setSlTachTangDk(ob.getSlTachTangDk().add(qty));
                    ob.setGtTachTangDk(ob.getGtTachTangDk().add(amt));
                    break;
                case "Gộp lô giảm":
                    if (ob.getSlGopGiamDk() == null) ob.setSlGopGiamDk(BigDecimal.ZERO);
                    if (ob.getGtGopGiamDk() == null) ob.setGtGopGiamDk(BigDecimal.ZERO);
                    ob.setSlGopGiamDk(ob.getSlGopGiamDk().add(qty));
                    ob.setGtGopGiamDk(ob.getGtGopGiamDk().add(amt));
                    break;
                case "Gộp lô tăng":
                    if (ob.getSlGopTangDk() == null) ob.setSlGopTangDk(BigDecimal.ZERO);
                    if (ob.getGtGopTangDk() == null) ob.setGtGopTangDk(BigDecimal.ZERO);
                    ob.setSlGopTangDk(ob.getSlGopTangDk().add(qty));
                    ob.setGtGopTangDk(ob.getGtGopTangDk().add(amt));
                    break;
                default:
                    // không xử lý
            }
        }
        return map;
    }

    private Map<ItemLocationPeriodKey, PeriodTransactionSRequest> calculatePeriodTransactions(List<TransactionSRequest> all,
                                                                                              LocalDateTime startDate,
                                                                                              LocalDateTime endDate) {
        Map<ItemLocationPeriodKey, PeriodTransactionSRequest> map = new HashMap<>();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM");
        for (TransactionSRequest t : all) {
            if (t.getTransDate() == null ||
                    t.getTransDate().isBefore(startDate) ||
                    t.getTransDate().isAfter(endDate)) continue;
            String period = t.getTransDate().format(formatter);
            ItemLocationPeriodKey key = new ItemLocationPeriodKey(t.getItemCode(), t.getWarehouseCode(), t.getLocationCode(), period);
            PeriodTransactionSRequest pt = map.computeIfAbsent(key,
                    k -> new PeriodTransactionSRequest(t.getItemCode(), t.getSiteCode(), t.getWarehouseCode(), t.getLocationCode(), period));

            BigDecimal qty = t.getQuantity() != null ? t.getQuantity() : BigDecimal.ZERO;
            BigDecimal amt = t.getAmount() != null ? t.getAmount() : BigDecimal.ZERO;

            switch (t.getTransactionType()) {
                case "Nhập hàng":
                    if (pt.getSlNhapTk() == null) pt.setSlNhapTk(BigDecimal.ZERO);
                    if (pt.getGtNhapTk() == null) pt.setGtNhapTk(BigDecimal.ZERO);
                    pt.setSlNhapTk(pt.getSlNhapTk().add(qty));
                    pt.setGtNhapTk(pt.getGtNhapTk().add(amt));
                    break;
                case "Xuất hàng":
                    if (pt.getSlXuatTk() == null) pt.setSlXuatTk(BigDecimal.ZERO);
                    if (pt.getGtXuatTk() == null) pt.setGtXuatTk(BigDecimal.ZERO);
                    pt.setSlXuatTk(pt.getSlXuatTk().add(qty));
                    pt.setGtXuatTk(pt.getGtXuatTk().add(amt));
                    break;
                case "Điều chỉnh tăng":
                    if (pt.getSlDcTangTk() == null) pt.setSlDcTangTk(BigDecimal.ZERO);
                    if (pt.getGtDcTangTk() == null) pt.setGtDcTangTk(BigDecimal.ZERO);
                    pt.setSlDcTangTk(pt.getSlDcTangTk().add(qty));
                    pt.setGtDcTangTk(pt.getGtDcTangTk().add(amt));
                    break;
                case "Điều chỉnh giảm":
                    if (pt.getSlDcGiamTk() == null) pt.setSlDcGiamTk(BigDecimal.ZERO);
                    if (pt.getGtDcGiamTk() == null) pt.setGtDcGiamTk(BigDecimal.ZERO);
                    pt.setSlDcGiamTk(pt.getSlDcGiamTk().add(qty));
                    pt.setGtDcGiamTk(pt.getGtDcGiamTk().add(amt));
                    break;
                case "Điều chuyển từ":
                    if (pt.getSlDcTuTk() == null) pt.setSlDcTuTk(BigDecimal.ZERO);
                    if (pt.getGtDcTuTk() == null) pt.setGtDcTuTk(BigDecimal.ZERO);
                    pt.setSlDcTuTk(pt.getSlDcTuTk().add(qty));
                    pt.setGtDcTuTk(pt.getGtDcTuTk().add(amt));
                    break;
                case "Điều chuyển đến":
                    if (pt.getSlDcDenTk() == null) pt.setSlDcDenTk(BigDecimal.ZERO);
                    if (pt.getGtDcDenTk() == null) pt.setGtDcDenTk(BigDecimal.ZERO);
                    pt.setSlDcDenTk(pt.getSlDcDenTk().add(qty));
                    pt.setGtDcDenTk(pt.getGtDcDenTk().add(amt));
                    break;
                case "Tách lô giảm":
                    if (pt.getSlTachGiamTk() == null) pt.setSlTachGiamTk(BigDecimal.ZERO);
                    if (pt.getGtTachGiamTk() == null) pt.setGtTachGiamTk(BigDecimal.ZERO);
                    pt.setSlTachGiamTk(pt.getSlTachGiamTk().add(qty));
                    pt.setGtTachGiamTk(pt.getGtTachGiamTk().add(amt));
                    break;
                case "Lô tách mới":
                    if (pt.getSlTachTangTk() == null) pt.setSlTachTangTk(BigDecimal.ZERO);
                    if (pt.getGtTachTangTk() == null) pt.setGtTachTangTk(BigDecimal.ZERO);
                    pt.setSlTachTangTk(pt.getSlTachTangTk().add(qty));
                    pt.setGtTachTangTk(pt.getGtTachTangTk().add(amt));
                    break;
                case "Gộp lô giảm":
                    if (pt.getSlGopGiamTk() == null) pt.setSlGopGiamTk(BigDecimal.ZERO);
                    if (pt.getGtGopGiamTk() == null) pt.setGtGopGiamTk(BigDecimal.ZERO);
                    pt.setSlGopGiamTk(pt.getSlGopGiamTk().add(qty));
                    pt.setGtGopGiamTk(pt.getGtGopGiamTk().add(amt));
                    break;
                case "Gộp lô tăng":
                    if (pt.getSlGopTangTk() == null) pt.setSlGopTangTk(BigDecimal.ZERO);
                    if (pt.getGtGopTangTk() == null) pt.setGtGopTangTk(BigDecimal.ZERO);
                    pt.setSlGopTangTk(pt.getSlGopTangTk().add(qty));
                    pt.setGtGopTangTk(pt.getGtGopTangTk().add(amt));
                    break;
                default:
                    // không xử lý
            }
        }
        return map;
    }

    @Value
    private static class ItemLocationKey {
        String itemCode;
        String warehouseCode;
        String locationCode;
    }

    @Value
    private static class ItemLocationPeriodKey {
        String itemCode;
        String warehouseCode;
        String locationCode;
        String period;
    }
}
