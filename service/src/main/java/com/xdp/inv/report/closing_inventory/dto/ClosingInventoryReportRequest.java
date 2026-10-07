package com.xdp.inv.report.closing_inventory.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
@Schema(description = "Bộ lọc tồn cuối theo kho tại một thời điểm")
public class ClosingInventoryReportRequest extends InventoryBalanceReportRequest {

    @Schema(
        description = "Ngày bắt đầu để mô tả kỳ báo cáo; không thay đổi số tồn cuối",
        example = "2026-07-15")
    private LocalDate fromDate;

    @Schema(
        description = "Ngày chốt số tồn cuối; hệ thống tự lấy đến hết ngày",
        example = "2026-08-19")
    private LocalDate toDate;

    /** Báo cáo tồn cuối luôn trả cả dòng tồn 0 để người dùng xác định mặt hàng còn hay hết. */
    @Override
    @JsonIgnore
    @Schema(hidden = true)
    public Boolean getIncludeZeroRows() {
        return Boolean.TRUE;
    }

    /** Giữ setter để tương thích nhị phân nhưng cố ý bỏ qua giá trị từ client cũ. */
    @Override
    @JsonIgnore
    public void setIncludeZeroRows(Boolean includeZeroRows) {
        // Không làm gì: báo cáo này luôn bao gồm dòng tồn 0.
    }
}
