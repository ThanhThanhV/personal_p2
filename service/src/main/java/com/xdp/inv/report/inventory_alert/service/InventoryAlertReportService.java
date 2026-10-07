package com.xdp.inv.report.inventory_alert.service;

import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRequest;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportResponse;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRow;
import com.xdp.inv.report.inventory_alert.repository.InventoryAlertReportRepository;
import com.xdp.inv.report.common.ReportPaging;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

// Cảnh báo: checkpoint closed + history tới hết toDate, cộng kho theo hàng+unit.
// So ngưỡng Item sau cộng kho: nhỏ hơn min hoặc lớn hơn max mới cảnh báo, bằng thì không.
// Ví dụ một hàng/unit có min=10, max=50; kho A tồn 3, kho B tồn 5 sau checkpoint+delta.
// Chọn A+B: tổng tồn=8<10 nên cảnh báo thiếu; chênh ngưỡng tính minh họa là 10-8=2.
// Tồn đúng 10/50 không cảnh báo; tồn 55>50 thì vượt 5. Xét tổng kho được chọn, không xét từng kho.
// Bắt buộc checkpoint; lượng quy đổi thiếu rate hiện fallback 1; lọc cảnh báo trước total/page.
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventoryAlertReportService {

    private final InventoryAlertReportRepository repository;
    private final ReportScalePolicy scalePolicy;

    // Kiểm tra toDate và tenant, chọn checkpoint closed rồi truy vấn checkpoint+delta tới hết ngày. SQL chỉ
    // giữ hàng vượt ngưỡng trước paging; Java làm tròn cột lượng/tiền của kết quả.
    public InventoryAlertReportResponse search(
            RequestContext context, InventoryAlertReportRequest request, int page, int size) {
        validate(context, request);
        int normalizedPage = ReportPaging.page(page);
        int normalizedSize = ReportPaging.size(size);
        Instant dataAsOf = DateUtils.toDate(request.getToDate().plusDays(1));
        LocalDate reportMonth = request.getToDate().withDayOfMonth(1);
        boolean includeReportMonth =
                request.getToDate()
                        .equals(
                                request.getToDate()
                                        .withDayOfMonth(request.getToDate().lengthOfMonth()));
        LocalDate checkpointMonth =
                repository.latestClosedCheckpoint(
                        context.getCompanyId(), reportMonth, includeReportMonth);
        if (checkpointMonth == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .inventory_alert_report_checkpoint_not_found);
        }
        Instant deltaStart = DateUtils.toDate(checkpointMonth.plusMonths(1));
        InventoryAlertReportRepository.AlertPage dataset =
                repository.search(
                        context.getCompanyId(),
                        checkpointMonth,
                        deltaStart,
                        dataAsOf,
                        request,
                        normalizedPage,
                        normalizedSize);
        ReportScalePolicy.Scale scale = scalePolicy.resolve(context);
        List<InventoryAlertReportRow> content =
                dataset.rows().stream().map(row -> round(row, scale)).toList();
        int totalPages =
                dataset.totalElements() == 0
                        ? 0
                        : (int) ((dataset.totalElements() + normalizedSize - 1) / normalizedSize);
        return new InventoryAlertReportResponse(
                request.getToDate(),
                dataAsOf,
                scale.quantity(dataset.totalQuantity()),
                scale.amount(dataset.totalAmount()),
                content,
                dataset.totalElements(),
                normalizedPage,
                normalizedSize,
                totalPages
        );
    }

    // Export dùng cùng nguồn và bộ lọc với search, lấy toàn bộ kết quả.
    public List<InventoryAlertReportRow> export(
            RequestContext context, InventoryAlertReportRequest request) {
        return search(context, request, 0, Integer.MAX_VALUE).content();
    }

    private void validate(RequestContext context, InventoryAlertReportRequest request) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inventory_alert_report_company_required);
        }
        if (request == null || request.getToDate() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inventory_alert_report_to_date_required);
        }
    }

    private InventoryAlertReportRow round(
            InventoryAlertReportRow row, ReportScalePolicy.Scale scale) {
        return new InventoryAlertReportRow(
                row.no(),
                row.itemId(),
                row.itemCode(),
                row.itemName(),
                row.unit(),
                row.unitName(),
                scale.quantity(row.quantity()),
                scale.quantity(row.minimumQuantity()),
                scale.quantity(row.maximumQuantity()),
                scale.amount(row.amount())
        );
    }
}
