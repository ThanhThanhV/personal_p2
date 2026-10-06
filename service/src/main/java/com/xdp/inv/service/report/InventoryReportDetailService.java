package com.xdp.inv.service.report;

import com.xdp.inv.dto.filter.InvHeaderFilter;
import com.xdp.inv.dto.report.request.OpeningBalanceRequest;
import com.xdp.inv.dto.report.request.PeriodTransactionRequest;
import com.xdp.inv.dto.report.request.TransactionRequest;
import com.xdp.inv.dto.request.*;
import com.xdp.inv.dto.report.response.InventoryReportResponse;
import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.utils.helper.ConfigUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Service
@RequiredArgsConstructor
@Slf4j
public class InventoryReportDetailService {
    private final InventoryReportService inventoryReportService;
    private final ConfigService configService;

    public List<InventoryReportResponse> reportDetail(Long companyId, InventoryReportFilter search) {
        long startTime = System.currentTimeMillis();
        log.info("Starting detail report generation for company: {}", companyId);

        // startDate mặc định là đầu năm hiện tại, endDate mặc định là thời điểm hiện tại (giống hành vi cũ)
        Instant startInstant = Optional.ofNullable(search.getStartDate())
                .orElseGet(() -> LocalDate.now().withDayOfYear(1).atStartOfDay(ZoneId.systemDefault()).toInstant());
        Instant endInstant = Optional.ofNullable(search.getEndDate())
                .orElseGet(Instant::now);

        InvHeaderFilter openingFilter = InvHeaderFilter.builder()
                .companyId(companyId)
                .itemIdList(search.getItemIdList())
                .itemNameList(search.getItemNameList())
                .siteIdList(search.getSiteIdList())
                .warehouseIdList(search.getWarehouseIdList())
                .startDate(null)
                .endDate(startInstant)
                .build();

        InvHeaderFilter periodFilter = InvHeaderFilter.builder()
                .companyId(companyId)
                .itemIdList(search.getItemIdList())
                .itemNameList(search.getItemNameList())
                .siteIdList(search.getSiteIdList())
                .warehouseIdList(search.getWarehouseIdList())
                .startDate(startInstant)
                .endDate(endInstant)
                .build();

        // Lọc theo startDate/endDate/mã hàng/kho ngay trong query để DB chỉ trả về đúng dữ liệu cần,
        // thay vì tải toàn bộ lịch sử giao dịch rồi lọc lại bằng stream ở tầng service.
        List<TransactionRequest> beforeStart = inventoryReportService.loadAllTransactionsByFilter(openingFilter);
        List<TransactionRequest> afterStart = inventoryReportService.loadAllTransactionsByFilter(periodFilter);

        log.info("Before start: {}, After start: {}", beforeStart.size(), afterStart.size());

        Map<InventoryReportService.ItemSiteWarehouseKey, OpeningBalanceRequest> openingMap = inventoryReportService.calculateOpeningBalance(beforeStart);
        Map<InventoryReportService.PeriodKey, PeriodTransactionRequest> periodMap = inventoryReportService.calculatePeriodTransactions(afterStart, openingMap);

        Map<Long, String> siteNameMap = inventoryReportService.fetchSiteNameMap(companyId);
        Map<Long, String> warehouseNameMap = inventoryReportService.fetchWarehouseNameMap(companyId);
        Map<Long, ItemInfo> itemInfoMap = inventoryReportService.fetchItemInfoMap(companyId);

        List<FullDataDetailRequest> fullDataList = buildFullDataDetail(periodMap, openingMap,
                itemInfoMap, siteNameMap, warehouseNameMap, companyId);

        log.info("FullDataDetail size: {}", fullDataList.size());

        Map<String, InventoryReportResponse> reportMap = unpivotAndGroupDetail(fullDataList);

        List<InventoryReportResponse> result = reportMap.values().stream()
                .sorted(Comparator.comparing(InventoryReportResponse::getItemTypeTotalValue).reversed())
                .collect(Collectors.toList());

        log.info("Total detail report generation time: {} ms", System.currentTimeMillis() - startTime);
        return result;
    }

