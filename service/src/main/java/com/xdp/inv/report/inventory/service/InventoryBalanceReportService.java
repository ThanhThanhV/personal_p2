package com.xdp.inv.report.inventory.service;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportResponse;
import com.xdp.inv.report.inventory.dto.InventoryBalanceScope;
import com.xdp.inv.report.inventory.dto.InventoryBalanceSort;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.List;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRow;

// Nhập-xuất-tồn: checkpoint closed đúng tháng trước + phát sinh từng tháng theo bucket.
// SQL trả lượng history và nhóm tiền; Java tính WAC rồi lọc/tổng/phân trang toàn tập.
// Ví dụ cùng một bucket/tháng: đầu 10 cái, tiền 100; nhập 10 cái, tiền 200; xuất WAC 5 cái.
// Giá bình quân WAC=(100+200)/(10+10)=15/cái; tiền xuất=5×15=75.
// Cuối=10+10-5=15 cái, tiền=100+200-75=225; tháng tiếp theo bắt đầu từ 15 cái/225 tiền.
// WAREHOUSE cộng vị trí; LOCATION giữ location; thiếu checkpoint dùng đầu 0.
@Service
@RequiredArgsConstructor
@Slf4j
public class InventoryBalanceReportService {

    private final InventoryBalanceRealtimeReportService realtimeReportService;

    // Chuẩn hóa fromMonth/toMonth, paging/sort và tenant rồi gọi pipeline realtime. Dataset cần được định giá
    // toàn bộ trước total và cắt trang; không lấy trang SQL rồi tính WAC.
    public InventoryBalanceReportResponse search(
            RequestContext context,
            InventoryBalanceReportRequest request,
            Integer page,
            Integer size) {
        Long cid = context == null ? null : context.getCompanyId();
        long startedAt = System.nanoTime();
        validateCompany(cid);
        InventoryBalanceReportRequest criteria =
                request == null ? new InventoryBalanceReportRequest() : request;
        criteria.setPage(page == null ? 0 : page);
        criteria.setSize(size == null ? 50 : size);
        normalizePagingAndSort(criteria);
        Period period = resolvePeriod(criteria.getFromMonth(), criteria.getToMonth());
        Instant asOf = criteria.getAsOf() == null ? Instant.now() : criteria.getAsOf();
        InventoryBalanceReportResponse response =
                realtimeReportService.search(
                        context, period.fromMonth(), period.toMonth(), asOf, criteria);
        log.info(
                "Inventory balance report companyId={}, period={}..{}, scope={}, page={}, size={}, "
                        + "pageRows={}, totalRows={}, elapsedMs={}",
                cid,
                period.fromMonth(),
                period.toMonth(),
                criteria.getScope(),
                criteria.getPage(),
                criteria.getSize(),
                response.content().size(),
                response.totalElements(),
                (System.nanoTime() - startedAt) / 1_000_000);
        return response;
    }

    // Export dùng cùng nguồn và bộ lọc với search, lấy toàn bộ kết quả.
    public List<InventoryBalanceReportRow> export(
            RequestContext context, InventoryBalanceReportRequest request) {
        return search(context, request, 0, Integer.MAX_VALUE).content();
    }

    // Chuẩn hóa kỳ báo cáo theo tháng. Nếu không truyền cả hai đầu thì lấy tháng hiện tại; nếu chỉ truyền một
    // đầu thì dùng tháng đó cho cả from/to. Mọi ngày đều được đưa về ngày đầu tháng trước khi query.
    private Period resolvePeriod(LocalDate requestedFrom, LocalDate requestedTo) {
        LocalDate fromMonth = requestedFrom;
        LocalDate toMonth = requestedTo;
        if (fromMonth == null && toMonth == null) {
            LocalDate currentMonth = LocalDate.now(DateUtils.DEFAULT_ZONE_ID).withDayOfMonth(1);
            return new Period(currentMonth, currentMonth);
        } else if (fromMonth == null) {
            fromMonth = toMonth;
        } else if (toMonth == null) {
            toMonth = fromMonth;
        }
        fromMonth = fromMonth.withDayOfMonth(1);
        toMonth = toMonth.withDayOfMonth(1);
        if (fromMonth.isAfter(toMonth)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inventory_balance_report_invalid_period);
        }
        return new Period(fromMonth, toMonth);
    }

    // Gán giá trị mặc định và kiểm tra các tham số điều khiển kết quả. Sort được thực hiện sau khi Java tính
    // WAC xong để các cột tiền/số lượng có giá trị cuối cùng chính xác.
    private void normalizePagingAndSort(InventoryBalanceReportRequest criteria) {
        if (criteria.getScope() == null) criteria.setScope(InventoryBalanceScope.WAREHOUSE);
        if (criteria.getPage() == null) criteria.setPage(0);
        if (criteria.getSize() == null) criteria.setSize(50);
        if (criteria.getSortBy() == null) criteria.setSortBy(InventoryBalanceSort.ITEM_CODE);
        if (criteria.getSortDirection() == null || criteria.getSortDirection().isBlank()) {
            criteria.setSortDirection("ASC");
        } else {
            String direction = criteria.getSortDirection().trim().toUpperCase(Locale.ROOT);
            if (!"ASC".equals(direction) && !"DESC".equals(direction)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .inventory_balance_report_invalid_sort_direction);
            }
            criteria.setSortDirection(direction);
        }
    }

    // Bảo đảm mọi query báo cáo luôn bị giới hạn bởi một công ty hợp lệ.
    private void validateCompany(Long cid) {
        if (cid == null || cid <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inventory_balance_report_company_required);
        }
    }

    // Khoảng tháng đã chuẩn hóa, luôn dùng ngày đầu tháng.
    private record Period(
            LocalDate fromMonth,

            LocalDate toMonth
    ) {}
}