    private List<FullDataDetailRequest> buildFullDataDetail(Map<InventoryReportService.PeriodKey, PeriodTransactionRequest> periodMap,
                                                            Map<InventoryReportService.ItemSiteWarehouseKey, OpeningBalanceRequest> openingMap,
                                                            Map<Long, ItemInfo> itemInfoMap,
                                                            Map<Long, String> siteNameMap,
                                                            Map<Long, String> warehouseNameMap,
                                                            Long cid) {
        int scale = configService.getScale(cid);
        int exScale = configService.getExScale(cid);

        List<FullDataDetailRequest> result = new ArrayList<>(periodMap.size());
        for (Map.Entry<InventoryReportService.PeriodKey, PeriodTransactionRequest> entry : periodMap.entrySet()) {
            InventoryReportService.PeriodKey key = entry.getKey();
            PeriodTransactionRequest pt = entry.getValue();
            var openingKey = new InventoryReportService.ItemSiteWarehouseKey(key.itemId(), key.siteId(), key.warehouseId());
            OpeningBalanceRequest ob = openingMap.getOrDefault(openingKey,
                    OpeningBalanceRequest.builder()
                            .itemId(key.itemId())
                            .siteId(key.siteId())
                            .warehouseId(key.warehouseId())
                            .build());

            FullDataDetailRequest.FullDataDetailRequestBuilder builder = FullDataDetailRequest.builder()
                    .itemId(key.itemId())
                    .siteId(key.siteId())
                    .warehouseId(key.warehouseId())
                    .period(pt.getPeriod());

            ItemInfo itemInfo = itemInfoMap.get(key.itemId());
            if (itemInfo != null) {
                builder.itemCode(itemInfo.getCode())
                        .itemName(itemInfo.getName())
                        .unitName(itemInfo.getUnitName())
                        .itemGroup(itemInfo.getGoodsGroupName())
                        .itemType(itemInfo.getGoodsTypeName());
            } else {
                builder.itemCode("").itemName("").unitName("").itemGroup("").itemType("");
            }

            builder.siteName(siteNameMap.getOrDefault(key.siteId(), ""))
                    .warehouseName(warehouseNameMap.getOrDefault(key.warehouseId(), ""));

            // Opening balance
            BigDecimal slTonDau = ob.getSlNhapDk().subtract(ob.getSlXuatDk())
                    .add(ob.getSlDcTangDk()).subtract(ob.getSlDcGiamDk())
                    .subtract(ob.getSlDcTuDk()).add(ob.getSlDcDenDk())
                    .subtract(ob.getSlTachGiamDk()).add(ob.getSlTachTangDk())
                    .subtract(ob.getSlGopGiamDk()).add(ob.getSlGopTangDk());
            builder.slTonDau(ConfigUtils.scale(slTonDau, exScale));

            BigDecimal gtTonDau = ob.getGtNhapDk().subtract(ob.getGtXuatDk())
                    .add(ob.getGtDcTangDk()).subtract(ob.getGtDcGiamDk())
                    .subtract(ob.getGtDcTuDk()).add(ob.getGtDcDenDk())
                    .subtract(ob.getGtTachGiamDk()).add(ob.getGtTachTangDk())
                    .subtract(ob.getGtGopGiamDk()).add(ob.getGtGopTangDk());
            builder.gtTonDau(ConfigUtils.scale(gtTonDau, scale));

            // Period transactions (keep individual)
            builder.slNhapTk(ConfigUtils.scale(pt.getSlNhapTk(), exScale))
                    .gtNhapTk(ConfigUtils.scale(pt.getGtNhapTk(), scale))
                    .slXuatTk(ConfigUtils.scale(pt.getSlXuatTk(), exScale))
                    .gtXuatTk(ConfigUtils.scale(pt.getGtXuatTk(), scale))
                    .slDcTangTk(ConfigUtils.scale(pt.getSlDcTangTk(), exScale))
                    .gtDcTangTk(ConfigUtils.scale(pt.getGtDcTangTk(), scale))
                    .slDcGiamTk(ConfigUtils.scale(pt.getSlDcGiamTk(), exScale))
                    .gtDcGiamTk(ConfigUtils.scale(pt.getGtDcGiamTk(), scale))
                    .slDcTuTk(ConfigUtils.scale(pt.getSlDcTuTk(), exScale))
                    .gtDcTuTk(ConfigUtils.scale(pt.getGtDcTuTk(), scale))
                    .slDcDenTk(ConfigUtils.scale(pt.getSlDcDenTk(), exScale))
                    .gtDcDenTk(ConfigUtils.scale(pt.getGtDcDenTk(), scale))
                    .slTachGiamTk(ConfigUtils.scale(pt.getSlTachGiamTk(), exScale))
                    .gtTachGiamTk(ConfigUtils.scale(pt.getGtTachGiamTk(), scale))
                    .slTachTangTk(ConfigUtils.scale(pt.getSlTachTangTk(), exScale))
                    .gtTachTangTk(ConfigUtils.scale(pt.getGtTachTangTk(), scale))
                    .slGopGiamTk(ConfigUtils.scale(pt.getSlGopGiamTk(), exScale))
                    .gtGopGiamTk(ConfigUtils.scale(pt.getGtGopGiamTk(), scale))
                    .slGopTangTk(ConfigUtils.scale(pt.getSlGopTangTk(), exScale))
                    .gtGopTangTk(ConfigUtils.scale(pt.getGtGopTangTk(), scale));

            // Closing balance
            BigDecimal tongTangTk = pt.getSlNhapTk()
                    .add(pt.getSlDcTangTk())
                    .add(pt.getSlDcDenTk())
                    .add(pt.getSlTachTangTk())
                    .add(pt.getSlGopTangTk());
            BigDecimal tongGiamTk = pt.getSlXuatTk()
                    .add(pt.getSlDcGiamTk())
                    .add(pt.getSlDcTuTk())
                    .add(pt.getSlTachGiamTk())
                    .add(pt.getSlGopGiamTk());
            builder.slTonCuoi(ConfigUtils.scale(slTonDau.add(tongTangTk).add(tongGiamTk), exScale));

            BigDecimal tongGtTang = pt.getGtNhapTk()
                    .add(pt.getGtDcTangTk())
                    .add(pt.getGtDcDenTk())
                    .add(pt.getGtTachTangTk())
                    .add(pt.getGtGopTangTk());
            BigDecimal tongGtGiam = pt.getGtXuatTk()
                    .add(pt.getGtDcGiamTk())
                    .add(pt.getGtDcTuTk())
                    .add(pt.getGtTachGiamTk())
                    .add(pt.getGtGopGiamTk());
            builder.gtTonCuoi(ConfigUtils.scale(gtTonDau.add(tongGtTang).add(tongGtGiam), scale));
            builder.canceled(pt.getCanceled());
            result.add(builder.build());
        }
        return result;
    }

    private Map<String, InventoryReportResponse> unpivotAndGroupDetail(List<FullDataDetailRequest> fullDataList) {
        Map<String, InventoryReportResponse> reportMap = new HashMap<>();
        for (FullDataDetailRequest fd : fullDataList) {
            addToReportDetail(reportMap, fd, "1 - Tồn đầu kỳ", "A - Số lượng", fd.getSlTonDau());
            addToReportDetail(reportMap, fd, "1 - Tồn đầu kỳ", "B - Giá trị", fd.getGtTonDau());

            addToReportDetail(reportMap, fd, "2 - Nhập trong kỳ", "A - Số lượng", fd.getSlNhapTk());
            addToReportDetail(reportMap, fd, "2 - Nhập trong kỳ", "B - Giá trị", fd.getGtNhapTk());
            addToReportDetail(reportMap, fd, "2 - Xuất trong kỳ", "A - Số lượng", fd.getSlXuatTk().abs());
            addToReportDetail(reportMap, fd, "2 - Xuất trong kỳ", "B - Giá trị", fd.getGtXuatTk().abs());

            addToReportDetail(reportMap, fd, "2 - Điều chỉnh tăng", "A - Số lượng", fd.getSlDcTangTk());
            addToReportDetail(reportMap, fd, "2 - Điều chỉnh tăng", "B - Giá trị", fd.getGtDcTangTk());
            addToReportDetail(reportMap, fd, "2 - Điều chỉnh giảm", "A - Số lượng", fd.getSlDcGiamTk());
            addToReportDetail(reportMap, fd, "2 - Điều chỉnh giảm", "B - Giá trị", fd.getGtDcGiamTk());

            addToReportDetail(reportMap, fd, "2 - Điều chuyển từ", "A - Số lượng", fd.getSlDcTuTk());
            addToReportDetail(reportMap, fd, "2 - Điều chuyển từ", "B - Giá trị", fd.getGtDcTuTk());
            addToReportDetail(reportMap, fd, "2 - Điều chuyển đến", "A - Số lượng", fd.getSlDcDenTk());
            addToReportDetail(reportMap, fd, "2 - Điều chuyển đến", "B - Giá trị", fd.getGtDcDenTk());

            addToReportDetail(reportMap, fd, "2 - Tách lô giảm", "A - Số lượng", fd.getSlTachGiamTk());
            addToReportDetail(reportMap, fd, "2 - Tách lô giảm", "B - Giá trị", fd.getGtTachGiamTk());
            addToReportDetail(reportMap, fd, "2 - Tách lô tăng", "A - Số lượng", fd.getSlTachTangTk());
            addToReportDetail(reportMap, fd, "2 - Tách lô tăng", "B - Giá trị", fd.getGtTachTangTk());

            addToReportDetail(reportMap, fd, "2 - Gộp lô giảm", "A - Số lượng", fd.getSlGopGiamTk());
            addToReportDetail(reportMap, fd, "2 - Gộp lô giảm", "B - Giá trị", fd.getGtGopGiamTk());
            addToReportDetail(reportMap, fd, "2 - Gộp lô tăng", "A - Số lượng", fd.getSlGopTangTk());
            addToReportDetail(reportMap, fd, "2 - Gộp lô tăng", "B - Giá trị", fd.getGtGopTangTk());

            addToReportDetail(reportMap, fd, "3 - Tồn cuối kỳ", "A - Số lượng", fd.getSlTonCuoi());
            addToReportDetail(reportMap, fd, "3 - Tồn cuối kỳ", "B - Giá trị", fd.getGtTonCuoi());
        }
        return reportMap;
    }

    private void addToReportDetail(Map<String, InventoryReportResponse> map, FullDataDetailRequest fd,
                                   String loaiGd, String loaiSo, BigDecimal giaTri) {
        String key = String.join("|",
                loaiGd, loaiSo,
                fd.getSiteName(),
                fd.getWarehouseName(),
                fd.getItemCode(),
                fd.getItemName(),
                fd.getItemGroup(),
                fd.getItemType(),
                fd.getUnitName(),
                fd.getPeriod());

        InventoryReportResponse dto = map.get(key);
        if (dto == null) {
            dto = InventoryReportResponse.builder()
                    .transactionType(loaiGd)
                    .numberType(loaiSo)
                    .siteName(fd.getSiteName())
                    .warehouseName(fd.getWarehouseName())
                    .itemCode(fd.getItemCode())
                    .itemName(fd.getItemName())
                    .itemGroup(fd.getItemGroup())
                    .itemType(fd.getItemType())
                    .unitName(fd.getUnitName())
                    .period(fd.getPeriod())
                    .itemTypeTotalValue(BigDecimal.ZERO)
                    .build();
            map.put(key, dto);
        }
        dto.setItemTypeTotalValue(dto.getItemTypeTotalValue().add(giaTri));
    }


    public record TonDauKey(Long itemId, Long siteId, Long warehouseId, Long locationId) {
    }
}
